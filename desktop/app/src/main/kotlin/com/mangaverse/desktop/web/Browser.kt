package com.mangaverse.desktop.web

import com.mangaverse.desktop.compat.Compat
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.ptr.IntByReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.File
import java.net.HttpCookie
import java.net.URI
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/**
 * Navegador do próprio Windows (Edge; na falta dele, Chrome ou Brave) para abrir a página de um site numa janela à parte.
 * Usa um perfil só do MangaVerse. A verificação do site é feita pela pessoa; o app só aproveita os cookies que o site
 * deu, que é o que as extensões precisam para continuar.
 */
object Browser {
    private fun env(name: String) = System.getenv(name).orEmpty()

    private val candidates: List<File> by lazy {
        val roots = listOf(env("ProgramFiles(x86)"), env("ProgramFiles"), env("LOCALAPPDATA")).filter { it.isNotBlank() }
        listOf("Microsoft/Edge/Application/msedge.exe", "Google/Chrome/Application/chrome.exe", "BraveSoftware/Brave-Browser/Application/brave.exe")
            .flatMap { p -> roots.map { File(it, p) } }
    }

    val exe: File? get() = candidates.firstOrNull { it.isFile }
    val name: String get() = when (exe?.name) { "msedge.exe" -> "Edge"; "chrome.exe" -> "Chrome"; "brave.exe" -> "Brave"; else -> "navegador" }

    /** O mesmo User-Agent do navegador instalado: o cookie da verificação só vale para quem se apresenta igual. */
    val userAgent: String by lazy {
        val major = exe?.parentFile?.list().orEmpty().mapNotNull { Regex("^(\\d+)\\.\\d+\\.\\d+\\.\\d+$").find(it)?.groupValues?.get(1)?.toInt() }.maxOrNull() ?: 140
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$major.0.0.0 Safari/537.36" +
            if (exe?.name == "msedge.exe") " Edg/$major.0.0.0" else ""
    }

    /**
     * Janela aberta: uma janela comum do navegador, sem nenhum controle do app. Com a porta de depuração ligada o navegador
     * se declara automatizado aos sites, e a verificação deles recusa até quem a faz direito. Por isso o app só olha o título
     * da janela, e busca os cookies depois que ela fecha ([finish]).
     */
    class Window internal constructor(private val process: Process, private val profile: File, private val site: String) {
        private var hwnd: WinDef.HWND? = null
        private var finished = false
        @Volatile private var closing = false

        /** Título da página que a janela está mostrando. */
        @Volatile var title: String = ""
            private set

        /** Acompanha a janela até ela ser fechada (pela pessoa ou por [requestClose]). */
        suspend fun run(onTitle: suspend (String) -> Unit) = withContext(Dispatchers.IO) {
            val h = withTimeoutOrNull(20_000) {
                var found = windowsOf(process.pid()).firstOrNull()
                while (found == null && process.isAlive) { delay(200); found = windowsOf(process.pid()).firstOrNull() }
                found
            } ?: error("O $name não abriu.")
            hwnd = h
            while (coroutineContext.isActive && !closing && process.isAlive && User32.INSTANCE.IsWindow(h)) {
                val now = titleOf(h)
                if (now.isNotBlank() && now != title) { title = now; onTitle(now) }
                delay(500)
            }
        }

        fun requestClose() { closing = true }

        /** Fecha a janela (se ainda estiver aberta) e copia para o app os cookies que o site deu. Pode levar uns segundos. */
        fun finish() = synchronized(Browser) {
            if (finished) return@synchronized
            finished = true
            closing = true
            end(process.toHandle())
            pidFile(profile).delete()
            runCatching { importCookies(profile, site) }.onFailure { println("Cookies de $site: $it") }
            if (current === this) current = null
        }
    }

    // ------------------------------------------------------------------ janelas do Windows

    private fun windowsOf(pid: Long): List<WinDef.HWND> {
        val out = mutableListOf<WinDef.HWND>()
        User32.INSTANCE.EnumWindows({ h, _ ->
            val owner = IntByReference()
            User32.INSTANCE.GetWindowThreadProcessId(h, owner)
            if (owner.value.toLong() == pid && User32.INSTANCE.IsWindowVisible(h) && titleOf(h).isNotBlank()) out += h
            true
        }, null)
        return out
    }

    private fun titleOf(h: WinDef.HWND): String {
        val buf = CharArray(512)
        return String(buf, 0, User32.INSTANCE.GetWindowText(h, buf, buf.size))
    }

    /** Fecha como o X da janela, para o navegador guardar a sessão; se não responder, encerra o processo. */
    private fun end(p: ProcessHandle) {
        if (!p.isAlive) return
        windowsOf(p.pid()).forEach { User32.INSTANCE.PostMessage(it, WinUser.WM_CLOSE, WinDef.WPARAM(0), WinDef.LPARAM(0)) }
        if (runCatching { p.onExit().get(5, TimeUnit.SECONDS) }.isSuccess) return
        p.descendants().forEach { it.destroyForcibly() }
        p.destroyForcibly()
        runCatching { p.onExit().get(3, TimeUnit.SECONDS) }
    }

    // ------------------------------------------------------------------ cookies

