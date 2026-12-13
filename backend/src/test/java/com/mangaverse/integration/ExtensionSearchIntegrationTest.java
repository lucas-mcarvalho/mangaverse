package com.mangaverse.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.convention.TestBean;

import com.mangaverse.common.ApiException;
import com.mangaverse.content.ExtensionSearchService;
import com.mangaverse.content.SourceHunt;
import com.mangaverse.content.SourceHuntRepository;
import com.mangaverse.content.SourceHuntStatus;
import com.mangaverse.provider.ProviderRegistry;
import com.mangaverse.provider.SourceManagementService;
import com.mangaverse.provider.spi.ContentProvider;
import com.mangaverse.provider.suwayomi.SuwayomiClient;
import com.mangaverse.provider.suwayomi.SuwayomiTestClients;

/** Busca em todas as extensões com o Suwayomi simulado: instala, pesquisa, testa a leitura e sempre desinstala. */
class ExtensionSearchIntegrationTest extends IntegrationTestBase {

    static final FakeSuwayomi SUWAYOMI = new FakeSuwayomi();

    @TestBean(name = "suwayomiClient", methodName = "fakeSuwayomiClient")
    SuwayomiClient suwayomiClient;

    static SuwayomiClient fakeSuwayomiClient() {
        return SuwayomiTestClients.of(SUWAYOMI.http);
    }

    @Autowired ExtensionSearchService search;
    @Autowired SourceHuntRepository hunts;
    @Autowired SourceManagementService management;

    final Map<String, FakeProvider> sourcesById = new ConcurrentHashMap<>();

    @BeforeEach
    void setUp() {
        SUWAYOMI.reset();
        lenient().when(registry.require(anyString())).thenAnswer(inv -> provider(inv.getArgument(0)));
        lenient().when(registry.find(anyString())).thenAnswer(inv -> Optional.ofNullable(lookup(inv.getArgument(0))));
        lenient().when(registry.searchPlan(any())).thenReturn(new ProviderRegistry.SearchPlan(List.of(fake), List.of(), 16));
        fake.searchId = "abc";
        fake.searchTitle = "Solo Leveling";
        fake.chapters.add(FakeProvider.chapter("md1", "1"));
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
        return "mangadex".equals(code) ? fake : sourcesById.get(code);
    }

    private ContentProvider provider(String code) {
        ContentProvider p = lookup(code);
        if (p == null) {
            throw ApiException.notFound("Provedor não encontrado ou desabilitado: " + code);
        }
        return p;
    }

    private FakeProvider extension(String pkg, String name, String sourceId) {
        SUWAYOMI.add(pkg, name, "pt-BR").source(sourceId, name, "pt-BR");
        FakeProvider p = new FakeProvider("suwayomi:" + sourceId);
        sourcesById.put("suwayomi:" + sourceId, p);
        return p;
    }

    private void syncRepository() {
        management.refreshExtensions();
        management.syncSuwayomiSources();
    }

    private SourceHunt awaitFinished() {
        await(() -> hunts.findFirstByContentIdIsNullOrderByCreatedAtDesc().map(h -> !h.getStatus().active()).orElse(false));
        return hunts.findFirstByContentIdIsNullOrderByCreatedAtDesc().orElseThrow();
    }

