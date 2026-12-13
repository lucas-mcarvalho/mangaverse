package com.mangaverse.mobile.data

import com.mangaverse.mobile.ext.RepoExtension
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceScoreTest {

    private val now = 1_800_000_000_000L
    private val day = 24L * 60 * 60 * 1000
    private val langs = listOf("pt-br", "en")

    private fun ctx(max: Float?, count: Int, completed: Boolean = false) = SourceScore.Context(max, count, completed, langs, now)

    @Test
    fun completeFreshPtBrFastSourceScoresHundred() {
        val r = SourceScore.score(SourceScore.Measures(120, 120f, now - 2 * day, true, "pt-BR", 800), ctx(120f, 120))
        assertEquals(SourceScore.Result(100, 40, 20, 15, 15, 10), r)
    }

    @Test
    fun failedReadTestCapsTheScore() {
        val r = SourceScore.score(SourceScore.Measures(120, 120f, now - 2 * day, false, "pt-BR", 800), ctx(120f, 120))
        assertEquals(SourceScore.FAILED_READ_CAP, r.total)
        assertEquals(40, r.coverage)
        assertEquals(0, r.pageTest)
    }

    @Test
    fun coverageAndFreshness() {
        assertEquals(20, SourceScore.coverage(SourceScore.Measures(60, 60f, null, true, null, null), ctx(120f, 120)))
        assertEquals(0, SourceScore.coverage(SourceScore.Measures(0, null, null, true, null, null), ctx(120f, 120)))
        assertEquals(10, SourceScore.freshness(SourceScore.Measures(10, 10f, now - 60 * day, true, null, null), ctx(10f, 10)))
        assertEquals(0, SourceScore.freshness(SourceScore.Measures(10, 10f, now - 400 * day, true, null, null), ctx(10f, 10)))
        assertEquals(20, SourceScore.freshness(SourceScore.Measures(10, 10f, now - 400 * day, true, null, null), ctx(10f, 10, completed = true)))
    }

    @Test
    fun languageAndLatency() {
        assertEquals(15, SourceScore.language("pt-BR", langs))
        assertEquals(8, SourceScore.language("en", langs))
        assertEquals(0, SourceScore.language("es", langs))
        assertEquals(10, SourceScore.latency(1200))
        assertEquals(0, SourceScore.latency(null))
    }

    @Test
    fun sameWorkIgnoresAccentsCaseAndPunctuation() {
        assertEquals(SourceScore.normalizeTitle("Ataque dos Titãs!"), SourceScore.normalizeTitle("ataque dos titas"))
        assertEquals("kaguya sama", SourceScore.normalizeTitle("The Kaguya-sama"))
        assertFalse(SourceScore.normalizeTitle("Solo Leveling") == SourceScore.normalizeTitle("Solo Leveling: Ragnarok"))
    }

    private fun ext(pkg: String, name: String, lang: String, nsfw: Boolean = false) =
        RepoExtension(name, pkg, "https://x/$pkg.apk", null, 1, "1.4.1", nsfw, lang, emptyList(), null, strictNsfw = nsfw)

    @Test
    fun candidatesFollowLanguageOrderAndSkipAdultAndInstalled() {
        val repo = listOf(
            ext("eu.kanade.tachiyomi.extension.en.a", "A EN", "en"),
            ext("eu.kanade.tachiyomi.extension.all.mangadex", "MangaDex", "all"),
            ext("eu.kanade.tachiyomi.extension.pt.b", "B BR", "pt-BR"),
            ext("eu.kanade.tachiyomi.extension.pt.ja", "Instalada", "pt-BR"),
            ext("eu.kanade.tachiyomi.extension.pt.adulta", "Adulta", "pt-BR", nsfw = true),
            ext("eu.kanade.tachiyomi.extension.ja.raw", "Raw", "ja"),
        )
        val out = SourceHunter.candidates(repo, setOf("eu.kanade.tachiyomi.extension.pt.ja"), langs, adultMode = false, limit = 30)
        assertEquals(listOf("B BR", "A EN", "MangaDex"), out.map { it.name })
        val adult = SourceHunter.candidates(repo, emptySet(), langs, adultMode = true, limit = 30)
        assertTrue(adult.any { it.name == "Adulta" })
        assertEquals(2, SourceHunter.candidates(repo, emptySet(), langs, adultMode = false, limit = 2).size)
    }

    @Test
    fun recognizesImagesByTypeOrBytes() {
        assertTrue(SourceHunter.isImage(ByteArray(10), "image/webp"))
        assertFalse(SourceHunter.isImage("<html>Just a moment</html>".toByteArray(), "text/html"))
        val jpeg = ByteArray(20).also { it[0] = 0xFF.toByte(); it[1] = 0xD8.toByte() }
        assertTrue(SourceHunter.isImage(jpeg, null))
        assertFalse(SourceHunter.isImage(ByteArray(10), "image/svg+xml"))
    }

    @Test
    fun similarityMatchesTheServer() {
        assertEquals(1.0, SourceScore.similarity("solo leveling", "Solo Leveling!"), 1e-9)
        assertEquals(0.9, SourceScore.similarity("Solo Leveling", "Solo Leveling: Ragnarok"), 1e-9)
        assertTrue(SourceScore.similarity("Leveling Solo", "Solo Leveling") >= SourceHunter.MIN_MATCH)
        assertTrue(SourceScore.similarity("Solo Leveling", "Outra obra") < SourceHunter.MIN_MATCH)
    }

    private fun found(id: Long, chapters: Int, last: Float, ok: Boolean, match: Double = 1.0) = SourceHunter.Found(
        sourceId = id, sourceName = "S$id", lang = "pt-BR", pkg = "p$id", extensionName = "E$id",
        manga = eu.kanade.tachiyomi.source.model.SManga.create().also { it.url = "/$id"; it.title = "T" }, match = match,
        chapterCount = chapters, lastChapter = last, lastUpdate = now - day, pageTestOk = ok, pageTestError = null,
        latencyMs = 800, wasInstalled = false,
    )

    @Test
    fun searchResultsRankWorkingSourcesFirstThenByScore() {
        val ranked = SourceHunter.rank(listOf(found(1, 50, 50f, true), found(2, 100, 100f, false), found(3, 100, 100f, true)), langs, now)
        assertEquals(listOf(3L, 1L, 2L), ranked.map { it.sourceId })
        assertEquals(40, ranked[0].score.coverage)
        assertTrue(ranked[2].score.total <= SourceScore.FAILED_READ_CAP)
        // um título só parecido com muito mais capítulos não derruba a cobertura dos de nome igual
        val withSimilar = SourceHunter.rank(listOf(found(1, 50, 50f, true), found(9, 500, 500f, true, match = 0.8)), langs, now)
        assertEquals(40, withSimilar.first { it.sourceId == 1L }.score.coverage)
    }
}
