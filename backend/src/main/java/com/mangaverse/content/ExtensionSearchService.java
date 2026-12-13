package com.mangaverse.content;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.mangaverse.common.ApiException;
import com.mangaverse.common.TextNormalizer;
import com.mangaverse.config.SourceHuntProperties;
import com.mangaverse.provider.ProviderRegistry;
import com.mangaverse.provider.SourceManagementService;
import com.mangaverse.provider.SourceManagementService.ExtensionView;
import com.mangaverse.provider.SourceManagementService.InstalledSource;
import com.mangaverse.provider.spi.RemoteTitle;
import com.mangaverse.provider.spi.SearchQuery;
import com.mangaverse.search.AggregatedResult;
import com.mangaverse.search.SearchService;
import com.mangaverse.settings.SettingsService;

/**
 * Busca em todas as extensões: o usuário digita um nome e o MangaVerse procura nas fontes instaladas e nas
 * extensões ainda não instaladas do repositório (instala temporariamente, pesquisa, testa a leitura e desinstala).
 * O resultado é um ranking de qualidade para o usuário escolher qual extensão instalar; nada fica instalado sozinho.
 * <p>
 * Roda na mesma fila das caçadas de fontes (uma por vez) e usa a mesma limpeza de extensões temporárias.
 */
@Service
public class ExtensionSearchService {

    private static final Logger log = LoggerFactory.getLogger(ExtensionSearchService.class);
    /** Semelhança mínima entre o título encontrado e o pesquisado (todas as palavras presentes ≈ 0,75+). */
    static final double MIN_MATCH = 0.75;
    /** Teto do "todas" para não ficar horas instalando extensões. */
    static final int MAX_LIMIT = 500;

    private final SourceHuntRepository hunts;
    private final ExtensionSearchResultRepository results;
    private final SourceHunterService runtime;
    private final SearchService searchService;
    private final SourceManagementService management;
    private final ProviderRegistry registry;
    private final SettingsService settings;
    private final SourceHuntProperties props;
    private final TransactionTemplate tx;
    private final Object resultLock = new Object();

    public ExtensionSearchService(SourceHuntRepository hunts, ExtensionSearchResultRepository results, SourceHunterService runtime,
                                  SearchService searchService, SourceManagementService management, ProviderRegistry registry,
                                  SettingsService settings, SourceHuntProperties props, PlatformTransactionManager txManager) {
        this.hunts = hunts;
        this.results = results;
        this.runtime = runtime;
        this.searchService = searchService;
        this.management = management;
        this.registry = registry;
        this.settings = settings;
        this.props = props;
        this.tx = new TransactionTemplate(txManager);
    }

    // ------------------------------------------------------------------ visões

    public record SearchView(String id, String query, int candidateLimit, SourceHuntStatus status, int total, int done,
                             String currentSource, List<String> log, String error, Instant createdAt, Instant startedAt,
                             Instant finishedAt) {
    }

    /**
     * Uma fonte com o título. {@code installed}: a fonte está instalada agora (dá para abrir o título);
     * {@code exact}: o nome encontrado é igual ao pesquisado.
     */
    public record ResultRow(String id, String providerCode, String externalId, String pkgName, String extensionName,
                            String iconUrl, String sourceName, String language, String remoteTitle, String coverUrl,
                            double matchScore, boolean exact, int score, int coverageScore, int freshnessScore,
                            int pageTestScore, int languageScore, int latencyScore, int chapterCount, BigDecimal lastChapter,
                            Instant lastUpdate, boolean pageTestOk, String pageTestError, Integer latencyMs,
                            boolean wasInstalled, boolean installed, Instant evaluatedAt) {
    }

    public record SearchResponse(SearchView search, List<ResultRow> results) {
    }

    // ------------------------------------------------------------------ API

