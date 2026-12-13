package com.mangaverse.mobile.data

import android.content.Context
import com.mangaverse.mobile.App
import com.mangaverse.mobile.ext.RepoExtension
import com.mangaverse.mobile.ext.adult
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Caçador de fontes: avalia as fontes instaladas que têm o título e testa extensões ainda não instaladas do repositório
 * (instala, pesquisa, confere se é a mesma obra e faz um teste real de leitura). As boas ficam instaladas para o usuário
 * escolher no ranking; as outras são removidas. Extensões que já estavam instaladas nunca são removidas por ela.
 *
 * Uma caçada por vez, 2 fontes ao mesmo tempo e no máximo [SOURCE_TIMEOUT_MS] por fonte. As extensões instaladas
 * temporariamente ficam anotadas: se o app for fechado no meio, são removidas na próxima abertura.
 */
class SourceHunter(private val app: App) {

    data class State(
        val mangaId: Long, val running: Boolean, val total: Int = 0, val done: Int = 0, val current: String? = null,
        val log: List<String> = emptyList(), val cancelled: Boolean = false, val error: String? = null,
    )

    private val prefs = app.getSharedPreferences("source_hunt", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state
    private var job: Job? = null
    /** Instalar/remover extensões: uma de cada vez. */
    private val extLock = Mutex()

    val running: Boolean get() = job?.isActive == true

    fun start(manga: Manga) {
        if (running) return
        _state.value = State(manga.id, running = true, log = listOf("Caçada iniciada para \"${manga.title}\"."))
        job = app.scope.launch(Dispatchers.IO) {
            try {
                hunt(manga)
                rescore(manga)
                val evals = app.db.evaluations(manga.id)
                log("Concluída: ${evals.count { it.pageTestOk && it.score >= MIN_SCORE }} fonte(s) aprovada(s) de ${evals.size} avaliada(s).")
                _state.update { it?.copy(running = false, current = null) }
            } catch (e: CancellationException) {
                withContext(NonCancellable) {
                    cleanupLeftovers()
                    rescore(manga)
                    log("Caçada cancelada.")
                    _state.update { it?.copy(running = false, cancelled = true, current = null) }
                }
                throw e
            } catch (e: Throwable) {
                withContext(NonCancellable) { cleanupLeftovers() }
                _state.update { it?.copy(running = false, current = null, error = SourceScore.reason(e)) }
            }
        }
    }

    /** Cancela a caçada; as extensões temporárias são desinstaladas. */
    fun cancel() {
        job?.cancel()
    }

    /** Remove extensões instaladas por uma caçada que não terminou (ex.: o app foi fechado no meio). */
    suspend fun cleanupLeftovers() {
        val temp = prefs.getStringSet(TEMP, emptySet()).orEmpty()
        if (temp.isEmpty()) return
        app.extensions.ready.first { it }
        extLock.withLock { temp.forEach { app.extensions.uninstall(it) } }
        prefs.edit().remove(TEMP).apply()
    }

    // ---------------------------------------------------------------- execução

    private suspend fun hunt(manga: Manga) = coroutineScope {
        val langs = userLanguages()
        val installedPkgs = app.extensions.installed.value.map { it.pkg }.toSet()
        val installedSources = app.extensions.visibleSources()
        val candidates = candidates(app.extensions.available.value, installedPkgs, langs, app.extensions.adultMode, MAX_CANDIDATES)
        _state.update { it?.copy(total = installedSources.size + candidates.size) }
        log("${installedSources.size} fonte(s) instalada(s) para pesquisar; ${candidates.size} extensão(ões) para testar.")

        val gate = Semaphore(CONCURRENCY)
        val tasks = installedSources.map { src ->
            async { gate.withPermit { step(src.name) { evaluateInstalled(manga, src, langs) } } }
        } + candidates.map { ext ->
            async { gate.withPermit { step(ext.name) { probe(manga, ext, installedPkgs, langs) } } }
        }
        tasks.awaitAll()
    }

    /** Uma fonte: com tempo limite e contando o progresso. Falhas viram linha no registro, sem parar a caçada. */
    private suspend fun step(name: String, block: suspend () -> Unit) {
        _state.update { it?.copy(current = name) }
        try {
            if (withTimeoutOrNull(SOURCE_TIMEOUT_MS) { block() } == null) log("✗ $name: tempo esgotado (${SOURCE_TIMEOUT_MS / 1000} s).")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log("✗ $name: ${SourceScore.reason(e)}")
        } finally {
            _state.update { s -> s?.let { it.copy(done = it.done + 1) } }
        }
    }

    private suspend fun evaluateInstalled(manga: Manga, src: CatalogueSource, langs: List<String>) {
        val recent = app.db.evaluations(manga.id).firstOrNull { it.sourceId == src.id && System.currentTimeMillis() - it.evaluatedAt < REUSE_MS }
        if (recent != null) return // avaliada há menos de 24 h
        val pkg = app.extensions.installed.value.firstOrNull { e -> e.sources.any { it.id == src.id } }?.pkg
        val e = evaluateSource(manga, src, pkg, byHunt = false, langs) ?: return
        log((if (e.pageTestOk) "✓ " else "✗ ") + "${src.name}: nota ${e.score}" + (if (e.pageTestOk) "" else " (leitura falhou: ${e.pageTestError})"))
    }

    /** Instala a extensão, procura a obra, avalia e decide se ela fica. Em qualquer outra saída, desinstala. */
    private suspend fun probe(manga: Manga, ext: RepoExtension, preinstalled: Set<String>, langs: List<String>) {
        if (ext.pkg in preinstalled) return
        addTemp(ext.pkg) // anotada antes de instalar: se o app fechar no meio, é removida na próxima abertura
        var keep = false
        try {
            log("Instalando ${ext.name}…")
            extLock.withLock { app.extensions.install(ext) }
            val loaded = app.extensions.installed.value.firstOrNull { it.pkg == ext.pkg } ?: error("a extensão não carregou")
            val multi = SourceScore.normalizeLang(ext.lang) == "all"
            val sources = loaded.sources.filterIsInstance<CatalogueSource>()
                .filter { !multi || SourceScore.normalizeLang(it.lang) in langs }
            var best: SourceEval? = null
            for (src in sources) {
                val e = evaluateSource(manga, src, ext.pkg, byHunt = true, langs) ?: continue
                if (best == null || e.score > best.score) best = e
            }
            when {
                best == null -> log("✗ ${ext.name}: não tem a obra.")
                !best.pageTestOk -> log("✗ ${ext.name}: tem a obra, mas a leitura falhou (${best.pageTestError}).")
                best.score < MIN_SCORE -> log("✗ ${ext.name}: nota baixa (${best.score}).")
                else -> {
                    keep = true
                    log("✓ ${ext.name}: nota ${best.score} — mantida instalada.")
                }
            }
        } finally {
            withContext(NonCancellable) {
                if (!keep) extLock.withLock { app.extensions.uninstall(ext.pkg) }
                removeTemp(ext.pkg)
            }
        }
    }

    /** Pesquisa o título na fonte; se achar a mesma obra, avalia e grava. `null` quando a fonte não tem a obra. */
    private suspend fun evaluateSource(manga: Manga, src: CatalogueSource, pkg: String?, byHunt: Boolean, langs: List<String>): SourceEval? {
        val target = SourceScore.normalizeTitle(manga.title)
        val t0 = System.currentTimeMillis()
        val results = withContext(Dispatchers.IO) { src.getSearchManga(1, manga.title, src.getFilterList()) }.mangas
        val searchMs = System.currentTimeMillis() - t0
        val found = results.firstOrNull { it.url == manga.url && src.id == manga.source }
            ?: results.firstOrNull { SourceScore.normalizeTitle(it.title) == target }
            ?: return null

        val timings = mutableListOf(searchMs)
        val t1 = System.currentTimeMillis()
        val chapters = withContext(Dispatchers.IO) { src.getMangaUpdate(found, emptyList(), false, true) }.chapters
        timings += System.currentTimeMillis() - t1
        val numbers = chapters.map { c -> c.chapter_number.takeIf { it >= 0f } ?: Db.parseNumber(c.name) }
        val latest = chapters.indices.maxByOrNull { numbers[it] }?.let { chapters[it] } ?: chapters.firstOrNull()
        val test = pageTest(src, latest)
        timings += test.timings

        val partial = SourceEval(
            mangaId = manga.id, sourceId = src.id, pkg = pkg, url = found.url, title = found.title, sourceName = src.name,
            lang = src.lang, score = 0, coverage = 0, freshness = 0, pageTest = 0, language = 0, latency = 0,
            chapterCount = chapters.size, lastChapter = numbers.filter { it >= 0f }.maxOrNull(),
            lastUpdate = chapters.map { it.date_upload }.filter { it > 0 }.maxOrNull(), pageTestOk = test.ok,
            pageTestError = test.error, latencyMs = timings.average().toInt(), installedByHunt = byHunt,
            evaluatedAt = System.currentTimeMillis(),
        )
        val others = app.db.evaluations(manga.id).filterNot { it.sourceId == partial.sourceId && it.url == partial.url }
        val e = partial.withScore(SourceScore.score(partial.measures, context(manga, others + partial, langs)))
        app.db.saveEvaluation(e)
        return e
    }

    class PageTest(val ok: Boolean, val error: String?, val timings: List<Long>)

    /** Baixa de fato a 1ª página do último capítulo, pelo mesmo caminho do leitor, e confere se é uma imagem. */
    private suspend fun pageTest(src: CatalogueSource, chapter: SChapter?): PageTest {
        val timings = mutableListOf<Long>()
        if (chapter == null) return PageTest(false, "Nenhum capítulo", timings)
        val http = src as? HttpSource ?: return PageTest(false, "A fonte não tem leitura online", timings)
        return try {
            val t0 = System.currentTimeMillis()
            val page = withContext(Dispatchers.IO) { src.getPageList(chapter) }.firstOrNull()
            timings += System.currentTimeMillis() - t0
            if (page == null) return PageTest(false, "Capítulo sem páginas", timings)
            val t1 = System.currentTimeMillis()
            val (bytes, mime) = withContext(Dispatchers.IO) {
                resolvePage(http, page)
                http.getImage(page).use { res -> res.body.bytes() to res.body.contentType()?.let { "${it.type}/${it.subtype}" } }
            }
            timings += System.currentTimeMillis() - t1
            when {
                bytes.isEmpty() -> PageTest(false, "Imagem vazia", timings)
                !isImage(bytes, mime) -> PageTest(false, "Não é uma imagem (o site devolveu HTML ou dados inválidos)", timings)
                bytes.size < MIN_IMAGE_BYTES -> PageTest(false, "Imagem muito pequena (${bytes.size} bytes)", timings)
                else -> PageTest(true, null, timings)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            PageTest(false, SourceScore.reason(e), timings)
        }
    }

    /** Recalcula as notas do título: o maior capítulo conhecido muda conforme mais fontes são avaliadas. */
    private suspend fun rescore(manga: Manga) {
        val all = app.db.evaluations(manga.id)
        if (all.isEmpty()) return
        val ctx = context(manga, all, userLanguages())
        all.forEach { e ->
            val r = SourceScore.score(e.measures, ctx)
            if (r.total != e.score || r.coverage != e.coverage) app.db.saveEvaluation(e.withScore(r))
        }
    }

    private suspend fun context(manga: Manga, evals: List<SourceEval>, langs: List<String>): SourceScore.Context {
        val own = app.db.chapters(manga.id).map { it.number }.filter { it >= 0f }.maxOrNull()
        val maxChapter = (listOfNotNull(own) + evals.mapNotNull { it.lastChapter }).maxOrNull()
        val completed = manga.status == SManga.COMPLETED || manga.status == SManga.PUBLISHING_FINISHED
        return SourceScore.Context(maxChapter, evals.maxOfOrNull { it.chapterCount } ?: 0, completed, langs, System.currentTimeMillis())
    }

    // ---------------------------------------------------------------- apoio

    /** Idiomas escolhidos nas extensões, pt-BR primeiro (sem "all", que vale para qualquer idioma). */
    private fun userLanguages(): List<String> =
        app.extensions.settings.value.langs.map { SourceScore.normalizeLang(it) }
            .filter { it != "all" && it != "other" && it.isNotBlank() }
            .distinct()
            .sortedWith(compareBy({ if (it == "pt-br") 0 else if (it == "en") 1 else 2 }, { it }))
            .ifEmpty { listOf("pt-br") }

    private fun log(line: String) {
        _state.update { s -> s?.let { it.copy(log = (it.log + line).takeLast(LOG_LINES)) } }
    }

    @Synchronized
    private fun addTemp(pkg: String) {
        prefs.edit().putStringSet(TEMP, prefs.getStringSet(TEMP, emptySet()).orEmpty() + pkg).commit()
    }

    @Synchronized
    private fun removeTemp(pkg: String) {
        prefs.edit().putStringSet(TEMP, prefs.getStringSet(TEMP, emptySet()).orEmpty() - pkg).apply()
    }

    companion object {
        const val MAX_CANDIDATES = 30
        const val CONCURRENCY = 2
        const val SOURCE_TIMEOUT_MS = 45_000L
        const val MIN_SCORE = 40
        const val MIN_IMAGE_BYTES = 5 * 1024
        private const val REUSE_MS = 24L * 60 * 60 * 1000
        private const val LOG_LINES = 40
        private const val TEMP = "temp_packages"

        /**
         * Extensões a testar: nos idiomas do usuário (na ordem dele) e depois as multilíngues, sem as já instaladas e sem
         * +18 com o modo +18 desligado.
         */
        fun candidates(available: List<RepoExtension>, installed: Set<String>, langs: List<String>, adultMode: Boolean, limit: Int): List<RepoExtension> {
            fun rank(lang: String): Int {
                val l = SourceScore.normalizeLang(lang)
                val i = langs.indexOf(l)
                return if (i >= 0) i else if (l == "all") langs.size else Int.MAX_VALUE
            }
            return available.asSequence()
                .filter { it.pkg !in installed }
                .filter { adultMode || !it.adult }
                .filter { rank(it.lang) != Int.MAX_VALUE }
                .sortedWith(compareBy({ rank(it.lang) }, { it.name.lowercase() }))
                .take(limit)
                .toList()
        }

        /** Confere pelo tipo informado ou pelos primeiros bytes (JPEG, PNG, WebP, GIF, AVIF). */
        fun isImage(b: ByteArray, mime: String?): Boolean {
            if (mime != null && mime.startsWith("image/") && !mime.contains("svg")) return true
            if (b.size < 12) return false
            fun at(i: Int) = b[i].toInt() and 0xFF
            return (at(0) == 0xFF && at(1) == 0xD8) ||
                (at(0) == 0x89 && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte()) ||
                (b[0] == 'R'.code.toByte() && b[8] == 'W'.code.toByte() && b[9] == 'E'.code.toByte()) ||
                (b[0] == 'G'.code.toByte() && b[1] == 'I'.code.toByte() && b[2] == 'F'.code.toByte()) ||
                (b[4] == 'f'.code.toByte() && b[5] == 't'.code.toByte() && b[6] == 'y'.code.toByte() && b[7] == 'p'.code.toByte())
        }
    }
}
