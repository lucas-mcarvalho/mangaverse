package com.mangaverse.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.convention.TestBean;

import com.mangaverse.common.ApiException;
import com.mangaverse.content.SourceEvaluationRepository;
import com.mangaverse.content.SourceHunt;
import com.mangaverse.content.SourceHuntRepository;
import com.mangaverse.content.SourceHuntStatus;
import com.mangaverse.content.SourceHunterService;
import com.mangaverse.library.LibraryService;
import com.mangaverse.provider.ProviderRegistry;
import com.mangaverse.provider.SourceManagementService;
import com.mangaverse.provider.spi.ContentProvider;
import com.mangaverse.provider.suwayomi.SuwayomiClient;
import com.mangaverse.provider.suwayomi.SuwayomiTestClients;
import com.mangaverse.settings.SettingsService;

/**
 * Caçada de fontes com o Suwayomi simulado (extensões e fontes via GraphQL em memória) e o conteúdo de cada
 * fonte servido por provedores falsos.
 */
class SourceHuntIntegrationTest extends IntegrationTestBase {

    static final FakeSuwayomi SUWAYOMI = new FakeSuwayomi();

    @TestBean(name = "suwayomiClient", methodName = "fakeSuwayomiClient")
    SuwayomiClient suwayomiClient;

    static SuwayomiClient fakeSuwayomiClient() {
        return SuwayomiTestClients.of(SUWAYOMI.http);
    }

    @Autowired SourceHunterService hunter;
    @Autowired SourceHuntRepository hunts;
    @Autowired SourceEvaluationRepository evaluations;
    @Autowired SourceManagementService management;
    @Autowired LibraryService library;
    @Autowired SettingsService settings;

    final Map<String, FakeProvider> sourcesById = new ConcurrentHashMap<>();
    UUID contentId;

    @BeforeEach
    void setUp() {
        SUWAYOMI.reset();
        lenient().when(registry.require(anyString())).thenAnswer(inv -> provider(inv.getArgument(0)));
        lenient().when(registry.find(anyString())).thenAnswer(inv -> Optional.ofNullable(lookup(inv.getArgument(0))));
        lenient().when(registry.searchPlan(any())).thenReturn(new ProviderRegistry.SearchPlan(List.of(fake), List.of(), 16));

        fake.searchId = "abc";
        fake.searchTitle = "Título abc";
        fake.chapters.add(FakeProvider.chapter("md1", "1"));
        contentId = library.add(admin(), new LibraryService.AddRequest("mangadex", "abc", null, null, null, null, null))
                .getContent().getId();
    }

    @AfterEach
    void releaseGates() {
        sourcesById.values().forEach(p -> {
            if (p.searchGate != null) {
                p.searchGate.countDown();
            }
        });
    }

    private ContentProvider lookup(String code) {
        if ("mangadex".equals(code)) {
            return fake;
        }
        return sourcesById.get(code);
    }

    private ContentProvider provider(String code) {
        ContentProvider p = lookup(code);
        if (p == null) {
            throw ApiException.notFound("Provedor não encontrado ou desabilitado: " + code);
        }
        return p;
    }

    /** Extensão no repositório com uma fonte pt-BR servida por um provedor falso. */
    private FakeProvider extension(String pkg, String name, String sourceId) {
        SUWAYOMI.add(pkg, name, "pt-BR").source(sourceId, name, "pt-BR");
        FakeProvider p = new FakeProvider("suwayomi:" + sourceId);
        sourcesById.put("suwayomi:" + sourceId, p);
        return p;
    }

    /** Recarrega a lista de extensões e fontes depois de montar o repositório simulado. */
    private void syncRepository() {
        management.refreshExtensions();
        management.syncSuwayomiSources();
    }

    private SourceHunt runHunt() {
        hunter.start(contentId);
        return awaitFinished();
    }

    private SourceHunt awaitFinished() {
        await(() -> hunts.findFirstByContentIdOrderByCreatedAtDesc(contentId).map(h -> !h.getStatus().active()).orElse(false));
        return hunts.findFirstByContentIdOrderByCreatedAtDesc(contentId).orElseThrow();
    }

