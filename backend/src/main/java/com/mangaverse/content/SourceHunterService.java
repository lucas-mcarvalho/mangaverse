package com.mangaverse.content;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.mangaverse.common.ApiException;
import com.mangaverse.config.SourceHuntProperties;
import com.mangaverse.provider.Provider;
import com.mangaverse.provider.ProviderRegistry;
import com.mangaverse.provider.ProviderRepository;
import com.mangaverse.provider.ProviderType;
import com.mangaverse.provider.SourceManagementService;
import com.mangaverse.provider.SourceManagementService.ExtensionView;
import com.mangaverse.provider.SourceManagementService.InstalledSource;
import com.mangaverse.provider.spi.ContentType;
import com.mangaverse.provider.spi.RemoteTitle;
import com.mangaverse.provider.spi.SearchQuery;
import com.mangaverse.search.AggregatedResult;
import com.mangaverse.search.SearchAggregator;
import com.mangaverse.search.SearchService;
import com.mangaverse.settings.SettingsService;

import jakarta.annotation.PreDestroy;

/**
 * Caçador de fontes: avalia as fontes instaladas que têm o título e sonda extensões ainda não instaladas do
 * repositório (instala temporariamente, pesquisa, confirma a obra e testa a leitura). Extensões boas ficam
 * instaladas para o usuário escolher no ranking; as outras são desinstaladas. Nada é vinculado sozinho.
 * <p>
 * As caçadas rodam uma de cada vez (fila), com 1–2 fontes sondadas ao mesmo tempo, para não derrubar o Suwayomi.
 */
@Service
public class SourceHunterService {

    private static final Logger log = LoggerFactory.getLogger(SourceHunterService.class);
    static final Set<SourceHuntStatus> ACTIVE = EnumSet.of(SourceHuntStatus.PENDING, SourceHuntStatus.RUNNING);

    private final ContentRepository contents;
    private final ContentSourceRepository contentSources;
    private final SourceHuntRepository hunts;
    private final SourceEvaluationRepository evaluations;
    private final SourceEvaluator evaluator;
    private final SourceFinderService finder;
    private final SearchService searchService;
    private final SourceManagementService management;
    private final ProviderRegistry registry;
    private final ProviderRepository providers;
    private final SettingsService settings;
    private final SourceHuntProperties props;
    private final TransactionTemplate tx;
    /** Uma caçada por vez: a fila protege o Suwayomi e evita instalar/desinstalar a mesma extensão em paralelo. */
    private final ExecutorService huntExecutor = Executors.newSingleThreadExecutor(Thread.ofPlatform().name("source-hunt").factory());
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
    /** Instalar/desinstalar sincroniza a tabela de provedores: uma mudança de extensão por vez. */
    private final ReentrantLock extensionLock = new ReentrantLock();
    private final Map<UUID, Signal> running = new ConcurrentHashMap<>();
    private final Object stateLock = new Object();

    static final class Signal {
        volatile boolean cancel;
        final List<Future<?>> inFlight = new CopyOnWriteArrayList<>();
    }

    public SourceHunterService(ContentRepository contents, ContentSourceRepository contentSources, SourceHuntRepository hunts,
                               SourceEvaluationRepository evaluations, SourceEvaluator evaluator, SourceFinderService finder,
                               SearchService searchService, SourceManagementService management, ProviderRegistry registry,
                               ProviderRepository providers, SettingsService settings, SourceHuntProperties props,
                               PlatformTransactionManager txManager) {
        this.contents = contents;
        this.contentSources = contentSources;
        this.hunts = hunts;
        this.evaluations = evaluations;
        this.evaluator = evaluator;
        this.finder = finder;
        this.searchService = searchService;
        this.management = management;
        this.registry = registry;
        this.providers = providers;
        this.settings = settings;
        this.props = props;
        this.tx = new TransactionTemplate(txManager);
    }

    // ------------------------------------------------------------------ visões

    public record HuntView(String id, SourceHuntStatus status, int total, int done, String currentSource, List<String> log,
                           String error, Instant createdAt, Instant startedAt, Instant finishedAt, List<String> keptPackages) {
    }

