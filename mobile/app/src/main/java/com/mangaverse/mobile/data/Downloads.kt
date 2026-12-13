package com.mangaverse.mobile.data

import android.content.Context
import android.util.Log
import com.mangaverse.mobile.ext.ExtensionManager
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.buffer
import okio.sink
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

data class DownloadTask(
    val chapterId: Long, val mangaId: Long, val sourceId: Long, val mangaTitle: String, val chapterName: String, val chapter: Chapter,
    val state: State = State.QUEUED, val done: Int = 0, val total: Int = 0, val error: String? = null,
) {
    enum class State { QUEUED, RUNNING, ERROR }
}

/**
 * Baixa capítulos para o aparelho (pasta privada do app), um de cada vez, para leitura offline.
 * Arquivos: `downloads/<título>/<capítulo>/001.jpg …` e um `.done` quando o capítulo terminou.
 */
class DownloadManager(context: Context, private val ext: ExtensionManager, private val scope: CoroutineScope) {

    private val root = File(context.getExternalFilesDir(null) ?: context.filesDir, "downloads").apply { mkdirs() }

    private val _queue = MutableStateFlow<List<DownloadTask>>(emptyList())
    val queue: StateFlow<List<DownloadTask>> = _queue

    private val _downloaded = MutableStateFlow<Set<Long>>(emptySet())
    /** Ids dos capítulos baixados por completo. */
    val downloaded: StateFlow<Set<Long>> = _downloaded

    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var current: Job? = null

    init {
        scope.launch(Dispatchers.IO) {
            _downloaded.value = root.listFiles().orEmpty().flatMap { m -> m.listFiles().orEmpty().toList() }
                .filter { File(it, DONE).exists() }.mapNotNull { it.name.toLongOrNull() }.toSet()
        }
        scope.launch { worker() }
    }

    private fun dir(mangaId: Long, chapterId: Long) = File(root, "$mangaId/$chapterId")

    /** Páginas baixadas do capítulo, em ordem, ou `null` se não estiver baixado. */
    fun pages(mangaId: Long, chapterId: Long): List<File>? {
        val d = dir(mangaId, chapterId)
        if (!File(d, DONE).exists()) return null
        return d.listFiles { f -> f.isFile && !f.name.startsWith(".") && !f.name.endsWith(".tmp") }.orEmpty().sortedBy { it.name }
    }

    fun enqueue(manga: Manga, chapters: List<Chapter>) {
        val have = _downloaded.value
        _queue.update { q ->
            val queued = q.map { it.chapterId }.toSet()
            q + chapters.filter { it.id !in have && it.id !in queued }
                .map { DownloadTask(it.id, manga.id, manga.source, manga.title, it.name, it) }
        }
        wake.trySend(Unit)
    }

    fun cancel(chapterId: Long) {
        val task = _queue.value.firstOrNull { it.chapterId == chapterId } ?: return
        _queue.update { q -> q.filter { it.chapterId != chapterId } }
        if (task.state == DownloadTask.State.RUNNING) current?.cancel()
        scope.launch(Dispatchers.IO) { dir(task.mangaId, chapterId).deleteRecursively() }
    }

    fun cancelAll() {
        _queue.value = emptyList()
        current?.cancel()
    }

    fun retry(chapterId: Long) {
        _queue.update { q -> q.map { if (it.chapterId == chapterId) it.copy(state = DownloadTask.State.QUEUED, error = null) else it } }
        wake.trySend(Unit)
    }

    fun delete(mangaId: Long, chapterIds: Collection<Long>) {
        scope.launch(Dispatchers.IO) {
            chapterIds.forEach { dir(mangaId, it).deleteRecursively() }
            _downloaded.update { it - chapterIds.toSet() }
        }
    }

    private suspend fun worker() {
        while (scope.isActive) {
            val next = _queue.value.firstOrNull { it.state == DownloadTask.State.QUEUED }
            if (next == null) {
                wake.receive()
                continue
            }
            val job = scope.launch(Dispatchers.IO) { download(next) }
            current = job
            job.join()
            current = null
        }
    }

    private fun set(id: Long, f: (DownloadTask) -> DownloadTask) = _queue.update { q -> q.map { if (it.chapterId == id) f(it) else it } }

    private suspend fun download(task: DownloadTask) {
        set(task.chapterId) { it.copy(state = DownloadTask.State.RUNNING, error = null) }
        try {
            val source = ext.source(task.sourceId) as? HttpSource ?: error("Extensão da fonte não instalada")
            val pages = source.getPageList(task.chapter.toSChapter())
            if (pages.isEmpty()) error("O capítulo não tem páginas")
            val d = dir(task.mangaId, task.chapterId).apply { mkdirs() }
            set(task.chapterId) { it.copy(total = pages.size) }
            pages.forEachIndexed { i, page ->
                val name = "%03d".format(i + 1)
                if (d.listFiles { f -> f.name.startsWith("$name.") && !f.name.endsWith(".tmp") }.orEmpty().isEmpty()) {
                    downloadPage(source, page, d, name)
                }
                set(task.chapterId) { it.copy(done = i + 1) }
            }
            File(d, DONE).createNewFile()
            _downloaded.update { it + task.chapterId }
            _queue.update { q -> q.filter { it.chapterId != task.chapterId } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w("Downloads", "Falha em ${task.mangaTitle} / ${task.chapterName}", e)
            set(task.chapterId) { it.copy(state = DownloadTask.State.ERROR, error = e.message ?: e.javaClass.simpleName) }
        }
    }

    private suspend fun downloadPage(source: HttpSource, page: eu.kanade.tachiyomi.source.model.Page, dir: File, name: String) {
        var last: Exception? = null
        repeat(3) { attempt ->
            try {
                resolvePage(source, page)
                source.getImage(page).use { res ->
                    val type = res.body.contentType()?.subtype?.lowercase()
                    val ext = when {
                        type == null -> "jpg"
                        type.contains("png") -> "png"
                        type.contains("webp") -> "webp"
                        type.contains("gif") -> "gif"
                        type.contains("avif") -> "avif"
                        else -> "jpg"
                    }
                    val tmp = File(dir, "$name.$ext.tmp")
                    withContext(Dispatchers.IO) { tmp.sink().buffer().use { it.writeAll(res.body.source()) } }
                    tmp.renameTo(File(dir, "$name.$ext"))
                }
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
                if (attempt == 1) page.imageUrl = null // a url pode ter expirado
            }
        }
        throw last ?: IllegalStateException("falha ao baixar a página")
    }

    companion object {
        private const val DONE = ".done"
    }
}
