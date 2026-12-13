package com.mangaverse.content;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.mangaverse.common.ApiException;
import com.mangaverse.provider.ProviderRegistry;
import com.mangaverse.provider.spi.ContentProvider;
import com.mangaverse.provider.spi.FetchedImage;
import com.mangaverse.provider.spi.PageRef;
import com.mangaverse.provider.spi.RemoteChapter;
import com.mangaverse.settings.SettingsService;
import com.mangaverse.storage.archive.ImageTypes;

/**
 * Avalia a qualidade de uma fonte para um título: cobertura, atualização, idioma, tempo de resposta e um teste
 * real de leitura (busca as páginas do último capítulo e baixa a 1ª imagem pelo mesmo caminho do leitor).
 */
@Service
public class SourceEvaluator {

    private static final Logger log = LoggerFactory.getLogger(SourceEvaluator.class);
    /** Avaliações mais novas que isto são reaproveitadas. */
    static final Duration REUSE = Duration.ofHours(24);
    /** Menor imagem aceita no teste de leitura: menos que isso costuma ser placeholder ou erro. */
    static final int MIN_IMAGE_BYTES = 5 * 1024;

    private final ProviderRegistry registry;
    private final SourceEvaluationRepository evaluations;
    private final ContentRepository contents;
    private final ChapterRepository chapters;
    private final SettingsService settings;

    public SourceEvaluator(ProviderRegistry registry, SourceEvaluationRepository evaluations, ContentRepository contents,
                           ChapterRepository chapters, SettingsService settings) {
        this.registry = registry;
        this.evaluations = evaluations;
        this.contents = contents;
        this.chapters = chapters;
        this.settings = settings;
    }

    /** Fonte a avaliar. {@code pkgName} só existe para fontes do Suwayomi. */
    public record Candidate(String providerCode, String externalId, String sourceName, String language, String remoteTitle,
                            String pkgName, boolean installedByHunt) {
    }

    /** Resultado do teste real de leitura. */
    record PageTest(boolean ok, String error, List<Long> timings) {
    }

    /** Avalia a fonte, reaproveitando uma avaliação com menos de 24 h quando {@code reuse} for verdadeiro. */
    public SourceEvaluation evaluate(UUID contentId, Candidate c, boolean reuse) {
        Optional<SourceEvaluation> existing = evaluations.findByContentIdAndProviderCodeAndExternalId(contentId, c.providerCode(), c.externalId());
        if (reuse && existing.isPresent() && existing.get().getEvaluatedAt() != null
                && existing.get().getEvaluatedAt().isAfter(Instant.now().minus(REUSE))) {
            return existing.get();
        }
        SourceEvaluation e = existing.orElseGet(() -> new SourceEvaluation(contentId, c.providerCode(), c.externalId()));
        e.setSourceName(c.sourceName());
        e.setLanguage(c.language());
        e.setRemoteTitle(c.remoteTitle());
        if (c.pkgName() != null) {
            e.setPkgName(c.pkgName());
        }
        e.setInstalledByHunt(e.isInstalledByHunt() || c.installedByHunt());
        measure(e, c);
        e.setEvaluatedAt(Instant.now());
        e.applyScore(SourceScore.score(e.measures(), context(contentId, e)));
        SourceEvaluation saved = evaluations.save(e);
        log.info("Fonte {} avaliada para {}: nota {} (leitura {}{})", c.sourceName(), contentId, saved.getScore(),
                saved.isPageTestOk() ? "ok" : "falhou", saved.isPageTestOk() ? "" : ": " + saved.getPageTestError());
        return saved;
    }

    /** Recalcula as notas do título (o maior capítulo conhecido muda conforme novas fontes são avaliadas). */
    public List<SourceEvaluation> rescore(UUID contentId) {
        List<SourceEvaluation> all = evaluations.findByContentIdOrderByScoreDesc(contentId);
        SourceScore.Context ctx = context(contentId, null);
        for (SourceEvaluation e : all) {
            e.applyScore(SourceScore.score(e.measures(), ctx));
        }
        evaluations.saveAll(all);
        return all.stream().sorted(Comparator.comparingInt(SourceEvaluation::getScore).reversed()).toList();
    }

    private void measure(SourceEvaluation e, Candidate c) {
        Measured m = measure(registry.require(c.providerCode()), c.externalId(), new LinkedHashSet<>(settings.languages()));
        e.setChapterCount(m.chapterCount());
        e.setLastChapter(m.lastChapter());
        e.setLastUpdate(m.lastUpdate());
        e.setPageTestOk(m.pageTestOk());
        e.setPageTestError(m.pageTestError());
        e.setLatencyMs(m.latencyMs());
    }

    /** O que foi medido numa fonte: capítulos legíveis, teste real de leitura e tempo médio de resposta. */
    public record Measured(int chapterCount, BigDecimal lastChapter, Instant lastUpdate, boolean pageTestOk,
                           String pageTestError, Integer latencyMs) {
    }

