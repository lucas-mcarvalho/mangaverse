package com.mangaverse.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.mangaverse.provider.SourceManagementService.ExtensionView;
import com.mangaverse.provider.spi.ContentType;

class SourceHunterServiceTest {

    static ExtensionView ext(String pkg, String name, String lang, boolean obsolete, boolean adult) {
        return new ExtensionView(pkg, name, lang, "1.4.1", null, false, false, obsolete, null, null, adult);
    }

    static final List<ExtensionView> REPO = List.of(
            ext("eu.kanade.tachiyomi.extension.en.mangaen", "Manga EN", "en", false, false),
            ext("eu.kanade.tachiyomi.extension.all.mangadex", "MangaDex", "all", false, false),
            ext("eu.kanade.tachiyomi.extension.pt.lermanga", "Ler Mangá", "pt-BR", false, false),
            ext("eu.kanade.tachiyomi.extension.pt.antiga", "Antiga", "pt-BR", true, false),
            ext("eu.kanade.tachiyomi.extension.pt.adulto", "Adulto", "pt-BR", false, true),
            ext("eu.kanade.tachiyomi.extension.ja.rawja", "Raw JA", "ja", false, false),
            ext("eu.kanade.tachiyomi.extension.pt.hqnow", "HQ Now!", "pt-BR", false, false));

    static List<String> names(List<ExtensionView> list) {
        return list.stream().map(ExtensionView::name).toList();
    }

    @Test
    void ptBrFirstThenOtherUserLanguagesThenMultilingual() {
        var out = SourceHunterService.candidates(REPO, ContentType.MANGA, List.of("pt-br", "en"), false, 30);
        assertThat(names(out)).containsExactly("Ler Mangá", "Manga EN", "MangaDex");
    }

    @Test
    void skipsObsoleteAndAdultUnlessAdultModeIsOn() {
        assertThat(names(SourceHunterService.candidates(REPO, ContentType.MANGA, List.of("pt-br"), false, 30)))
                .doesNotContain("Antiga", "Adulto");
        assertThat(names(SourceHunterService.candidates(REPO, ContentType.MANGA, List.of("pt-br"), true, 30)))
                .contains("Adulto").doesNotContain("Antiga");
    }

    @Test
    void comicExtensionsOnlyForComicsAndFirst() {
        assertThat(names(SourceHunterService.candidates(REPO, ContentType.MANHWA, List.of("pt-br"), false, 30))).doesNotContain("HQ Now!");
        assertThat(names(SourceHunterService.candidates(REPO, ContentType.COMIC, List.of("pt-br"), false, 30)).get(0)).isEqualTo("HQ Now!");
    }

    @Test
    void respectsTheLimit() {
        assertThat(SourceHunterService.candidates(REPO, ContentType.MANGA, List.of("pt-br", "en"), false, 2)).hasSize(2);
    }

    @Test
    void withoutTypeComicExtensionsAlsoEnter() {
        // busca por nome (sem título da biblioteca): não dá para saber se é HQ ou mangá
        assertThat(names(SourceHunterService.candidates(REPO, null, List.of("pt-br"), false, 30))).contains("HQ Now!");
    }
}
