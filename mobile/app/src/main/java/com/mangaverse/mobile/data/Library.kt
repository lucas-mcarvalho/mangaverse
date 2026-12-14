package com.mangaverse.mobile.data

import com.mangaverse.mobile.App
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

class SourceMissingException(name: String) : Exception("A extensão de \"$name\" não está instalada. Instale-a na aba Extensões.")

/** Busca na fonte os detalhes (opcional) e a lista de capítulos e grava no banco. Devolve quantos capítulos são novos. */
suspend fun refreshManga(app: App, manga: Manga, fetchDetails: Boolean): Int {
    val source = app.extensions.source(manga.source) ?: throw SourceMissingException(app.extensions.sourceName(manga.source))
    val current = app.db.chapters(manga.id).map { it.toSChapter() }
    val update = withContext(Dispatchers.IO) { source.getMangaUpdate(manga.toSManga(), current, fetchDetails, true) }
    if (fetchDetails) {
        // algumas fontes devolvem um SManga novo sem a url
        if (update.manga.url.isBlank()) update.manga.url = manga.url
        app.db.updateDetails(manga.id, update.manga)
        app.adultFilter.record(manga.source, manga.url, runCatching { update.manga.title }.getOrNull()?.ifBlank { null } ?: manga.title, update.manga.genre)
    }
    return app.db.syncChapters(manga.id, update.chapters)
}

/** Capítulos que apareceram num título da biblioteca, do mais novo para o mais antigo. */
data class NewChapters(val manga: Manga, val chapters: List<Chapter>)

data class LibraryUpdateResult(val newChapters: Int, val updated: Int, val failures: List<String>, val news: List<NewChapters> = emptyList())

/** Atualiza a lista de capítulos de todos os títulos da biblioteca (4 por vez). */
suspend fun updateLibrary(app: App, onProgress: (Int, Int) -> Unit = { _, _ -> }): LibraryUpdateResult = coroutineScope {
    // fontes +18 escondidas (modo +18 desligado) ficam de fora
    val hidden = app.extensions.hiddenSourceIds()
    val items = app.db.library().map { it.manga }.filter { it.source !in hidden }
    val gate = Semaphore(4)
    var done = 0
    val results = items.map { m ->
        async {
            gate.withPermit {
                val before = app.db.chapters(m.id).mapTo(HashSet()) { it.url }
                val r = runCatching { refreshManga(app, m, fetchDetails = false) }
                // na primeira vez (título ainda sem capítulos no banco) tudo seria "novo": não conta como novidade
                val news = if ((r.getOrNull() ?: 0) > 0 && before.isNotEmpty()) app.db.chapters(m.id).filter { it.url !in before } else emptyList()
                synchronized(this@coroutineScope) { done++ }
                onProgress(done, items.size)
                Triple(m, r, news)
            }
        }
    }.awaitAll()
    LibraryUpdateResult(
        newChapters = results.sumOf { it.second.getOrNull() ?: 0 },
        updated = results.count { (it.second.getOrNull() ?: 0) > 0 },
        failures = results.filter { it.second.isFailure }.map { "${it.first.title}: ${it.second.exceptionOrNull()?.message ?: "erro"}" },
        news = results.filter { it.third.isNotEmpty() }.map { NewChapters(it.first, it.third) },
    )
}

/** Ordem de leitura: do primeiro ao último capítulo (as fontes listam do mais novo para o mais antigo). */
fun readingOrder(chapters: List<Chapter>): List<Chapter> = chapters.sortedByDescending { it.sourceOrder }