    /**
     * Começa uma busca. Se já houver uma ativa com o mesmo texto, devolve ela; com outro texto, recusa (o usuário
     * cancela a atual antes). {@code limit}: extensões não instaladas a testar (0 ou nulo = padrão; negativo = todas).
     */
    public SearchResponse start(String query, Integer limit) {
        String q = query == null ? "" : query.trim().replaceAll("\\s+", " ");
        if (q.length() < 2) {
            throw ApiException.badRequest("Digite pelo menos 2 letras.");
        }
        if (q.length() > 300) {
            throw ApiException.badRequest("Texto muito longo.");
        }
        int max = limit == null || limit == 0 ? props.maxCandidates() : limit < 0 ? MAX_LIMIT : Math.min(limit, MAX_LIMIT);
        SourceHunt active = hunts.findFirstByContentIdIsNullOrderByCreatedAtDesc().filter(h -> h.getStatus().active()).orElse(null);
        if (active != null) {
            if (TextNormalizer.normalizeTitle(active.getQuery()).equals(TextNormalizer.normalizeTitle(q))) {
                return status();
            }
            throw ApiException.conflict("Já há uma busca em andamento por \"" + active.getQuery() + "\". Cancele-a antes de começar outra.");
        }
        SourceHunt search;
        try {
            search = tx.execute(s -> {
                // Só a última busca fica guardada
                hunts.deleteAll(hunts.findByContentIdIsNullAndStatusNotIn(SourceHunterService.ACTIVE));
                return hunts.saveAndFlush(SourceHunt.forQuery(q, max));
            });
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("Já há uma busca em andamento. Cancele-a antes de começar outra.");
        }
        UUID id = search.getId();
        runtime.enqueue(id, signal -> run(id, signal));
        log.info("Busca em todas as extensões {} na fila: \"{}\" (até {} extensões)", id, q, max);
        return status();
    }

    /** Última busca e as fontes encontradas, da melhor para a pior. */
    public SearchResponse status() {
        SourceHunt search = hunts.findFirstByContentIdIsNullOrderByCreatedAtDesc().orElse(null);
        if (search == null) {
            return new SearchResponse(null, List.of());
        }
        return new SearchResponse(view(search), ranking(search.getId()));
    }

    /** Cancela a busca em andamento; as extensões temporárias são desinstaladas. */
    public SearchResponse cancel() {
        SourceHunt search = hunts.findFirstByContentIdIsNullOrderByCreatedAtDesc()
                .filter(h -> h.getStatus().active())
                .orElseThrow(() -> ApiException.notFound("Não há busca em andamento."));
        runtime.requestCancel(search);
        return status();
    }

    // ------------------------------------------------------------------ execução

    void run(UUID id, SourceHunterService.Signal signal) {
        try {
            SourceHunt search = hunts.findById(id).orElse(null);
            if (search == null || search.getStatus() != SourceHuntStatus.PENDING) {
                return; // cancelada enquanto estava na fila
            }
            String query = search.getQuery();
            runtime.update(id, h -> {
                h.setStatus(SourceHuntStatus.RUNNING);
                h.setStartedAt(Instant.now());
                h.addLog("Busca iniciada por \"" + query + "\".");
            });
            search(id, query, search.getCandidateLimit(), signal);
            runtime.cleanup(id, null); // sobras de etapas que estouraram o tempo
            List<ExtensionSearchResult> ranked = rescore(id);
            if (signal.cancel) {
                runtime.finish(id, SourceHuntStatus.CANCELLED, null);
            } else {
                long ok = ranked.stream().filter(ExtensionSearchResult::isPageTestOk).count();
                runtime.update(id, h -> h.addLog("Concluída: " + ranked.size() + " fonte(s) com o título, " + ok + " com a leitura funcionando."));
                runtime.finish(id, SourceHuntStatus.DONE, null);
            }
        } catch (RuntimeException e) {
            log.error("Busca em todas as extensões {} falhou", id, e);
            runtime.cleanup(id, null);
            runtime.finish(id, signal.cancel ? SourceHuntStatus.CANCELLED : SourceHuntStatus.FAILED, e.getMessage());
        }
    }

    /** Uma fonte a avaliar, já com o título encontrado nela. */
    record Found(String providerCode, String externalId, String sourceName, String language, String title, String coverUrl,
                 double match, String pkgName, String extensionName, String iconUrl, boolean wasInstalled) {
    }

