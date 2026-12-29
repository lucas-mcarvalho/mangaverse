package com.mangaverse.desktop

import com.mangaverse.mobile.ext.adult
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Com internet: `gradlew :app:test -Ponline=true`. Instala extensões de verdade e vai até baixar uma página de capítulo. */
class OnlineTest {
    @Test fun `extensoes reais funcionam sem Android`() = runBlocking {
        assumeTrue(System.getProperty("online") == "true")
        val ext = TestApp.extensions
        ext.refreshRepo()
        val all = ext.available.value.filter { !it.adult && !it.nsfw }
        println("repositório: ${ext.available.value.size} extensões; erro: ${ext.repoError.value}")
        val pick = all.filter { it.lang == "pt-BR" }.take(28) + all.filter { it.name.contains("MangaDex") || it.pkg.endsWith(".mangafire") || it.pkg.endsWith(".weebcentral") }
        val gate = Semaphore(6)
        val rows = pick.map { e ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    var step = "instalar"
                    val r = runCatching {
                        withTimeout(60_000) {
                            ext.install(e)
                            val got = ext.installed.value.first { it.pkg == e.pkg }
                            check(got.error == null) { "NÃO CARREGA: ${got.error}" }
                            val s = got.sources.filterIsInstance<CatalogueSource>().let { l -> l.firstOrNull { it.lang == "pt-BR" } ?: l.first() } as HttpSource
                            step = "populares"
                            val list = s.getPopularManga(1).mangas
                            check(list.isNotEmpty()) { "lista vazia" }
                            step = "busca"
                            val found = s.getSearchManga(1, list.first().title.take(12), FilterList()).mangas.size
                            step = "capítulos"
                            val (m, chapters) = list.take(4).firstNotNullOfOrNull { m ->
                                val u = s.getMangaUpdate(m, emptyList(), true, true)
                                u.chapters.takeIf { it.isNotEmpty() }?.let { m to it }
                            } ?: error("sem capítulos")
                            step = "páginas"
                            val pages = s.getPageList(chapters.last())
                            check(pages.isNotEmpty()) { "sem páginas" }
                            step = "imagem"
                            val p = pages.first()
                            if (p.imageUrl == null) p.imageUrl = s.getImageUrl(p)
                            val bytes = s.getImage(p).use { it.body.bytes() }
                            "OK  busca=$found capítulos=${chapters.size} páginas=${pages.size} imagem=${bytes.size / 1024}KB"
                        }
                    }
                    e.name to (r.getOrNull() ?: "falhou em $step: ${r.exceptionOrNull()?.let { "${it.javaClass.simpleName}: ${it.message}" }?.take(150)}")
                }
            }
        }.awaitAll()
        rows.sortedBy { it.second }.forEach { println("${it.first.padEnd(26)} ${it.second}") }
        assertTrue("extensões que não carregam", rows.none { "NÃO CARREGA" in it.second })
        assertTrue("nenhuma fonte chegou até a imagem", rows.count { it.second.startsWith("OK") } >= 3)
    }
}