    /**
     * Linha do ranking. {@code linked}: já vinculada ao título; {@code installed}: a fonte continua disponível;
     * {@code canUninstall}: extensão do Suwayomi que nenhum título da biblioteca usa.
     */
    public record RankingRow(String id, String providerCode, String externalId, String sourceName, String language,
                             String remoteTitle, String pkgName, int score, int coverageScore, int freshnessScore,
                             int pageTestScore, int languageScore, int latencyScore, int chapterCount, BigDecimal lastChapter,
                             Instant lastUpdate, boolean pageTestOk, String pageTestError, Integer latencyMs,
                             Instant evaluatedAt, boolean installedByHunt, boolean linked, boolean installed,
                             boolean canUninstall) {
    }

    public record HuntResponse(HuntView hunt, List<RankingRow> ranking) {
    }

    // ------------------------------------------------------------------ API

    /** Inicia (ou devolve a que já está ativa) uma caçada para o título. */
    public HuntResponse start(UUID contentId) {
        if (!contents.existsById(contentId)) {
            throw ApiException.notFound("Conteúdo não encontrado.");
        }
        SourceHunt hunt;
        try {
            hunt = tx.execute(s -> hunts.findFirstByContentIdOrderByCreatedAtDesc(contentId)
                    .filter(h -> h.getStatus().active())
                    .orElseGet(() -> hunts.saveAndFlush(new SourceHunt(contentId))));
        } catch (DataIntegrityViolationException e) {
            hunt = hunts.findFirstByContentIdOrderByCreatedAtDesc(contentId).orElseThrow(() -> e);
        }
        if (hunt.getStatus() == SourceHuntStatus.PENDING && !running.containsKey(hunt.getId())) {
            UUID id = hunt.getId();
            enqueue(id, signal -> run(id, signal));
            log.info("Caçada de fontes {} na fila para {}", id, contentId);
        }
        return status(contentId);
    }

    /** Põe um job na fila das caçadas: um por vez (caçada de um título ou busca em todas as extensões). */
    void enqueue(UUID id, Consumer<Signal> job) {
        running.put(id, new Signal());
        huntExecutor.submit(() -> {
            Signal signal = running.computeIfAbsent(id, k -> new Signal());
            try {
                job.accept(signal);
            } finally {
                running.remove(id);
            }
        });
    }

    /** Última caçada do título e o ranking das fontes avaliadas. */
    public HuntResponse status(UUID contentId) {
        if (!contents.existsById(contentId)) {
            throw ApiException.notFound("Conteúdo não encontrado.");
        }
        HuntView view = hunts.findFirstByContentIdOrderByCreatedAtDesc(contentId).map(SourceHunterService::view).orElse(null);
        return new HuntResponse(view, ranking(contentId));
    }

    /** Cancela a caçada ativa; as extensões temporárias são desinstaladas na limpeza. */
    public HuntResponse cancel(UUID contentId) {
        SourceHunt hunt = hunts.findFirstByContentIdOrderByCreatedAtDesc(contentId)
                .filter(h -> h.getStatus().active())
                .orElseThrow(() -> ApiException.notFound("Não há caçada em andamento para este título."));
        requestCancel(hunt);
        return status(contentId);
    }

    /** Pede o cancelamento de uma caçada/busca ativa; a limpeza desinstala as extensões temporárias. */
    void requestCancel(SourceHunt hunt) {
        Signal signal = running.get(hunt.getId());
        if (signal != null) {
            signal.cancel = true;
            signal.inFlight.forEach(f -> f.cancel(true));
        }
        if (hunt.getStatus() == SourceHuntStatus.PENDING) {
            update(hunt.getId(), h -> {
                if (h.getStatus() == SourceHuntStatus.PENDING) {
                    h.setStatus(SourceHuntStatus.CANCELLED);
                    h.setFinishedAt(Instant.now());
                    h.addLog("Cancelada antes de começar.");
                }
            });
        } else {
            update(hunt.getId(), h -> h.addLog("Cancelando…"));
        }
        log.info("Cancelamento pedido para a caçada {}", hunt.getId());
    }

