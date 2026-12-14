package com.mangaverse.mobile.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdultRulesTest {

    @Test
    fun adultGenresAreRecognizedIgnoringCaseAndAccents() {
        assertTrue(AdultRules.adultGenres("Ação, Hentai"))
        assertTrue(AdultRules.adultGenres("Romance, ADULTO"))
        assertTrue(AdultRules.adultGenres("Erótico"))
        assertTrue(AdultRules.adultGenres("Smut, Drama"))
        assertTrue(AdultRules.adultGenres("Yaoi (+18)"))
        assertTrue(AdultRules.adultGenres("Conteúdo Adulto"))
        assertTrue(AdultRules.adultGenres("Pornográfico"))
    }

    @Test
    fun commonGenresAreNotAdult() {
        assertFalse(AdultRules.adultGenres("Ação, Aventura, Fantasia"))
        assertFalse(AdultRules.adultGenres("Ecchi, Comédia")) // ecchi não é hentai
        assertFalse(AdultRules.adultGenres("Mature, Seinen"))
        assertFalse(AdultRules.adultGenres("Young Adult, Drama"))
        assertFalse(AdultRules.adultGenres("Herói, Isekai"))
        assertFalse(AdultRules.adultGenres(null))
        assertFalse(AdultRules.adultGenres("Mangá"))
    }

    @Test
    fun adultTitles() {
        assertTrue(AdultRules.adultTitle("Minha vizinha [Hentai]"))
        assertTrue(AdultRules.adultTitle("Noites quentes +18"))
        assertFalse(AdultRules.adultTitle("Solo Leveling"))
        assertFalse(AdultRules.adultTitle("Ataque dos Titãs"))
    }
}
