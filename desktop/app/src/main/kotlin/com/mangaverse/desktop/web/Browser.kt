package com.mangaverse.desktop.web

import com.mangaverse.desktop.compat.Compat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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
import kotlin.concurrent.thread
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

    /** Janela aberta. [run] acompanha até ela ser fechada; [close] fecha. */
    class Window internal constructor(private val process: Process, private val profile: File, private val http: OkHttpClient) {
        /** Endereço que a janela está mostrando agora. */
        @Volatile var url: String = ""
            private set

        /** Copia os cookies para o app enquanto a janela estiver aberta e chama [onTick] a cada leitura. */
        suspend fun run(onTick: suspend (Window) -> Unit) = withContext(Dispatchers.IO) {
            val port = withTimeoutOrNull(20_000) { devPort() } ?: error("O $name não abriu.")
            var misses = 0
            while (coroutineContext.isActive && misses < 2) {
                val page = runCatching { page(port) }.getOrNull()
                if (page == null) misses++ else {
                    misses = 0
                    url = page.optString("url")
                    runCatching { importCookies(page.getString("webSocketDebuggerUrl")) }
                    onTick(this@Window)
                }
                delay(1200)
            }
        }

        private suspend fun devPort(): Int {
            val f = File(profile, PORT_FILE)
            while (true) {
                runCatching { f.readLines().firstOrNull()?.trim()?.toInt() }.getOrNull()?.let { return it }
                delay(200)
            }
        }

        private fun page(port: Int): JSONObject? {
            val text = http.newCall(Request.Builder().url("http://127.0.0.1:$port/json/list").build()).execute().use { it.body.string() }
            val arr = org.json.JSONArray(text)
            return (0 until arr.length()).map { arr.getJSONObject(it) }.firstOrNull { it.optString("type") == "page" }
        }

        private suspend fun importCookies(ws: String) {
            val list = command(ws, "Network.getAllCookies").getJSONArray("cookies")
            for (i in 0 until list.length()) {
                val c = list.getJSONObject(i)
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
        }

        private suspend fun command(ws: String, method: String): JSONObject {
            val result = CompletableFuture<JSONObject>()
            val socket = http.newWebSocket(Request.Builder().url(ws).build(), object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) { webSocket.send("""{"id":1,"method":"$method"}""") }
                override fun onMessage(webSocket: WebSocket, text: String) {
                    val o = JSONObject(text)
                    if (o.optInt("id") == 1) o.optJSONObject("result")?.let(result::complete) ?: result.completeExceptionally(IllegalStateException(text))
                }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { result.completeExceptionally(t) }
            })
            try {
                return runInterruptible { result.get(5, TimeUnit.SECONDS) }
            } finally {
                socket.close(1000, null)
            }
        }

        /** Fecha pelo próprio navegador, para ele guardar a sessão do site; se não responder, encerra o processo. */
        fun close() { thread(isDaemon = true) { closeWindow() } }

        internal fun closeWindow() {
            shutdown(profile, http)
            if (!process.waitFor(4, TimeUnit.SECONDS)) { process.descendants().forEach { it.destroy() }; process.destroy() }
        }
    }

    /** Fecha a janela que estiver aberta neste perfil (só o do MangaVerse), inclusive uma que sobrou de outra execução. */
    private fun shutdown(profile: File, http: OkHttpClient) {
        runCatching {
            val port = File(profile, PORT_FILE).readLines().first().trim().toInt()
            val info = http.newCall(Request.Builder().url("http://127.0.0.1:$port/json/version").build()).execute().use { JSONObject(it.body.string()) }
            val done = CompletableFuture<Unit>()
            http.newWebSocket(Request.Builder().url(info.getString("webSocketDebuggerUrl")).build(), object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) { webSocket.send("""{"id":1,"method":"Browser.close"}""") }
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { done.complete(Unit) }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { done.complete(Unit) }
            })
            done.get(4, TimeUnit.SECONDS)
        }
    }

    private var current: Window? = null

    /** Abre [url]. Uma janela por vez: a anterior é fechada. */
    @Synchronized
    fun open(url: String, agent: String?, dataDir: File, width: Int = 1100, height: Int = 860): Window {
        require(url.startsWith("https://") || url.startsWith("http://")) { "Endereço inválido" }
        val browser = exe ?: error("Não encontrei o Edge, o Chrome nem o Brave neste computador.")
        val profile = File(dataDir, "navegador").apply { mkdirs() }
        val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()
        current?.closeWindow() ?: shutdown(profile, http)
        File(profile, PORT_FILE).delete()
        val args = listOfNotNull(
            browser.absolutePath, "--app=$url", "--user-data-dir=${profile.absolutePath}", "--window-size=$width,$height",
            // só este computador alcança a porta, que o navegador sorteia a cada vez
            "--remote-debugging-port=0", "--no-first-run", "--no-default-browser-check", "--disable-sync",
            agent?.takeIf { it != userAgent }?.let { "--user-agent=$it" },
        )
        val p = ProcessBuilder(args).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        return Window(p, profile, http).also { current = it }
    }

    private const val PORT_FILE = "DevToolsActivePort"
}