    /** Ao subir: caçadas interrompidas pelo reinício viram canceladas e as extensões temporárias são removidas. */
    @EventListener(ApplicationReadyEvent.class)
    public void recoverInterrupted() {
        List<SourceHunt> interrupted = hunts.findByStatusIn(ACTIVE);
        for (SourceHunt h : interrupted) {
            List<String> temp = List.copyOf(h.getTempPackages());
            update(h.getId(), x -> {
                x.setStatus(SourceHuntStatus.CANCELLED);
                x.setFinishedAt(Instant.now());
                x.setCurrentSource(null);
                x.setError("Interrompida: o servidor reiniciou durante a caçada.");
                x.addLog("Interrompida pelo reinício do servidor.");
            });
            if (!temp.isEmpty()) {
                // Na fila das caçadas: nenhuma nova começa antes de a limpeza terminar
                huntExecutor.submit(() -> cleanup(h.getId(), h.getPreinstalledPackages()));
            }
        }
        if (!interrupted.isEmpty()) {
            log.info("{} caçada(s) de fontes interrompida(s) pelo reinício foram canceladas", interrupted.size());
        }
    }

    // ------------------------------------------------------------------ execução

    void run(UUID huntId, Signal signal) {
        try {
            SourceHunt hunt = hunts.findById(huntId).orElse(null);
            if (hunt == null || hunt.getStatus() != SourceHuntStatus.PENDING) {
                return; // cancelada enquanto estava na fila
            }
            Content content = contents.findById(hunt.getContentId()).orElse(null);
            if (content == null) {
                finish(huntId, SourceHuntStatus.FAILED, "O título foi removido.");
                return;
            }
            update(huntId, h -> {
                h.setStatus(SourceHuntStatus.RUNNING);
                h.setStartedAt(Instant.now());
                h.addLog("Caçada iniciada para \"" + content.getTitle() + "\".");
            });
            hunt(huntId, content, signal);
            cleanup(huntId, null); // sobras de etapas que estouraram o tempo
            List<SourceEvaluation> ranked = evaluator.rescore(content.getId());
            if (signal.cancel) {
                finish(huntId, SourceHuntStatus.CANCELLED, null);
            } else {
                long good = ranked.stream().filter(e -> e.isPageTestOk() && e.getScore() >= props.minScore()).count();
                update(huntId, h -> h.addLog("Concluída: " + good + " fonte(s) aprovada(s) de " + ranked.size() + " avaliada(s)."));
                finish(huntId, SourceHuntStatus.DONE, null);
            }
        } catch (RuntimeException e) {
            log.error("Caçada de fontes {} falhou", huntId, e);
            cleanup(huntId, null);
            finish(huntId, signal.cancel ? SourceHuntStatus.CANCELLED : SourceHuntStatus.FAILED, e.getMessage());
        }
    }