    private static void await(BooleanSupplier condition) {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("Tempo esgotado esperando a caçada");
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
            }
        }
    }

    @Test
    void installsSourceWithoutTheWorkAndUninstallsIt() {
        FakeProvider other = extension("eu.kanade.tachiyomi.extension.pt.vazia", "Vazia", "101");
        other.searchTitle = "Outra obra qualquer";
        SUWAYOMI.add("eu.kanade.tachiyomi.extension.pt.instalada", "Já Instalada", "pt-BR").source("199", "Já Instalada", "pt-BR").installed();
        syncRepository();

        SourceHunt hunt = runHunt();

        assertThat(hunt.getStatus()).isEqualTo(SourceHuntStatus.DONE);
        assertThat(SUWAYOMI.actions).containsExactly(
                "install:eu.kanade.tachiyomi.extension.pt.vazia", "uninstall:eu.kanade.tachiyomi.extension.pt.vazia");
        assertThat(SUWAYOMI.isInstalled("eu.kanade.tachiyomi.extension.pt.instalada")).isTrue(); // nunca mexe nas que já existiam
        assertThat(hunt.getTempPackages()).isEmpty();
        assertThat(hunt.getKeptPackages()).isEmpty();
        assertThat(hunt.getDone()).isEqualTo(hunt.getTotal());
        assertThat(hunt.getLog()).anyMatch(l -> l.contains("Vazia: não tem a obra"));
        assertThat(evaluations.findByContentIdOrderByScoreDesc(contentId))
                .noneMatch(e -> e.getProviderCode().equals("suwayomi:101"));
    }

    @Test
    void sourceWithTheWorkButFailingReadTestIsRankedLowAndUninstalled() {
        FakeProvider broken = extension("eu.kanade.tachiyomi.extension.pt.quebrada", "Quebrada", "102");
        broken.searchId = "q1";
        broken.searchTitle = "Titulo ABC";
        broken.chapters.add(FakeProvider.chapter("q-1", "1"));
        broken.chapters.add(FakeProvider.chapter("q-2", "2"));
        broken.failPages = true;
        FakeProvider good = extension("eu.kanade.tachiyomi.extension.pt.boa", "Boa", "103");
        good.searchId = "b1";
        good.searchTitle = "Título abc";
        good.chapters.add(FakeProvider.chapter("b-1", "1"));
        good.chapters.add(FakeProvider.chapter("b-2", "2"));
        syncRepository();

        SourceHunt hunt = runHunt();

        assertThat(hunt.getStatus()).isEqualTo(SourceHuntStatus.DONE);
        assertThat(SUWAYOMI.isInstalled("eu.kanade.tachiyomi.extension.pt.quebrada")).isFalse();
        assertThat(SUWAYOMI.isInstalled("eu.kanade.tachiyomi.extension.pt.boa")).isTrue();
        assertThat(hunt.getKeptPackages()).containsExactly("eu.kanade.tachiyomi.extension.pt.boa");
        assertThat(hunt.getTempPackages()).isEmpty();
        assertThat(sources.count()).isEqualTo(1); // nada é vinculado sozinho

        var ranking = hunter.status(contentId).ranking();
        assertThat(ranking.get(0).providerCode()).isEqualTo("suwayomi:103");
        assertThat(ranking.get(0).pageTestOk()).isTrue();
        assertThat(ranking.get(0).installed()).isTrue();
        assertThat(ranking.get(0).linked()).isFalse();
        assertThat(ranking.get(0).pkgName()).isEqualTo("eu.kanade.tachiyomi.extension.pt.boa");
        var failed = ranking.stream().filter(r -> r.providerCode().equals("suwayomi:102")).findFirst().orElseThrow();
        assertThat(failed.pageTestOk()).isFalse();
        assertThat(failed.pageTestError()).isEqualTo("Fonte indisponível (simulado)");
        assertThat(failed.score()).isLessThanOrEqualTo(20);
        assertThat(failed.coverageScore()).isEqualTo(40); // componentes continuam visíveis
        assertThat(failed.installed()).isFalse();
        // a fonte já vinculada também entra no ranking
        assertThat(ranking).anyMatch(r -> r.providerCode().equals("mangadex") && r.linked());
    }

    @Test
    void cancellingUninstallsTemporaryExtensions() {
        FakeProvider slow = extension("eu.kanade.tachiyomi.extension.pt.lenta", "Lenta", "104");
        slow.searchGate = new CountDownLatch(1);
        slow.searchTitle = "Título abc";
        syncRepository();

        hunter.start(contentId);
        await(() -> slow.searches.get() > 0); // instalada e pesquisando
        assertThat(SUWAYOMI.isInstalled("eu.kanade.tachiyomi.extension.pt.lenta")).isTrue();
        hunter.cancel(contentId);
        SourceHunt hunt = awaitFinished();

        assertThat(hunt.getStatus()).isEqualTo(SourceHuntStatus.CANCELLED);
        assertThat(SUWAYOMI.isInstalled("eu.kanade.tachiyomi.extension.pt.lenta")).isFalse();
        assertThat(SUWAYOMI.actions).endsWith("uninstall:eu.kanade.tachiyomi.extension.pt.lenta");
        assertThat(hunt.getTempPackages()).isEmpty();
    }

    @Test
    void adultExtensionsAreSkippedWhenAdultModeIsOff() {
        assertThat(settings.adultMode()).isFalse();
        FakeProvider adult = extension("eu.kanade.tachiyomi.extension.pt.adultabr", "Adulta BR", "105");
        SUWAYOMI.extensions.get("eu.kanade.tachiyomi.extension.pt.adultabr").adult();
        adult.searchTitle = "Título abc";
        FakeProvider normal = extension("eu.kanade.tachiyomi.extension.pt.normal", "Normal", "106");
        normal.searchTitle = "Outra obra";
        syncRepository();

        SourceHunt hunt = runHunt();

        assertThat(hunt.getStatus()).isEqualTo(SourceHuntStatus.DONE);
        assertThat(SUWAYOMI.actions).noneMatch(a -> a.contains("adultabr"));
        assertThat(SUWAYOMI.actions).contains("install:eu.kanade.tachiyomi.extension.pt.normal");
        assertThat(adult.searches.get()).isZero();
    }

    @Test
    void restartCancelsRunningHuntAndUninstallsItsTemporaryExtensions() {
        SUWAYOMI.add("eu.kanade.tachiyomi.extension.pt.orfa", "Órfã", "pt-BR").source("107", "Órfã", "pt-BR").installed();
        SUWAYOMI.add("eu.kanade.tachiyomi.extension.pt.antes", "Antes", "pt-BR").source("108", "Antes", "pt-BR").installed();
        syncRepository();
        SourceHunt interrupted = new SourceHunt(contentId);
        interrupted.setStatus(SourceHuntStatus.RUNNING);
        interrupted.setPreinstalledPackages(List.of("eu.kanade.tachiyomi.extension.pt.antes"));
        interrupted.addTemp("eu.kanade.tachiyomi.extension.pt.orfa");
        interrupted.addTemp("eu.kanade.tachiyomi.extension.pt.antes"); // nunca deveria acontecer, mas é protegido
        hunts.save(interrupted);

        hunter.recoverInterrupted();
        await(() -> !SUWAYOMI.isInstalled("eu.kanade.tachiyomi.extension.pt.orfa"));
        await(() -> hunts.findById(interrupted.getId()).orElseThrow().getTempPackages().isEmpty());

        SourceHunt after = hunts.findById(interrupted.getId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(SourceHuntStatus.CANCELLED);
        assertThat(after.getError()).contains("reiniciou");
        assertThat(SUWAYOMI.isInstalled("eu.kanade.tachiyomi.extension.pt.antes")).isTrue();
        assertThat(SUWAYOMI.actions).containsExactly("uninstall:eu.kanade.tachiyomi.extension.pt.orfa");
    }

    @Test
    void onlyOneActiveHuntPerTitle() {
        FakeProvider slow = extension("eu.kanade.tachiyomi.extension.pt.lenta2", "Lenta 2", "109");
        slow.searchGate = new CountDownLatch(1);
        syncRepository();

        var first = hunter.start(contentId);
        var second = hunter.start(contentId);
        assertThat(second.hunt().id()).isEqualTo(first.hunt().id());

        slow.searchGate.countDown();
        assertThat(awaitFinished().getStatus()).isEqualTo(SourceHuntStatus.DONE);
    }
}
