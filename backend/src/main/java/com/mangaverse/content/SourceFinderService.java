package com.mangaverse.content;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.mangaverse.common.ApiException;
import com.mangaverse.common.TextNormalizer;
import com.mangaverse.provider.ProviderService;
import com.mangaverse.search.AggregatedResult;
import com.mangaverse.search.SearchService;
import com.mangaverse.settings.SettingsService;

/**
 * Procura o mesmo título nas demais fontes habilitadas e as vincula ao conteúdo, para preencher capítulos
 * que a fonte atual não hospeda (ex.: capítulos do MangaDex que só existem como link para o site oficial).
 * Só vincula fontes que passaram no teste real de leitura ({@link SourceEvaluator}).
 */
@Service
public class SourceFinderService {

    private static final Logger log = LoggerFactory.getLogger(SourceFinderService.class);

    private final ContentRepository contents;
    private final ContentSourceRepository sources;
    private final ChapterRepository chapters;
    private final ContentService contentService;
    private final SearchService searchService;
    private final ProviderService providerService;
    private final SettingsService settings;
    private final SourceEvaluator evaluator;
    /** Máximo de nomes pesquisados por título (principal + alternativos): cada nome é uma consulta a cada fonte. */
    static final int MAX_QUERIES = 3;
    private static final Pattern LATIN = Pattern.compile("^[\\p{IsLatin}\\p{N}\\p{P}\\p{Zs}]+$");

    public SourceFinderService(ContentRepository contents, ContentSourceRepository sources, ChapterRepository chapters,
                               ContentService contentService, SearchService searchService, ProviderService providerService,
                               SettingsService settings, SourceEvaluator evaluator) {
        this.contents = contents;
        this.sources = sources;
        this.chapters = chapters;
        this.contentService = contentService;
        this.searchService = searchService;
        this.providerService = providerService;
        this.settings = settings;
        this.evaluator = evaluator;
    }

    /**
     * @param skipped  fontes com o título, mas sem capítulos novos
     * @param rejected fontes com capítulos novos que falharam no teste de leitura (nome e motivo)
     */
    public record FindResult(List<String> linked, int newChapters, List<String> skipped, List<String> rejected, List<String> errors) {
    }

    /**
     * Nomes da obra: {@code queries} são os textos pesquisados (principal primeiro, depois alternativos em
     * alfabeto latino) e {@code names} os nomes normalizados usados para confirmar que é a mesma obra.
     */
    public record WorkTitles(List<String> queries, Set<String> names) {
    }

    /** Título principal, títulos das fontes vinculadas e alternativos informados por elas. */
    public WorkTitles titlesOf(Content content) {
        List<String> raw = new ArrayList<>();
        raw.add(content.getTitle());
        List<ContentSource> linked = sources.findByContentId(content.getId());
        for (ContentSource s : linked) {
            if (s.getTitle() != null) {
                raw.add(s.getTitle());
            }
        }
        for (ContentSource s : linked) {
            try {
                var details = providerService.details(s.getProvider().getCode(), s.getExternalId());
                if (details.altTitles() != null) {
                    raw.addAll(details.altTitles());
                }
            } catch (RuntimeException e) {
                log.debug("Sem títulos alternativos de {}: {}", s.getProvider().getCode(), e.getMessage());
            }
        }
        Set<String> names = new LinkedHashSet<>();
        List<String> queries = new ArrayList<>();
        for (String t : raw) {
            String n = TextNormalizer.normalizeTitle(t);
            if (n.isEmpty() || !names.add(n)) {
                continue;
            }
            if (queries.size() < MAX_QUERIES && (queries.isEmpty() || LATIN.matcher(t).matches())) {
                queries.add(t.trim());
            }
        }
        return new WorkTitles(queries, names);
    }