    private void hunt(UUID huntId, Content content, Signal signal) {
        SourceFinderService.WorkTitles titles = finder.titlesOf(content);
        List<String> languages = settings.languages();

        // Fontes instaladas: o que a pesquisa normal já encontra
        Map<String, SourceEvaluator.Candidate> installedMatches = installedMatches(content, titles, huntId);

        // Extensões não instaladas do repositório
        List<ExtensionView> candidates = List.of();
        Set<String> preinstalled = Set.of();
        if (management.suwayomiStatus().online()) {
            try {
                List<ExtensionView> all = management.extensions(null, null, null);
                preinstalled = new HashSet<>(all.stream().filter(ExtensionView::installed).map(ExtensionView::pkgName).toList());
                candidates = candidates(all.stream().filter(e -> !e.installed()).toList(), content.getType(), languages,
                        settings.adultMode(), props.maxCandidates());
            } catch (RuntimeException e) {
                update(huntId, h -> h.addLog("Não foi possível listar as extensões: " + e.getMessage()));
            }
        } else {
            update(huntId, h -> h.addLog("Suwayomi indisponível: só as fontes já instaladas serão avaliadas."));
        }
        Set<String> pre = preinstalled;
        List<ExtensionView> toProbe = candidates;
        int total = installedMatches.size() + toProbe.size();
        update(huntId, h -> {
            h.setPreinstalledPackages(List.copyOf(pre));
            h.setTotal(total);
            h.addLog(installedMatches.size() + " fonte(s) instalada(s) com o título; " + toProbe.size() + " extensão(ões) para sondar.");
        });

        ExecutorService pool = Executors.newFixedThreadPool(props.concurrency(), Thread.ofVirtual().name("source-hunt-", 0).factory());
        try {
            List<Future<?>> tasks = new ArrayList<>();
            for (SourceEvaluator.Candidate c : installedMatches.values()) {
                tasks.add(pool.submit(() -> step(huntId, signal, c.sourceName(), () -> evaluateInstalled(huntId, content, c))));
            }
            for (ExtensionView ext : toProbe) {
                tasks.add(pool.submit(() -> step(huntId, signal, ext.name(), () -> probe(huntId, content, titles, ext, pre, signal))));
            }
            for (Future<?> t : tasks) {
                try {
                    t.get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    signal.cancel = true;
                    break;
                } catch (ExecutionException e) {
                    log.warn("Etapa da caçada {} falhou: {}", huntId, e.getCause() == null ? e.getMessage() : e.getCause().getMessage());
                }
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /** Executa uma etapa com o tempo limite por fonte e atualiza o progresso. */
    void step(UUID huntId, Signal signal, String name, Runnable work) {
        if (signal.cancel) {
            return;
        }
        update(huntId, h -> h.setCurrentSource(name));
        Future<?> f = workers.submit(work);
        signal.inFlight.add(f);
        try {
            f.get(props.sourceTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            f.cancel(true);
            update(huntId, h -> h.addLog("✗ " + name + ": tempo esgotado (" + props.sourceTimeout().toSeconds() + " s)."));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.CancellationException e) {
            // cancelada pelo usuário
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            update(huntId, h -> h.addLog("✗ " + name + ": " + SourceEvaluator.reason(cause)));
        } finally {
            signal.inFlight.remove(f);
            update(huntId, h -> h.setDone(h.getDone() + 1));
        }
    }

    /** Pesquisa o título nas fontes instaladas e devolve as que têm a mesma obra (inclusive as já vinculadas). */
    private Map<String, SourceEvaluator.Candidate> installedMatches(Content content, SourceFinderService.WorkTitles titles, UUID huntId) {
        Set<String> linkedKeys = new HashSet<>();
        for (ContentSource s : contentSources.findByContentId(content.getId())) {
            linkedKeys.add(s.getProvider().getCode() + "|" + s.getExternalId());
        }
        Map<String, String> pkgByCode = new java.util.HashMap<>();
        try {
            management.installedSources().forEach(s -> pkgByCode.put(s.providerCode(), s.pkgName()));
        } catch (RuntimeException e) {
            log.debug("Sem lista de fontes do Suwayomi: {}", e.getMessage());
        }
        Set<ContentType> types = content.getType().isComic() ? Set.of(ContentType.COMIC) : Set.of();
        Map<String, SourceEvaluator.Candidate> out = new LinkedHashMap<>();
        for (String query : titles.queries()) {
            SearchService.SearchResponse response;
            try {
                response = searchService.search(query, types, null);
            } catch (RuntimeException e) {
                update(huntId, h -> h.addLog("Pesquisa por \"" + query + "\" falhou: " + e.getMessage()));
                continue;
            }
            for (AggregatedResult group : response.results()) {
                if (!SourceFinderService.sameWork(group, content, linkedKeys, titles.names())) {
                    continue;
                }
                for (AggregatedResult.SourceRef ref : group.sources()) {
                    boolean linked = linkedKeys.contains(ref.providerCode() + "|" + ref.externalId());
                    if (ref.inLibrary() && !linked) {
                        continue; // vinculada a outro título da biblioteca
                    }
                    // Uma entrada por fonte (a mesma fonte pode listar a obra duas vezes)
                    out.putIfAbsent(ref.providerCode(), new SourceEvaluator.Candidate(ref.providerCode(), ref.externalId(),
                            ref.providerName(), firstLanguage(ref.languages(), ref.providerCode()), ref.title(),
                            pkgByCode.get(ref.providerCode()), false));
                }
            }
        }
        return out;
    }

    private void evaluateInstalled(UUID huntId, Content content, SourceEvaluator.Candidate c) {
        SourceEvaluation e = evaluator.evaluate(content.getId(), c, true);
        update(huntId, h -> h.addLog((e.isPageTestOk() ? "✓ " : "✗ ") + c.sourceName() + ": nota " + e.getScore()
                + (e.isPageTestOk() ? "" : " (leitura falhou: " + e.getPageTestError() + ")")));
    }

    /**
     * Sonda uma extensão não instalada: instala, pesquisa os nomes da obra, avalia e decide se fica.
     * Em qualquer saída que não seja "aprovada" a extensão é desinstalada.
     */
    private void probe(UUID huntId, Content content, SourceFinderService.WorkTitles titles, ExtensionView ext,
                       Set<String> preinstalled, Signal signal) {
        String pkg = ext.pkgName();
        if (preinstalled.contains(pkg)) {
            return;
        }
        boolean keep = false;
        update(huntId, h -> {
            h.addTemp(pkg); // anotado antes de instalar: se o servidor cair, a limpeza do reinício remove
            h.addLog("Instalando " + ext.name() + " (" + ext.lang() + ")…");
        });
        try {
            withExtensionLock(() -> management.changeExtension(pkg, "install"));
            if (signal.cancel || Thread.currentThread().isInterrupted()) {
                return;
            }
            List<String> languages = settings.languages();
            List<InstalledSource> sources = management.sourcesOf(pkg).stream()
                    .filter(s -> !"all".equals(normalizeLang(ext.lang())) || languages.stream().anyMatch(l -> normalizeLang(l).equals(s.lang())))
                    .toList();
            if (sources.isEmpty()) {
                update(huntId, h -> h.addLog("✗ " + ext.name() + ": nenhuma fonte nos seus idiomas."));
                return;
            }
            SourceEvaluation best = null;
            for (InstalledSource src : sources) {
                if (signal.cancel || Thread.currentThread().isInterrupted()) {
                    return;
                }
                Optional<RemoteTitle> match = findWork(src.providerCode(), content, titles, languages);
                if (match.isEmpty()) {
                    continue;
                }
                RemoteTitle t = match.get();
                SourceEvaluation e = evaluator.evaluate(content.getId(), new SourceEvaluator.Candidate(src.providerCode(),
                        t.externalId(), src.name(), src.lang(), t.title(), pkg, true), false);
                if (best == null || e.getScore() > best.getScore()) {
                    best = e;
                }
            }
            if (best == null) {
                update(huntId, h -> h.addLog("✗ " + ext.name() + ": não tem a obra."));
                return;
            }
            SourceEvaluation b = best;
            if (!b.isPageTestOk()) {
                update(huntId, h -> h.addLog("✗ " + ext.name() + ": tem a obra, mas a leitura falhou (" + b.getPageTestError() + ")."));
                return;
            }
            if (b.getScore() < props.minScore()) {
                update(huntId, h -> h.addLog("✗ " + ext.name() + ": nota baixa (" + b.getScore() + ")."));
                return;
            }
            if (signal.cancel || Thread.currentThread().isInterrupted()) {
                return; // cancelada ou tempo esgotado no meio da avaliação
            }
            keep = true;
            disableOtherLanguages(sources, ext);
            update(huntId, h -> {
                h.keep(pkg);
                h.addLog("✓ " + ext.name() + ": nota " + b.getScore() + " — mantida instalada.");
            });
        } finally {
            if (!keep) {
                // Tempo esgotado/cancelamento interrompem a thread: limpa a interrupção para conseguir desinstalar
                boolean interrupted = Thread.interrupted();
                uninstallTemp(huntId, pkg, preinstalled);
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }

    /** Pesquisa cada nome da obra numa fonte até achar um resultado que seja a mesma obra. */
    private Optional<RemoteTitle> findWork(String providerCode, Content content, SourceFinderService.WorkTitles titles, List<String> languages) {
        var provider = registry.require(providerCode);
        for (String query : titles.queries()) {
            List<RemoteTitle> results = provider.search(new SearchQuery(query, new LinkedHashSet<>(languages), Set.of(), 10));
            List<AggregatedResult> groups = new SearchAggregator(settings.preferredLanguage(), Map.of()).aggregate(query, results);
            for (AggregatedResult g : groups) {
                if (SourceFinderService.sameWork(g, content, Set.of(), titles.names())) {
                    return results.stream().filter(r -> r.externalId().equals(g.sources().get(0).externalId())).findFirst();
                }
            }
        }
        return Optional.empty();
    }

    /** Extensões multilíngues ("all"): só as fontes nos idiomas do usuário ficam na pesquisa. */
    private void disableOtherLanguages(List<InstalledSource> kept, ExtensionView ext) {
        if (!"all".equals(normalizeLang(ext.lang()))) {
            return;
        }
        Set<String> keptCodes = new HashSet<>(kept.stream().map(InstalledSource::providerCode).toList());
        tx.executeWithoutResult(s -> {
            for (InstalledSource src : management.sourcesOf(ext.pkgName())) {
                if (!keptCodes.contains(src.providerCode())) {
                    providers.findByCode(src.providerCode()).ifPresent(p -> p.setEnabled(false));
                }
            }
        });
    }

    void uninstallTemp(UUID huntId, String pkg, Set<String> preinstalled) {
        if (preinstalled != null && preinstalled.contains(pkg)) {
            update(huntId, h -> h.removeTemp(pkg));
            return; // nunca desinstala o que já estava instalado antes da caçada
        }
        try {
            withExtensionLock(() -> management.changeExtension(pkg, "uninstall"));
            update(huntId, h -> h.removeTemp(pkg));
        } catch (RuntimeException e) {
            // continua anotada como temporária: a limpeza seguinte tenta de novo
            log.warn("Não foi possível desinstalar a extensão temporária {}: {}", pkg, e.getMessage());
            update(huntId, h -> h.addLog("Não foi possível desinstalar " + pkg + ": " + e.getMessage()));
        }
    }

    /** Desinstala as extensões temporárias que sobraram (cancelamento, falha ou reinício). */
    void cleanup(UUID huntId, List<String> preinstalledOverride) {
        SourceHunt hunt = hunts.findById(huntId).orElse(null);
        if (hunt == null || hunt.getTempPackages().isEmpty()) {
            return;
        }
        Set<String> pre = new HashSet<>(preinstalledOverride != null ? preinstalledOverride : hunt.getPreinstalledPackages());
        List<String> temp = List.copyOf(hunt.getTempPackages());
        update(huntId, h -> h.addLog("Limpeza: desinstalando " + temp.size() + " extensão(ões) temporária(s)."));
        for (String pkg : temp) {
            uninstallTemp(huntId, pkg, pre);
        }
    }

    void finish(UUID huntId, SourceHuntStatus status, String error) {
        update(huntId, h -> {
            h.setStatus(status);
            h.setFinishedAt(Instant.now());
            h.setCurrentSource(null);
            if (error != null) {
                h.setError(error);
                h.addLog("Erro: " + error);
            }
            if (status == SourceHuntStatus.CANCELLED) {
                h.addLog(h.getQuery() == null ? "Caçada cancelada." : "Busca cancelada.");
            }
        });
        log.info("Caçada de fontes {} terminou: {}", huntId, status);
    }

    /** Atualiza a caçada no banco (as etapas paralelas passam por aqui uma de cada vez). */
    void update(UUID huntId, Consumer<SourceHunt> change) {
        synchronized (stateLock) {
            tx.executeWithoutResult(s -> hunts.findById(huntId).ifPresent(change));
        }
    }

    void withExtensionLock(Runnable r) {
        extensionLock.lock();
        try {
            r.run();
        } finally {
            extensionLock.unlock();
        }
    }

    // ------------------------------------------------------------------ seleção e ranking

    /**
     * Extensões a sondar: idiomas do usuário (na ordem dele) e depois as multilíngues; sem obsoletas e sem +18 com
     * o modo +18 desligado. Para HQs as extensões de HQ vêm primeiro; para mangás/manhwas elas ficam de fora.
     * Sem tipo (busca por nome) entram todas.
     */
    static List<ExtensionView> candidates(List<ExtensionView> notInstalled, ContentType type, List<String> languages,
                                          boolean adultMode, int limit) {
        List<String> langs = languages.stream().map(SourceHunterService::normalizeLang).toList();
        boolean comic = type != null && type.isComic();
        return notInstalled.stream()
                .filter(e -> !e.installed() && !e.obsolete())
                .filter(e -> adultMode || !e.adult())
                .filter(e -> langRank(e.lang(), langs) < Integer.MAX_VALUE)
                .filter(e -> type == null || comic || !SourceManagementService.comicExtension(e.pkgName()))
                .sorted(Comparator.comparingInt((ExtensionView e) -> comic && SourceManagementService.comicExtension(e.pkgName()) ? 0 : 1)
                        .thenComparingInt(e -> langRank(e.lang(), langs))
                        .thenComparing(e -> e.name() == null ? "" : e.name().toLowerCase(Locale.ROOT)))
                .limit(Math.max(0, limit))
                .toList();
    }

    private static int langRank(String lang, List<String> langs) {
        String l = normalizeLang(lang);
        int idx = langs.indexOf(l);
        if (idx >= 0) {
            return idx;
        }
        return "all".equals(l) ? langs.size() : Integer.MAX_VALUE;
    }

    private List<RankingRow> ranking(UUID contentId) {
        Set<String> linkedKeys = new HashSet<>();
        for (ContentSource s : contentSources.findByContentId(contentId)) {
            linkedKeys.add(s.getProvider().getCode() + "|" + s.getExternalId());
        }
        List<InstalledSource> installed;
        try {
            installed = management.installedSources();
        } catch (RuntimeException e) {
            installed = List.of();
        }
        Map<String, List<String>> codesByPkg = new java.util.HashMap<>();
        installed.forEach(s -> codesByPkg.computeIfAbsent(s.pkgName(), k -> new ArrayList<>()).add(s.providerCode()));
        List<RankingRow> out = new ArrayList<>();
        for (SourceEvaluation e : evaluations.findByContentIdOrderByScoreDesc(contentId)) {
            boolean available = available(e.getProviderCode());
            boolean linked = linkedKeys.contains(e.getProviderCode() + "|" + e.getExternalId());
            boolean canUninstall = e.getPkgName() != null && codesByPkg.containsKey(e.getPkgName())
                    && codesByPkg.get(e.getPkgName()).stream().noneMatch(this::usedByLibrary);
            out.add(new RankingRow(e.getId().toString(), e.getProviderCode(), e.getExternalId(), e.getSourceName(),
                    e.getLanguage(), e.getRemoteTitle(), e.getPkgName(), e.getScore(), e.getCoverageScore(),
                    e.getFreshnessScore(), e.getPageTestScore(), e.getLanguageScore(), e.getLatencyScore(),
                    e.getChapterCount(), e.getLastChapter(), e.getLastUpdate(), e.isPageTestOk(), e.getPageTestError(),
                    e.getLatencyMs(), e.getEvaluatedAt(), e.isInstalledByHunt(), linked, available, canUninstall));
        }
        out.sort(Comparator.comparingInt(RankingRow::score).reversed().thenComparing(r -> !r.pageTestOk()));
        return out;
    }

    /** A fonte existe e pode ser usada (as do Suwayomi somem da pesquisa quando a extensão é desinstalada). */
    boolean available(String providerCode) {
        Optional<Provider> provider = providers.findByCode(providerCode);
        return provider.isPresent() && (provider.get().getType() != ProviderType.SUWAYOMI_SOURCE || provider.get().isSupportsSearch());
    }

    private boolean usedByLibrary(String providerCode) {
        return providers.findByCode(providerCode).map(p -> contentSources.existsByProviderId(p.getId())).orElse(false);
    }

    String firstLanguage(Set<String> languages, String providerCode) {
        if (languages != null && !languages.isEmpty()) {
            return languages.iterator().next();
        }
        return providers.findByCode(providerCode).map(Provider::getLanguage).orElse(null);
    }

    private static HuntView view(SourceHunt h) {
        return new HuntView(h.getId().toString(), h.getStatus(), h.getTotal(), h.getDone(), h.getCurrentSource(),
                List.copyOf(h.getLog()), h.getError(), h.getCreatedAt(), h.getStartedAt(), h.getFinishedAt(),
                List.copyOf(h.getKeptPackages()));
    }

    static String normalizeLang(String lang) {
        return lang == null ? "" : SourceManagementService.normalizeLang(lang);
    }

    /** Para os testes: espera a fila de caçadas esvaziar. */
    boolean isRunning(UUID huntId) {
        return running.containsKey(huntId);
    }

    @PreDestroy
    void shutdown() {
        // Não espera: caçadas interrompidas são canceladas e limpas na próxima inicialização
        running.values().forEach(s -> s.cancel = true);
        huntExecutor.shutdownNow();
        workers.shutdownNow();
    }
}
