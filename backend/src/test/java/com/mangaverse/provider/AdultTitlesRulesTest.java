package com.mangaverse.provider;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class AdultTitlesRulesTest {

    @Test
    void adultGenresIgnoringCaseAndAccents() {
        assertThat(AdultTitles.adultGenres(List.of("Ação", "Hentai"))).isTrue();
        assertThat(AdultTitles.adultGenres(List.of("ADULTO"))).isTrue();
        assertThat(AdultTitles.adultGenres(List.of("Erótico"))).isTrue();
        assertThat(AdultTitles.adultGenres(List.of("Smut, Drama"))).isTrue(); // lista numa string só
        assertThat(AdultTitles.adultGenres(List.of("Yaoi (+18)"))).isTrue();
        assertThat(AdultTitles.adultGenres(List.of("Conteúdo Adulto"))).isTrue();
        assertThat(AdultTitles.adultGenres(List.of("Pornográfico"))).isTrue();
    }

    @Test
    void commonGenresAreNotAdult() {
        assertThat(AdultTitles.adultGenres(List.of("Ação", "Aventura", "Fantasia"))).isFalse();
        assertThat(AdultTitles.adultGenres(List.of("Ecchi", "Comédia"))).isFalse();
        assertThat(AdultTitles.adultGenres(List.of("Mature", "Seinen"))).isFalse();
        assertThat(AdultTitles.adultGenres(List.of("Young Adult"))).isFalse();
        assertThat(AdultTitles.adultGenres(List.of("Herói", "Isekai"))).isFalse();
        assertThat(AdultTitles.adultGenres(null)).isFalse();
    }

    @Test
    void adultTitles() {
        assertThat(AdultTitles.adultTitle("Minha vizinha [Hentai]")).isTrue();
        assertThat(AdultTitles.adultTitle("Noites quentes +18")).isTrue();
        assertThat(AdultTitles.adultTitle("Solo Leveling")).isFalse();
        assertThat(AdultTitles.adultTitle("Ataque dos Titãs")).isFalse();
    }

    @Test
    void mixedContentWarning() {
        assertThat(AdultContent.isMixed("MIXED")).isTrue();
        assertThat(AdultContent.isMixed("CONTENT_WARNING_MIXED")).isTrue();
        assertThat(AdultContent.isMixed("NSFW")).isFalse();
        assertThat(AdultContent.isMixed(null)).isFalse();
    }
}
