package com.mangaverse.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.mangaverse.provider.AdultTitles;
import com.mangaverse.provider.Provider;
import com.mangaverse.provider.ProviderType;
import com.mangaverse.provider.spi.ContentType;
import com.mangaverse.provider.spi.RemoteTitle;
import com.mangaverse.provider.spi.RemoteTitleDetails;
import com.mangaverse.settings.SettingsService;

/** Filtro +18 por título numa fonte "MIXED" (comum com alguns títulos adultos, ex.: Nexus Mangás). */
class AdultTitlesIntegrationTest extends IntegrationTestBase {

    @Autowired AdultTitles adultTitles;
    @Autowired SettingsService settings;

    static final Map<String, List<String>> GENRES = Map.of(
            "safe", List.of("Ação", "Aventura"),
            "h1", List.of("Romance", "Hentai"),
            "h2", List.of("Adulto"),
            "ecchi", List.of("Ecchi", "Comédia"));

    final AtomicInteger detailsCalls = new AtomicInteger();
    FakeProvider mixed;

    @BeforeEach
    void mixedSource() {
        mixedProvider("suwayomi:77", true);
        mixedProvider("suwayomi:78", false);
        mixed = new FakeProvider("suwayomi:77") {
            @Override
            public RemoteTitleDetails getDetails(String externalId) {
                detailsCalls.incrementAndGet();
                if ("quebrado".equals(externalId)) {
                    throw new IllegalStateException("Fonte fora do ar");
                }
                return new RemoteTitleDetails(code(), externalId, "Título " + externalId, List.of(), null, null, ContentType.MANGA,
                        List.of(), List.of(), null, GENRES.getOrDefault(externalId, List.of()), List.of(), Set.of("pt-br"), null, null, null, null);
            }
        };
        when(registry.require("suwayomi:77")).thenReturn(mixed);
        when(registry.find("suwayomi:77")).thenReturn(Optional.of(mixed));
    }

    private void mixedProvider(String code, boolean mixedContent) {
        Provider p = providers.findByCode(code).orElseGet(() -> new Provider(code, "Fonte " + code, ProviderType.SUWAYOMI_SOURCE));
        p.setMixedContent(mixedContent);
        providers.save(p);
    }

    private static RemoteTitle title(String code, String id, String name) {
        return new RemoteTitle(code, "Fonte", id, name, List.of(), null, null, ContentType.MANGA, Set.of("pt-br"), null, null, null, null);
    }

    private List<RemoteTitle> listing(String code) {
        return List.of(title(code, "safe", "Aventura"), title(code, "h1", "Noites"), title(code, "h2", "Vizinha"),
                title(code, "ecchi", "Comédia romântica"), title(code, "nome", "Coisa [Hentai]"), title(code, "quebrado", "Quebrado"));
    }

    private static List<String> ids(List<RemoteTitle> list) {
        return list.stream().map(RemoteTitle::externalId).toList();
    }

    private void clearCaches() {
        cacheManager.getCacheNames().forEach(n -> cacheManager.getCache(n).clear());
    }

    @Test
    void mixedSourceHidesAdultTitlesAndRemembersTheVerdict() {
        assertThat(settings.adultMode()).isFalse();

        var first = adultTitles.filter("suwayomi:77", listing("suwayomi:77"), true);
        // o nome já denuncia "Coisa [Hentai]" (sem abrir detalhes); erro da fonte: aparece, sem veredito
        assertThat(ids(first)).containsExactly("safe", "ecchi", "quebrado");
        assertThat(detailsCalls.get()).isEqualTo(5);

        clearCaches();
        var second = adultTitles.filter("suwayomi:77", listing("suwayomi:77"), true);
        assertThat(ids(second)).containsExactly("safe", "ecchi", "quebrado");
        assertThat(detailsCalls.get()).isEqualTo(6); // só o que deu erro é conferido de novo

        // na pesquisa (sem conferir): vale o que já se sabe
        var search = adultTitles.filter("suwayomi:77", List.of(title("suwayomi:77", "h1", "Noites"), title("suwayomi:77", "novo", "Novo")), false);
        assertThat(ids(search)).containsExactly("novo");
        assertThat(detailsCalls.get()).isEqualTo(6);
    }

    @Test
    void commonSourcesOnlyUseTheNameAndAdultModeShowsEverything() {
        assertThat(ids(adultTitles.filter("suwayomi:78", listing("suwayomi:78"), true)))
                .containsExactly("safe", "h1", "h2", "ecchi", "quebrado");
        assertThat(detailsCalls.get()).isZero();

        settings.update(new SettingsService.SettingsUpdate(null, null, null, null, null, null, null, null, null, true));
        assertThat(adultTitles.filter("suwayomi:77", listing("suwayomi:77"), true)).hasSize(6);
        assertThat(detailsCalls.get()).isZero();
    }

    @Test
    void openingATitleRecordsTheVerdict() {
        adultTitles.record("suwayomi:77", "h1", "Noites", List.of("Hentai"));
        assertThat(adultTitles.filter("suwayomi:77", List.of(title("suwayomi:77", "h1", "Noites")), false)).isEmpty();
    }
}