    private void search(UUID id, String query, int limit, SourceHunterService.Signal signal) {
        List<String> languages = settings.languages();
        Map<String, Found> installed = installedMatches(id, query);

        List<ExtensionView> candidates = List.of();
        Set<String> preinstalled = Set.of();
        if (management.suwayomiStatus().online()) {
            try {
                List<ExtensionView> all = management.extensions(null, null, null);
                preinstalled = new HashSet<>(all.stream().filter(ExtensionView::installed).map(ExtensionView::pkgName).toList());
                candidates = SourceHunterService.candidates(all.stream().filter(e -> !e.installed()).toList(), null, languages,
                        settings.adultMode(), limit);
            } catch (RuntimeException e) {
                runtime.update(id, h -> h.addLog("Não foi possível listar as extensões: " + e.getMessage()));
            }
        } else {
            runtime.update(id, h -> h.addLog("Suwayomi indisponível: só as fontes já instaladas foram pesquisadas."));
        }
        Set<String> pre = preinstalled;
        List<ExtensionView> toProbe = candidates;
        runtime.update(id, h -> {
            h.setPreinstalledPackages(List.copyOf(pre));
            h.setTotal(installed.size() + toProbe.size());
            h.addLog(installed.size() + " fonte(s) instalada(s) com o título; " + toProbe.size() + " extensão(ões) não instalada(s) para testar.");
        });

        ExecutorService pool = Executors.newFixedThreadPool(props.concurrency(), Thread.ofVirtual().name("extension-search-", 0).factory());
        try {
            List<Future<?>> tasks = new ArrayList<>();
            for (Found f : installed.values()) {
                tasks.add(pool.submit(() -> runtime.step(id, signal, f.sourceName(), () -> evaluate(id, f))));
            }
            for (ExtensionView ext : toProbe) {
                tasks.add(pool.submit(() -> runtime.step(id, signal, ext.name(), () -> probe(id, query, ext, pre, signal))));
            }
            for (Future<?> t : tasks) {
                try {
                    t.get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    signal.cancel = true;
                    break;
                } catch (ExecutionException e) {
                    log.warn("Etapa da busca {} falhou: {}", id, e.getCause() == null ? e.getMessage() : e.getCause().getMessage());
                }
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /** Pesquisa o nome nas fontes instaladas (a pesquisa normal) e fica com o melhor resultado de cada fonte. */
    private Map<String, Found> installedMatches(UUID id, String query) {
        Map<String, InstalledSource> byCode = new HashMap<>();
        try {
            management.installedSources().forEach(s -> byCode.put(s.providerCode(), s));
        } catch (RuntimeException e) {
            log.debug("Sem lista de fontes do Suwayomi: {}", e.getMessage());
        }
        SearchService.SearchResponse response;
        try {
            response = searchService.search(query, Set.of(), null);
        } catch (RuntimeException e) {
            runtime.update(id, h -> h.addLog("Pesquisa nas fontes instaladas falhou: " + e.getMessage()));
            return Map.of();
        }
        Map<String, Found> out = new LinkedHashMap<>();
        for (AggregatedResult group : response.results()) {
            for (AggregatedResult.SourceRef ref : group.sources()) {
                double match = Stream.concat(Stream.of(ref.title(), group.title()), group.altTitles() == null ? Stream.empty() : group.altTitles().stream())
                        .filter(Objects::nonNull).mapToDouble(t -> match(query, t)).max().orElse(0);
                if (match < MIN_MATCH) {
                    continue;
                }
                Found previous = out.get(ref.providerCode());
                if (previous != null && previous.match() >= match) {
                    continue;
                }
                InstalledSource src = byCode.get(ref.providerCode());
                out.put(ref.providerCode(), new Found(ref.providerCode(), ref.externalId(), ref.providerName(),
                        runtime.firstLanguage(ref.languages(), ref.providerCode()), ref.title(),
                        ref.coverUrl() != null ? ref.coverUrl() : group.coverUrl(), match,
                        src == null ? null : src.pkgName(), null, null, true));
            }
        }
        return out;
    }

    /**
     * Testa uma extensão não instalada: instala, pesquisa o nome nas fontes dela (nos idiomas do usuário), avalia
     * o melhor resultado de cada fonte e desinstala. O usuário decide depois se instala.
     */
    private void probe(UUID id, String query, ExtensionView ext, Set<String> preinstalled, SourceHunterService.Signal signal) {
        String pkg = ext.pkgName();
        if (preinstalled.contains(pkg)) {
            return;
        }
        runtime.update(id, h -> {
            h.addTemp(pkg); // anotado antes de instalar: se o servidor cair, a limpeza do reinício remove
            h.addLog("Testando " + ext.name() + " (" + ext.lang() + ")…");
        });
        try {
            runtime.withExtensionLock(() -> management.changeExtension(pkg, "install"));
            if (signal.cancel || Thread.currentThread().isInterrupted()) {
                return;
            }
            List<String> languages = settings.languages();
            List<InstalledSource> sources = management.sourcesOf(pkg).stream()
                    .filter(s -> !"all".equals(SourceHunterService.normalizeLang(ext.lang()))
                            || languages.stream().anyMatch(l -> SourceHunterService.normalizeLang(l).equals(s.lang())))
                    .toList();
            int found = 0;
            for (InstalledSource src : sources) {
                if (signal.cancel || Thread.currentThread().isInterrupted()) {
                    return;
                }
                List<RemoteTitle> hits = registry.require(src.providerCode())
                        .search(new SearchQuery(query, new LinkedHashSet<>(languages), Set.of(), 20));
                RemoteTitle best = null;
                double bestMatch = 0;
                for (RemoteTitle r : hits) {
                    double m = Stream.concat(Stream.of(r.title()), r.altTitles() == null ? Stream.empty() : r.altTitles().stream())
                            .filter(Objects::nonNull).mapToDouble(t -> match(query, t)).max().orElse(0);
                    if (m > bestMatch) {
                        best = r;
                        bestMatch = m;
                    }
                }
                if (best == null || bestMatch < MIN_MATCH) {
                    continue;
                }
                found++;
                evaluate(id, new Found(src.providerCode(), best.externalId(), src.name(), src.lang(), best.title(),
                        best.coverUrl(), bestMatch, pkg, ext.name(), ext.iconUrl(), false));
            }
            if (found == 0) {
                runtime.update(id, h -> h.addLog("✗ " + ext.name() + ": não tem o título."));
            }
        } finally {
            // Tempo esgotado/cancelamento interrompem a thread: limpa a interrupção para conseguir desinstalar
            boolean interrupted = Thread.interrupted();
            runtime.uninstallTemp(id, pkg, preinstalled);
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** Mede a fonte (capítulos, teste real de leitura, tempo) e guarda o resultado com a nota. */
    private void evaluate(UUID id, Found f) {
        SourceEvaluator.Measured m = SourceEvaluator.measure(registry.require(f.providerCode()), f.externalId(),
                new LinkedHashSet<>(settings.languages()));
        ExtensionSearchResult r;
        synchronized (resultLock) {
            r = tx.execute(s -> {
                ExtensionSearchResult e = results.findBySearchIdAndProviderCodeAndExternalId(id, f.providerCode(), f.externalId())
                        .orElseGet(() -> new ExtensionSearchResult(id, f.providerCode(), f.externalId()));
                e.setPkgName(f.pkgName());
                e.setExtensionName(f.extensionName() != null ? f.extensionName() : f.sourceName());
                e.setIconUrl(f.iconUrl());
                e.setSourceName(f.sourceName());
                e.setLanguage(f.language());
                e.setRemoteTitle(f.title());
                e.setCoverUrl(f.coverUrl());
                e.setMatchScore(f.match());
                e.setWasInstalled(f.wasInstalled());
                e.apply(m);
                e.setEvaluatedAt(Instant.now());
                List<ExtensionSearchResult> known = new ArrayList<>(results.findBySearchId(id));
                known.removeIf(k -> k.getId() != null && k.getId().equals(e.getId()));
                known.add(e);
                e.applyScore(SourceScore.score(e.measures(), context(known)));
                return results.save(e);
            });
        }
        ExtensionSearchResult saved = r;
        runtime.update(id, h -> h.addLog((saved.isPageTestOk() ? "✓ " : "✗ ") + f.sourceName() + ": \"" + f.title() + "\", nota "
                + saved.getScore() + (saved.isPageTestOk() ? "" : " (leitura falhou: " + saved.getPageTestError() + ")")));
    }

    /** Recalcula as notas no fim (o maior capítulo conhecido muda conforme as fontes são avaliadas). */
    private List<ExtensionSearchResult> rescore(UUID id) {
        synchronized (resultLock) {
            return tx.execute(s -> {
                List<ExtensionSearchResult> all = results.findBySearchId(id);
                SourceScore.Context ctx = context(all);
                all.forEach(e -> e.applyScore(SourceScore.score(e.measures(), ctx)));
                return results.saveAll(all);
            });
        }
    }

    /**
     * Contexto da nota: a cobertura é medida contra a fonte mais completa entre as que têm o mesmo nome (ou, se
     * nenhuma tiver o nome igual, entre todas). Assim um título parecido com 500 capítulos não derruba os outros.
     */
    SourceScore.Context context(List<ExtensionSearchResult> known) {
        List<ExtensionSearchResult> basis = known.stream().filter(k -> k.getMatchScore() >= 0.999).toList();
        if (basis.isEmpty()) {
            basis = known;
        }
        BigDecimal maxChapter = basis.stream().map(ExtensionSearchResult::getLastChapter).filter(Objects::nonNull)
                .max(Comparator.naturalOrder()).orElse(null);
        int maxCount = basis.stream().mapToInt(ExtensionSearchResult::getChapterCount).max().orElse(0);
        return new SourceScore.Context(maxChapter, maxCount, false, settings.languages(), Instant.now());
    }

    /** Semelhança entre o nome pesquisado e um título encontrado (1 = igual, ignorando acentos e pontuação). */
    static double match(String query, String title) {
        return TextNormalizer.similarity(query, title);
    }

    private List<ResultRow> ranking(UUID id) {
        List<ResultRow> out = new ArrayList<>();
        for (ExtensionSearchResult e : results.findBySearchId(id)) {
            out.add(new ResultRow(e.getId().toString(), e.getProviderCode(), e.getExternalId(), e.getPkgName(),
                    e.getExtensionName(), e.getIconUrl(), e.getSourceName(), e.getLanguage(), e.getRemoteTitle(), e.getCoverUrl(),
                    e.getMatchScore(), e.getMatchScore() >= 0.999, e.getScore(), e.getCoverageScore(), e.getFreshnessScore(),
                    e.getPageTestScore(), e.getLanguageScore(), e.getLatencyScore(), e.getChapterCount(), e.getLastChapter(),
                    e.getLastUpdate(), e.isPageTestOk(), e.getPageTestError(), e.getLatencyMs(), e.isWasInstalled(),
                    runtime.available(e.getProviderCode()), e.getEvaluatedAt()));
        }
        out.sort(rankingOrder());
        return out;
    }

    /** Leitura funcionando primeiro, depois a nota; no empate, o nome mais parecido com o pesquisado. */
    static Comparator<ResultRow> rankingOrder() {
        return Comparator.comparing((ResultRow r) -> !r.pageTestOk())
                .thenComparing(Comparator.comparingInt(ResultRow::score).reversed())
                .thenComparing(Comparator.comparingDouble(ResultRow::matchScore).reversed());
    }

    private static SearchView view(SourceHunt h) {
        return new SearchView(h.getId().toString(), h.getQuery(), h.getCandidateLimit(), h.getStatus(), h.getTotal(), h.getDone(),
                h.getCurrentSource(), List.copyOf(h.getLog()), h.getError(), h.getCreatedAt(), h.getStartedAt(), h.getFinishedAt());
    }
}