    public FindResult findMoreSources(UUID contentId) {
        Content content = contents.findById(contentId).orElseThrow(() -> ApiException.notFound("Conteúdo não encontrado."));
        Set<String> linkedKeys = new HashSet<>();
        Set<String> linkedProviders = new HashSet<>();
        for (ContentSource s : sources.findByContentId(contentId)) {
            linkedKeys.add(s.getProvider().getCode() + "|" + s.getExternalId());
            linkedProviders.add(s.getProvider().getCode());
        }
        long before = chapters.countByContentId(contentId);
        SearchService.SearchResponse response = searchService.search(content.getTitle(), Set.of(content.getType()), null);

        List<String> errors = new ArrayList<>();
        response.providers().stream().filter(p -> !"OK".equals(p.status()))
                .forEach(p -> errors.add(p.name() + ": " + p.message()));

        Set<BigDecimal> readable = readableNumbers(contentId);
        Set<String> languages = new LinkedHashSet<>(settings.languages());
        Set<String> names = titlesOf(content).names();
        List<String> linked = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        List<String> rejected = new ArrayList<>();
        for (AggregatedResult group : response.results()) {
            if (!sameWork(group, content, linkedKeys, names)) {
                continue;
            }
            for (AggregatedResult.SourceRef ref : group.sources()) {
                if (linkedProviders.contains(ref.providerCode()) || ref.inLibrary()) {
                    continue; // uma fonte por provedor; nunca "roubar" fonte de outro título
                }
                try {
                    // Só vincula se a fonte trouxer ao menos um capítulo legível que ainda não temos
                    // (evita duplicar a mesma origem, ex.: MangaDex direto e via Suwayomi)
                    boolean addsSomething = providerService.chapters(ref.providerCode(), ref.externalId(), languages).stream()
                            .anyMatch(c -> c.readable() && c.number() != null
                                    && readable.stream().noneMatch(n -> n.compareTo(c.number()) == 0));
                    if (!addsSomething) {
                        skipped.add(ref.providerName());
                        continue;
                    }
                    String lang = ref.languages() == null || ref.languages().isEmpty() ? null : ref.languages().iterator().next();
                    SourceEvaluation evaluation = evaluator.evaluate(contentId, new SourceEvaluator.Candidate(ref.providerCode(),
                            ref.externalId(), ref.providerName(), lang, ref.title(), null, false), true);
                    if (!evaluation.isPageTestOk()) {
                        log.info("Fonte {} não vinculada a {}: teste de leitura falhou ({})", ref.providerName(), contentId,
                                evaluation.getPageTestError());
                        rejected.add(ref.providerName() + ": " + evaluation.getPageTestError());
                        continue;
                    }
                    contentService.importFromProvider(ref.providerCode(), ref.externalId(), contentId);
                    linkedProviders.add(ref.providerCode());
                    linked.add(ref.providerName());
                    readable.addAll(readableNumbers(contentId));
                } catch (RuntimeException e) {
                    log.warn("Não foi possível vincular {} a {}: {}", ref.providerCode(), contentId, e.getMessage());
                    errors.add(ref.providerName() + ": " + e.getMessage());
                }
            }
        }
        return new FindResult(linked, (int) Math.max(0, chapters.countByContentId(contentId) - before), skipped, rejected, errors);
    }

    private Set<BigDecimal> readableNumbers(UUID contentId) {
        Set<BigDecimal> out = new HashSet<>();
        for (Chapter c : chapters.findByContentOrdered(contentId)) {
            if ((c.isReadable() || c.isLocal()) && c.getNumber() != null) {
                out.add(c.getNumber());
            }
        }
        return out;
    }

    static boolean sameWork(AggregatedResult group, Content content, Set<String> linkedKeys) {
        return sameWork(group, content, linkedKeys, Set.of(content.getNormalizedTitle()));
    }

    /**
     * O grupo da pesquisa é a mesma obra quando já contém uma fonte vinculada a este conteúdo
     * (o agregador junta por títulos alternativos) ou quando algum nome do grupo (principal ou alternativo)
     * coincide exatamente com algum nome conhecido da obra ({@code knownNames}, já normalizados).
     */
    public static boolean sameWork(AggregatedResult group, Content content, Set<String> linkedKeys, Set<String> knownNames) {
        if (group.type() != null && group.type().isComic() != content.getType().isComic()) {
            return false;
        }
        if (group.sources().stream().anyMatch(s -> linkedKeys.contains(s.providerCode() + "|" + s.externalId()))) {
            return true;
        }
        Set<String> targets = new HashSet<>(knownNames);
        targets.add(content.getNormalizedTitle());
        if (targets.contains(TextNormalizer.normalizeTitle(group.title()))) {
            return true;
        }
        return group.altTitles().stream().anyMatch(a -> targets.contains(TextNormalizer.normalizeTitle(a)));
    }
}
