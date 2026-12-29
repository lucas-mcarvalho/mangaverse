package com.mangaverse.mobile.update

import android.content.Context
import android.util.Log
import com.mangaverse.mobile.BuildConfig
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.Headers
import org.json.JSONArray
import java.io.File
import java.security.MessageDigest
import kotlin.system.exitProcess

/** Versão publicada numa Release do GitHub com o .exe do Windows. */
data class AppRelease(val version: String, val notes: String, val setupUrl: String, val size: Long, val page: String, val sha256: String)

/**
 * Atualização do próprio app: procura nas Releases do GitHub ([BuildConfig.UPDATE_REPO]) uma tag `desktop-v…` mais nova
 * com um `.exe`, baixa, confere o SHA-256 informado pelo GitHub e abre: o arquivo novo troca o programa e reabre o MangaVerse.
 */
class AppUpdater(context: Context, private val network: NetworkHelper, private val scope: CoroutineScope) {

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val release: AppRelease) : State
        data class Downloading(val release: AppRelease, val progress: Float) : State
        data class Installing(val release: AppRelease) : State
        data class Failed(val message: String, val release: AppRelease?) : State
    }

    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val dir = File(context.cacheDir, "updates").apply { mkdirs() }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    data class Settings(val checkOnStart: Boolean, val autoInstall: Boolean)

    // instalar fecha a janela: no PC só acontece sozinho se a pessoa ligar
    private val _settings = MutableStateFlow(Settings(prefs.getBoolean("check_on_start", true), prefs.getBoolean("auto_install", false)))
    val settings: StateFlow<Settings> = _settings

    fun updateSettings(s: Settings) {
        prefs.edit().putBoolean("check_on_start", s.checkOnStart).putBoolean("auto_install", s.autoInstall).apply()
        _settings.value = s
    }

    var skippedVersion: String?
        get() = prefs.getString("skipped", null)
        private set(v) = prefs.edit().putString("skipped", v).apply()

    val currentVersion: String get() = BuildConfig.VERSION_NAME

    private fun due() = System.currentTimeMillis() - prefs.getLong("last_check", 0) >= 6 * 3600_000L

    /** Na abertura do app: procura no máximo a cada 6 h. */
    fun checkOnStart() {
        dir.listFiles().orEmpty().forEach { it.delete() }
        if (!_settings.value.checkOnStart || !due()) return
        scope.launch { checkQuietly()?.let { if (_settings.value.autoInstall) downloadAndInstall(it) } }
    }

    /** Com o app aberto há muito tempo. */
    suspend fun checkPeriodic(): AppRelease? = if (due()) checkQuietly() else null

    private suspend fun checkQuietly(): AppRelease? {
        val release = check(manual = false) ?: return null
        if (release.version == skippedVersion) { _state.value = State.Idle; return null }
        return release
    }

    /** Procura uma versão nova. Devolve a release se houver uma mais nova que a instalada. */
    suspend fun check(manual: Boolean = true): AppRelease? {
        if (_state.value is State.Downloading || _state.value is State.Installing) return null
        _state.value = State.Checking
        return try {
            val release = withContext(Dispatchers.IO) { latestRelease() }
            prefs.edit().putLong("last_check", System.currentTimeMillis()).apply()
            if (release != null && isNewer(release.version, currentVersion)) {
                if (manual && release.version == skippedVersion) skippedVersion = null
                _state.value = State.Available(release)
                release
            } else {
                _state.value = State.UpToDate
                null
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Falha ao procurar atualização", e)
            _state.value = if (manual) State.Failed("Não foi possível procurar atualizações: ${e.message ?: e.javaClass.simpleName}", null) else State.Idle
            null
        }
    }

    fun skip(release: AppRelease) {
        skippedVersion = release.version
        _state.value = State.Idle
    }

    fun dismiss() {
        if (_state.value !is State.Downloading && _state.value !is State.Installing) _state.value = State.Idle
    }

    private suspend fun latestRelease(): AppRelease? {
        val url = "https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases?per_page=30"
        val headers = Headers.headersOf("Accept", "application/vnd.github+json", "X-GitHub-Api-Version", "2022-11-28")
        return parse(network.client.newCall(GET(url, headers, CacheControl.FORCE_NETWORK)).awaitSuccess().use { it.body.string() })
    }

    fun downloadAndInstall(release: AppRelease) {
        if (_state.value is State.Downloading || _state.value is State.Installing) return
        scope.launch(Dispatchers.IO) {
            val file = File(dir, "MangaVerse-${release.version}.exe")
            try {
                _state.value = State.Downloading(release, 0f)
                download(release, file)
                _state.value = State.Installing(release)
                // o arquivo novo espera este processo fechar, troca o programa e abre de novo
                ProcessBuilder(file.absolutePath).start()
                exitProcess(0)
            } catch (e: Exception) {
                file.delete()
                if (e is CancellationException) throw e
                Log.w(TAG, "Falha ao atualizar", e)
                _state.value = State.Failed(e.message ?: e.javaClass.simpleName, release)
            }
        }
    }

    private suspend fun download(release: AppRelease, file: File) {
        val digest = MessageDigest.getInstance("SHA-256")
        network.client.newBuilder().callTimeout(java.time.Duration.ZERO).build().newCall(GET(release.setupUrl, cache = CacheControl.FORCE_NETWORK)).awaitSuccess().use { res ->
            val total = res.body.contentLength().takeIf { it > 0 } ?: release.size
            var done = 0L
            res.body.byteStream().use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        done += n
                        if (total > 0) _state.value = State.Downloading(release, (done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
        }
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        check(hash == release.sha256) { "O arquivo baixado não confere com o publicado. Tente de novo." }
    }

    companion object {
        private const val TAG = "AppUpdater"

        /** A release `desktop-v…` mais nova que tenha .exe com SHA-256. As do Android e do site são ignoradas. */
        fun parse(json: String): AppRelease? {
            val arr = JSONArray(json)
            return (0 until arr.length()).map { arr.getJSONObject(it) }
                .filter { !it.optBoolean("draft") && !it.optBoolean("prerelease") && it.optString("tag_name").startsWith("desktop-v") }
                .mapNotNull { r ->
                    val assets = r.optJSONArray("assets") ?: return@mapNotNull null
                    val exe = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull { it.optString("name").endsWith(".exe", true) } ?: return@mapNotNull null
                    val sha = exe.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:") ?: return@mapNotNull null
                    AppRelease(versionOf(r.optString("tag_name")), r.optString("body").trim(), exe.optString("browser_download_url"), exe.optLong("size"), r.optString("html_url"), sha)
                }
                .maxWithOrNull { a, b -> compareVersions(a.version, b.version) }
        }

        fun versionOf(text: String): String = Regex("(\\d+(?:\\.\\d+)+|\\d+)").find(text)?.value.orEmpty()

        fun compareVersions(a: String, b: String): Int {
            val x = a.split('.').map { it.toIntOrNull() ?: 0 }
            val y = b.split('.').map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(x.size, y.size)) {
                val c = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 })
                if (c != 0) return c
            }
            return 0
        }

        fun isNewer(candidate: String, current: String) = compareVersions(versionOf(candidate), versionOf(current)) > 0
    }
}