    private static void await(BooleanSupplier condition) {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("Tempo esgotado esperando a busca");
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
    void findsTheTitleInNotInstalledExtensionsRanksByQualityAndUninstallsEverything() {
        FakeProvider good = extension("eu.kanade.tachiyomi.extension.pt.boa", "Boa", "201");
        good.searchId = "b1";
        good.searchTitle = "Solo Leveling";
        good.chapters.add(FakeProvider.chapter("b-1", "1"));
        good.chapters.add(FakeProvider.chapter("b-2", "2"));
        FakeProvider broken = extension("eu.kanade.tachiyomi.extension.pt.quebrada", "Quebrada", "202");
        broken.searchId = "q1";
        broken.searchTitle = "Solo Leveling";
        broken.chapters.add(FakeProvider.chapter("q-1", "1"));
        broken.chapters.add(FakeProvider.chapter("q-2", "2"));
        broken.failPages = true;
        FakeProvider other = extension("eu.kanade.tachiyomi.extension.pt.outra", "Outra", "203");
        other.searchTitle = "Uma obra totalmente diferente";
        SUWAYOMI.add("eu.kanade.tachiyomi.extension.pt.ja", "Já Instalada", "pt-BR").source("299", "Já Instalada", "pt-BR").installed();
        syncRepository();

        search.start("solo leveling", null);
        SourceHunt done = awaitFinished();

        assertThat(done.getStatus()).isEqualTo(SourceHuntStatus.DONE);
        assertThat(done.getQuery()).isEqualTo("solo leveling");
        assertThat(done.getTempPackages()).isEmpty();
        assertThat(done.getDone()).isEqualTo(done.getTotal());
        // nada fica instalado: o usuário escolhe no ranking
        assertThat(SUWAYOMI.isInstalled("eu.kanade.tachiyomi.extension.pt.boa")).isFalse();
        assertThat(SUWAYOMI.isInstalled("eu.kanade.tachiyomi.extension.pt.quebrada")).isFalse();
        assertThat(SUWAYOMI.isInstalled("eu.kanade.tachiyomi.extension.pt.outra")).isFalse();
        assertThat(SUWAYOMI.isInstalled("eu.kanade.tachiyomi.extension.pt.ja")).isTrue();
        assertThat(SUWAYOMI.actions).noneMatch(a -> a.endsWith(".pt.ja"));
        assertThat(done.getLog()).anyMatch(l -> l.contains("Outra: não tem o título"));

        var results = search.status().results();
        assertThat(results).extracting(ExtensionSearchService.ResultRow::providerCode)
                .containsExactlyInAnyOrder("mangadex", "suwayomi:201", "suwayomi:202");
        var boa = results.stream().filter(r -> r.providerCode().equals("suwayomi:201")).findFirst().orElseThrow();
        assertThat(boa.pkgName()).isEqualTo("eu.kanade.tachiyomi.extension.pt.boa");
        assertThat(boa.extensionName()).isEqualTo("Boa");
        assertThat(boa.exact()).isTrue();
        assertThat(boa.pageTestOk()).isTrue();
        assertThat(boa.chapterCount()).isEqualTo(2);
        assertThat(boa.coverageScore()).isEqualTo(40);
        assertThat(boa.wasInstalled()).isFalse();
        assertThat(boa.installed()).isFalse();
        var md = results.stream().filter(r -> r.providerCode().equals("mangadex")).findFirst().orElseThrow();
        assertThat(md.wasInstalled()).isTrue();
        assertThat(md.installed()).isTrue();
        // a quebrada aparece por último, com o motivo
        var last = results.get(results.size() - 1);
        assertThat(last.providerCode()).isEqualTo("suwayomi:202");
        assertThat(last.pageTestOk()).isFalse();
        assertThat(last.pageTestError()).isEqualTo("Fonte indisponível (simulado)");
        assertThat(last.score()).isLessThanOrEqualTo(20);
        assertThat(results.get(0).score()).isGreaterThan(last.score());
    }

    @Test
    void cancellingUninstallsTheExtensionBeingTested() {
        FakeProvider slow = extension("eu.kanade.tachiyomi.extension.pt.lenta", "Lenta", "204");
        slow.searchGate = new CountDownLatch(1);
        syncRepository();

        search.start("Solo Leveling", null);
        await(() -> slow.searches.get() > 0);
        assertThat(SUWAYOMI.isInstalled("eu.kanade.tachiyomi.extension.pt.lenta")).isTrue();
        search.cancel();
        SourceHunt done = awaitFinished();

        assertThat(done.getStatus()).isEqualTo(SourceHuntStatus.CANCELLED);
        assertThat(SUWAYOMI.isInstalled("eu.kanade.tachiyomi.extension.pt.lenta")).isFalse();
        assertThat(done.getTempPackages()).isEmpty();
    }

    @Test
    void oneSearchAtATimeAndLimitAndAdultFilter() {
        FakeProvider slow = extension("eu.kanade.tachiyomi.extension.pt.a1", "A1", "205");
        slow.searchGate = new CountDownLatch(1);
        extension("eu.kanade.tachiyomi.extension.pt.a2", "A2", "206");
        extension("eu.kanade.tachiyomi.extension.pt.adultabr", "Adulta BR", "207");
        SUWAYOMI.extensions.get("eu.kanade.tachiyomi.extension.pt.adultabr").adult();
        syncRepository();

        var first = search.start("Solo Leveling", 1);
        assertThat(search.start("  solo   LEVELING ", 1).search().id()).isEqualTo(first.search().id());
        assertThatThrownBy(() -> search.start("Outro título", null)).isInstanceOf(ApiException.class)
                .hasMessageContaining("Já há uma busca em andamento");
        assertThatThrownBy(() -> search.start("a", null)).isInstanceOf(ApiException.class);

        slow.searchGate.countDown();
        SourceHunt done = awaitFinished();
        assertThat(done.getStatus()).isEqualTo(SourceHuntStatus.DONE);
        // limite 1: só a primeira extensão na ordem (A1); a adulta nunca
        assertThat(SUWAYOMI.actions).containsExactly(
                "install:eu.kanade.tachiyomi.extension.pt.a1", "uninstall:eu.kanade.tachiyomi.extension.pt.a1");

        // uma nova busca apaga a anterior
        search.start("Outro título", null);
        awaitFinished();
        assertThat(hunts.findAll()).filteredOn(h -> h.getContentId() == null).hasSize(1);
    }
}