    /**
     * Lê os cookies do perfil do MangaVerse com o navegador sem janela e sem rede: nenhum site é contatado assim.
     * Os cookies sem validade o navegador descarta ao fechar a janela, como sempre faz. Só entram no app os do [site] que a pessoa abriu.
     */
    private fun importCookies(profile: File, site: String) {
        val browser = exe ?: return
        val port = File(profile, PORT_FILE).apply { delete() }
        val p = ProcessBuilder(
            browser.absolutePath, "--headless=new", "--remote-debugging-port=0", "--user-data-dir=${profile.absolutePath}",
            "--no-first-run", "--no-default-browser-check", "--disable-sync", "--disable-background-mode", "--disable-extensions",
            "--host-resolver-rules=MAP * ~NOTFOUND", "about:blank",
        ).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        val http = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).build()
        try {
            val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(12)
            var lines = emptyList<String>()
            while (lines.size < 2) {
                check(p.isAlive && System.nanoTime() < end) { "o $name não respondeu" }
                Thread.sleep(100)
                lines = runCatching { port.readLines() }.getOrDefault(emptyList())
            }
            val ws = "ws://127.0.0.1:${lines[0].trim()}${lines[1].trim()}"
            val list = command(http, ws, "Storage.getCookies").getJSONArray("cookies")
            for (i in 0 until list.length()) list.getJSONObject(i).let { if (sameSite(it.getString("domain"), site)) keep(it) }
            runCatching { command(http, ws, "Browser.close") }
        } finally {
            if (!p.waitFor(4, TimeUnit.SECONDS)) { p.descendants().forEach { it.destroyForcibly() }; p.destroyForcibly() }
            port.delete()
            http.dispatcher.executorService.shutdown()
            http.connectionPool.evictAll()
        }
    }

    /** O cookie é do endereço aberto ou de outro do mesmo site (ex.: api.site.com e site.com)? */
    internal fun sameSite(cookieDomain: String, site: String): Boolean {
        fun top(host: String) = "https://$host/".toHttpUrlOrNull()?.let { it.topPrivateDomain() ?: it.host }
        return top(cookieDomain.removePrefix(".")).let { it != null && it == top(site) }
    }

    private fun keep(c: JSONObject) {
        val domain = c.getString("domain")
        val cookie = HttpCookie(c.getString("name"), c.getString("value")).apply {
            version = 0
            this.domain = domain
            path = c.optString("path", "/")
            secure = c.optBoolean("secure")
            isHttpOnly = c.optBoolean("httpOnly")
            val expires = c.optDouble("expires", -1.0)
            maxAge = if (expires > 0) (expires.toLong() - System.currentTimeMillis() / 1000).coerceAtLeast(0) else -1
        }
        Compat.cookies.add(URI("https://${domain.removePrefix(".")}/"), cookie)
    }

    private fun command(http: OkHttpClient, ws: String, method: String): JSONObject {
        val result = CompletableFuture<JSONObject>()
        val socket = http.newWebSocket(Request.Builder().url(ws).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) { webSocket.send("""{"id":1,"method":"$method"}""") }
            override fun onMessage(webSocket: WebSocket, text: String) {
                val o = JSONObject(text)
                if (o.optInt("id") == 1) o.optJSONObject("result")?.let(result::complete) ?: result.completeExceptionally(IllegalStateException(text.take(200)))
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { result.completeExceptionally(t) }
        })
        try { return result.get(5, TimeUnit.SECONDS) } finally { socket.close(1000, null) }
    }

    // ------------------------------------------------------------------ abrir

    private var current: Window? = null
    private fun pidFile(profile: File) = File(profile, "mangaverse.pid")

    /** Uma janela que sobrou de outra execução do MangaVerse ainda segura o perfil: fecha. */
    private fun closeLeftover(profile: File) {
        val (pid, started) = runCatching { pidFile(profile).readText().split(' ').map { it.toLong() } }.getOrNull()?.takeIf { it.size == 2 } ?: return
        ProcessHandle.of(pid).orElse(null)?.takeIf { startOf(it) == started }?.let(::end)
        pidFile(profile).delete()
    }

    private fun startOf(p: ProcessHandle) = p.info().startInstant().map { it.toEpochMilli() }.orElse(0)

    /** Abre [url]. Uma janela por vez: a anterior é fechada. */
    fun open(url: String, agent: String?, dataDir: File, width: Int = 1100, height: Int = 860): Window = synchronized(this) {
        val site = requireNotNull(url.toHttpUrlOrNull()) { "Endereço inválido" }.host
        val browser = exe ?: error("Não encontrei o Edge, o Chrome nem o Brave neste computador.")
        val profile = File(dataDir, "navegador").apply { mkdirs() }
        current?.finish() ?: closeLeftover(profile)
        val args = listOfNotNull(
            browser.absolutePath, "--app=$url", "--user-data-dir=${profile.absolutePath}", "--window-size=$width,$height",
            "--no-first-run", "--no-default-browser-check", "--disable-sync", "--disable-background-mode",
            agent?.takeIf { it != userAgent }?.let { "--user-agent=$it" },
        )
        val p = ProcessBuilder(args).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        runCatching { pidFile(profile).writeText("${p.pid()} ${startOf(p.toHandle())}") }
        Window(p, profile, site).also { current = it }
    }

    /** Ao sair do app: a janela do site fecha junto. */
    fun quit() { current?.finish() }

    private const val PORT_FILE = "DevToolsActivePort"
}