    /** Lista os capítulos do título na fonte, testa a leitura do último e mede o tempo de resposta. */
    public static Measured measure(ContentProvider provider, String externalId, java.util.Set<String> languages) {
        List<Long> timings = new ArrayList<>();
        long t0 = System.nanoTime();
        List<RemoteChapter> remote = provider.getChapters(externalId, languages);
        timings.add(elapsedMs(t0));
        List<RemoteChapter> readable = remote.stream().filter(RemoteChapter::readable).toList();
        PageTest test = pageTest(provider, readable);
        timings.addAll(test.timings());
        return new Measured(readable.size(),
                readable.stream().map(RemoteChapter::number).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null),
                readable.stream().map(RemoteChapter::publishedAt).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null),
                test.ok(), test.error(),
                (int) Math.min(Integer.MAX_VALUE, Math.round(timings.stream().mapToLong(Long::longValue).average().orElse(0))));
    }

    /** Baixa de fato a 1ª página do último capítulo legível e confere se é uma imagem de verdade. */
    static PageTest pageTest(ContentProvider provider, List<RemoteChapter> readable) {
        List<Long> timings = new ArrayList<>();
        Optional<RemoteChapter> latest = readable.stream()
                .max(Comparator.comparing(RemoteChapter::number, Comparator.nullsFirst(Comparator.naturalOrder())));
        if (latest.isEmpty()) {
            return new PageTest(false, "Nenhum capítulo legível", timings);
        }
        try {
            long t0 = System.nanoTime();
            List<PageRef> pages = provider.getPages(latest.get().externalId());
            timings.add(elapsedMs(t0));
            if (pages == null || pages.isEmpty()) {
                return new PageTest(false, "Capítulo sem páginas", timings);
            }
            long t1 = System.nanoTime();
            FetchedImage image = provider.fetchPage(pages.get(0));
            timings.add(elapsedMs(t1));
            byte[] data = image == null ? null : image.data();
            if (data == null || data.length == 0) {
                return new PageTest(false, "Imagem vazia", timings);
            }
            if (ImageTypes.detect(data) == null) {
                return new PageTest(false, "Não é uma imagem (a fonte devolveu HTML ou dados inválidos)", timings);
            }
            if (data.length < MIN_IMAGE_BYTES) {
                return new PageTest(false, "Imagem muito pequena (" + data.length + " bytes)", timings);
            }
            return new PageTest(true, null, timings);
        } catch (RuntimeException ex) {
            return new PageTest(false, reason(ex), timings);
        }
    }

    /** Motivo legível de uma falha de leitura (Cloudflare, tempo esgotado, 404...). */
    static String reason(Throwable ex) {
        Throwable cause = ex;
        while (cause.getCause() != null && cause.getCause() != cause) {
            if (cause instanceof TimeoutException) {
                break;
            }
            cause = cause.getCause();
        }
        if (cause instanceof TimeoutException || ex instanceof TimeoutException) {
            return "Tempo esgotado";
        }
        String raw = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
        String lower = raw.toLowerCase(Locale.ROOT);
        if (lower.contains("cloudflare") || lower.contains("captcha")) {
            return "Bloqueada pelo Cloudflare";
        }
        if (lower.contains("timeout") || lower.contains("timed out") || lower.contains("tempo limite") || lower.contains("tempo esgotado")) {
            return "Tempo esgotado";
        }
        if (lower.contains("404") || lower.contains("not found")) {
            return "Não encontrada (404)";
        }
        if (lower.contains("403") || lower.contains("forbidden")) {
            return "Acesso negado (403)";
        }
        if (lower.contains("html ou dados inválidos")) {
            return "Não é uma imagem (a fonte devolveu HTML ou dados inválidos)";
        }
        return raw.length() > 200 ? raw.substring(0, 200) : raw;
    }

    private SourceScore.Context context(UUID contentId, SourceEvaluation current) {
        Content content = contents.findById(contentId).orElseThrow(() -> ApiException.notFound("Conteúdo não encontrado."));
        BigDecimal maxChapter = null;
        int maxCount = 0;
        for (Chapter ch : chapters.findByContentOrdered(contentId)) {
            if ((ch.isReadable() || ch.isLocal()) && ch.getNumber() != null) {
                maxChapter = max(maxChapter, ch.getNumber());
            }
        }
        List<SourceEvaluation> known = new ArrayList<>(evaluations.findByContentIdOrderByScoreDesc(contentId));
        if (current != null) {
            known.removeIf(k -> k.getId() != null && k.getId().equals(current.getId()));
            known.add(current);
        }
        for (SourceEvaluation k : known) {
            maxChapter = max(maxChapter, k.getLastChapter());
            maxCount = Math.max(maxCount, k.getChapterCount());
        }
        boolean completed = content.getPublicationStatus() != null
                && content.getPublicationStatus().toLowerCase(Locale.ROOT).startsWith("complete");
        return new SourceScore.Context(maxChapter, maxCount, completed, settings.languages(), Instant.now());
    }

    private static BigDecimal max(BigDecimal a, BigDecimal b) {
        return a == null ? b : b == null ? a : a.max(b);
    }

    private static long elapsedMs(long startNanos) {
        return Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
    }
}
