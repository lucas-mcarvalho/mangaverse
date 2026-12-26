package com.mangaverse.mobile.data

import com.mangaverse.mobile.App
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val TITLE_TIMEOUT_MS = 90_000L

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

data class LibraryUpdateResult(val newChapters: Int, val updated: Int, val failures: List<String>, val checked: Int)

/** Uma varredura da biblioteca por vez (a da tela e a de segundo plano podem coincidir). */
private val libraryLock = Mutex()

/**
 * Atualiza a lista de capítulos de todos os títulos da biblioteca (4 por vez). Os capítulos novos ficam marcados no
 * banco até serem avisados: quem chama deve chamar também `Notifications.notifyPending`.
 */
suspend fun updateLibrary(app: App, onProgress: (Int, Int) -> Unit = { _, _ -> }): LibraryUpdateResult = libraryLock.withLock { scanLibrary(app, onProgress) }

private suspend fun scanLibrary(app: App, onProgress: (Int, Int) -> Unit): LibraryUpdateResult = coroutineScope {
    // fontes +18 escondidas (modo +18 desligado) ficam de fora
    val hidden = app.extensions.hiddenSourceIds()
    // os conferidos há mais tempo primeiro: se o Android interromper no meio, a próxima vez continua pelos que faltaram
    val items = app.db.library().map { it.manga }.filter { it.source !in hidden }.sortedBy { it.lastUpdate }
    val gate = Semaphore(4)
    var done = 0
    val results = items.map { m ->
        async {
            gate.withPermit {
                // uma fonte travada não segura as outras (nem gasta o tempo que o Android dá ao trabalho em segundo plano)
                val r = runCatching {
                    withTimeoutOrNull(TITLE_TIMEOUT_MS) { refreshManga(app, m, fetchDetails = false) } ?: error("a fonte demorou demais para responder")
                }
                synchronized(this@coroutineScope) { done++ }
                onProgress(done, items.size)
                m to r
            }
        }
    }.awaitAll()
    val result = LibraryUpdateResult(
        newChapters = results.sumOf { it.second.getOrNull() ?: 0 },
        updated = results.count { (it.second.getOrNull() ?: 0) > 0 },
        failures = results.filter { it.second.isFailure }.map { "${it.first.title}: ${it.second.exceptionOrNull()?.message ?: "erro"}" },
        checked = items.size,
    )
    app.notifications.recordCheck(result)
    result
}

/** Ordem de leitura: do primeiro ao último capítulo (as fontes listam do mais novo para o mais antigo). */
fun readingOrder(chapters: List<Chapter>): List<Chapter> = chapters.sortedByDescending { it.sourceOrder }
