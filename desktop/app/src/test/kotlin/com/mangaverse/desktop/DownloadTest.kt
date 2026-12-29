package com.mangaverse.desktop

import com.mangaverse.mobile.data.readingOrder
import com.mangaverse.mobile.data.refreshManga
import com.mangaverse.mobile.ui.CatalogCache
import com.mangaverse.mobile.ui.Listing
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Baixa um capítulo de verdade e carrega as fileiras do Início. Só com `-Ponline=true`. */
class DownloadTest {
    private inline fun <T> timed(what: String, f: () -> T): T {
        val t = System.currentTimeMillis()
        return runCatching(f).also { println("$what: ${System.currentTimeMillis() - t} ms ${it.exceptionOrNull() ?: "ok"}") }.getOrThrow()
    }

    @Test fun `inicio e download`() = runBlocking {
        assumeTrue(System.getProperty("online") == "true")
        val app = TestApp.app
        app.extensions.refreshRepo()
        if (app.extensions.installed.value.none { it.name == "AcervoEremita" }) app.extensions.install(app.extensions.available.value.first { it.name == "AcervoEremita" })
        val source = app.extensions.installed.value.first { it.name == "AcervoEremita" }.sources.first() as HttpSource
        val list = timed("populares da fonte") { source.getPopularManga(1).mangas }
        val shown = timed("populares no Início") { CatalogCache.listing(app, source as CatalogueSource, Listing.POPULAR) }
        println("${list.size} títulos, ${shown.size} no Início")
        assertTrue(shown.isNotEmpty())

        val m = app.db.networkToLocal(source.id, list.first())
        timed("detalhes") { refreshManga(app, m, true) }
        val chapter = readingOrder(app.db.chapters(m.id))[1]
        app.downloads.enqueue(app.db.getManga(m.id)!!, listOf(chapter))
        val start = System.currentTimeMillis()
        var moved = start // a fonte pode ser lenta: só é erro se ficar parado
        var last = ""
        while (app.downloads.pages(m.id, chapter.id) == null) {
            val t = app.downloads.queue.value.firstOrNull()
            val now = "${t?.state} ${t?.done}/${t?.total} ${t?.error.orEmpty()}"
            if (now != last) { moved = System.currentTimeMillis(); println("${(moved - start) / 1000}s $now"); last = now }
            check(t?.error == null && System.currentTimeMillis() - moved < 45_000) { "download parou: $now" }
            delay(100)
        }
        val files = app.downloads.pages(m.id, chapter.id)!!
        println("baixado: ${files.size} páginas, ${files.sumOf { it.length() } / 1024} KB")
        assertTrue(files.all { it.length() > 0 })
        assertEquals(emptyList<Any>(), app.downloads.queue.value)
    }
}
