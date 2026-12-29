package com.mangaverse.mobile.notify

import android.content.Context
import android.util.Log
import com.mangaverse.desktop.ui.Tray
import com.mangaverse.mobile.app
import com.mangaverse.mobile.data.LibraryUpdateResult
import com.mangaverse.mobile.data.NewChapters
import com.mangaverse.mobile.data.updateLibrary
import com.mangaverse.mobile.update.AppRelease
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/** Avisos do Windows: capítulos novos dos títulos da biblioteca e versão nova do app, enquanto o MangaVerse estiver aberto. */
class Notifications(private val context: Context) {

    /** [tray]: fechar a janela deixa o app perto do relógio, procurando capítulos. */
    data class Settings(val chapters: Boolean, val appUpdates: Boolean, val intervalHours: Int, val tray: Boolean)

    private val prefs = context.getSharedPreferences("notifications", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(
        Settings(prefs.getBoolean("chapters", true), prefs.getBoolean("app_updates", true), prefs.getInt("interval_hours", 6), prefs.getBoolean("tray", false)),
    )
    val settings: StateFlow<Settings> = _settings

    fun updateSettings(s: Settings) {
        prefs.edit().putBoolean("chapters", s.chapters).putBoolean("app_updates", s.appUpdates).putInt("interval_hours", s.intervalHours).putBoolean("tray", s.tray).apply()
        _settings.value = s
    }

    /** Última varredura da biblioteca, mostrada nos Ajustes. */
    data class LastCheck(val at: Long, val summary: String)

    private val _lastCheck = MutableStateFlow(LastCheck(prefs.getLong("last_check", 0), prefs.getString("last_result", "").orEmpty()))
    val lastCheck: StateFlow<LastCheck> = _lastCheck

    fun recordCheck(r: LibraryUpdateResult) {
        if (r.checked == 0) return // biblioteca vazia: não conta como procura feita
        val summary = buildString {
            append("${r.checked} título(s) conferido(s), ")
            append(if (r.newChapters == 0) "nenhum capítulo novo" else "${r.newChapters} capítulo(s) novo(s)")
            if (r.failures.isNotEmpty()) append(". ${r.failures.size} falharam: ${r.failures.first()}")
        }
        val now = System.currentTimeMillis()
        prefs.edit().putLong("last_check", now).putString("last_result", summary).apply()
        _lastCheck.value = LastCheck(now, summary)
    }

    private var timer: Job? = null

    /** Confere de tempos em tempos se já passou da hora de procurar. */
    fun schedule() {
        timer?.cancel()
        timer = context.app.scope.launch {
            notifyPendingSafe()
            while (true) {
                checkNow(force = false)
                delay(10 * 60_000L)
            }
        }
    }

    private val _checking = MutableStateFlow(false)
    val checking: StateFlow<Boolean> = _checking

    fun checkNow(force: Boolean) {
        val s = _settings.value
        if (!force && System.currentTimeMillis() - _lastCheck.value.at < TimeUnit.HOURS.toMillis(s.intervalHours.toLong())) return
        if (!_checking.compareAndSet(expect = false, update = true)) return
        context.app.scope.launch {
            try {
                if (!force && s.appUpdates) context.app.updater.checkPeriodic()?.let(::notifyAppUpdate)
                if (s.chapters && withTimeoutOrNull(60_000) { context.app.extensions.ready.first { it } } != null) {
                    updateLibrary(context.app)
                    notifyPending()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Falha ao atualizar a biblioteca", e)
            } finally {
                _checking.value = false
            }
        }
    }

    private val notifyLock = Mutex()

    private suspend fun notifyPendingSafe() { runCatching { notifyPending() } }

    /** Avisa dos capítulos novos ainda não avisados (ficam marcados no banco até sair o aviso). */
    suspend fun notifyPending() {
        if (!_settings.value.chapters) return
        notifyLock.withLock {
            val hidden = context.app.extensions.hiddenSourceIds()
            val news = context.app.db.pendingNews().filter { it.manga.source !in hidden }
            if (news.isEmpty()) return@withLock
            if (show(news)) news.forEach { context.app.db.clearNews(it.manga.id) }
        }
    }

    private fun show(news: List<NewChapters>): Boolean {
        val one = news.singleOrNull()
        return if (one != null) {
            val latest = one.chapters.first()
            val text = if (one.chapters.size == 1) latest.name else "${one.chapters.size} capítulos novos · ${latest.name}"
            Tray.notify(one.manga.title, text) { nav -> nav.homeTab("LIBRARY"); nav.manga(one.manga.id) }
        } else {
            Tray.notify("${news.sumOf { it.chapters.size }} capítulo(s) novo(s)", news.joinToString { it.manga.title }) { nav -> nav.homeTab("LIBRARY") }
        }
    }

    /** A pessoa abriu o título: não precisa mais avisar. */
    suspend fun seen(mangaId: Long) = context.app.db.clearNews(mangaId)

    /** Avisa de uma versão nova (só uma vez por versão). */
    private fun notifyAppUpdate(release: AppRelease) {
        if (prefs.getString("notified_version", null) == release.version) return
        if (Tray.notify("MangaVerse ${release.version} disponível", "Clique para atualizar o app") { }) prefs.edit().putString("notified_version", release.version).apply()
    }

    companion object {
        private const val TAG = "Notifications"
        val INTERVALS = listOf(3, 6, 12, 24)
    }
}
