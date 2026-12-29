package com.mangaverse.desktop.compat

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.CookieManager
import java.net.CookieStore
import java.net.HttpCookie
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Cookies dos sites, guardados em arquivo: a verificação feita num site continua valendo depois de fechar o app. */
class PersistentCookieStore(private val file: File) : CookieStore {
    @Serializable
    private data class Saved(
        val uri: String, val name: String, val value: String, val domain: String? = null, val path: String? = null,
        val expiresAt: Long = -1, val secure: Boolean = false, val httpOnly: Boolean = false,
    )

    private data class Key(val name: String, val domain: String, val path: String)

    private val memory: CookieStore = CookieManager().cookieStore
    private val saved = LinkedHashMap<Key, Saved>()
    private val json = Json { ignoreUnknownKeys = true }

    init {
        runCatching {
            if (file.isFile) json.decodeFromString<List<Saved>>(file.readText()).filter { it.expiresAt > System.currentTimeMillis() }.forEach { s ->
                val c = HttpCookie(s.name, s.value).apply {
                    version = 0
                    domain = s.domain
                    path = s.path
                    secure = s.secure
                    isHttpOnly = s.httpOnly
                    maxAge = (s.expiresAt - System.currentTimeMillis()) / 1000
                }
                memory.add(URI(s.uri), c)
                saved[key(URI(s.uri), c)] = s
            }
        }
    }

    private fun key(uri: URI?, c: HttpCookie) = Key(c.name, (c.domain ?: uri?.host).orEmpty().removePrefix(".").lowercase(), c.path ?: "/")

    @Synchronized
    override fun add(uri: URI?, cookie: HttpCookie) {
        memory.add(uri, cookie)
        val k = key(uri, cookie)
        // os de sessão (sem validade) ficam só na memória, como num navegador
        val changed = if (cookie.maxAge > 0 && uri != null) {
            val s = Saved(
                uri.toString(), cookie.name, cookie.value, cookie.domain, cookie.path,
                System.currentTimeMillis() + cookie.maxAge.coerceAtMost(YEAR) * 1000, cookie.secure, cookie.isHttpOnly,
            )
            val old = saved.put(k, s)
            old == null || old.value != s.value || s.expiresAt - old.expiresAt > 60_000
        } else {
            saved.remove(k) != null
        }
        if (changed) write()
    }

    override fun get(uri: URI?): List<HttpCookie> = memory.get(uri)

    override fun getCookies(): List<HttpCookie> = memory.cookies

    override fun getURIs(): List<URI> = memory.urIs

    @Synchronized
    override fun remove(uri: URI?, cookie: HttpCookie): Boolean {
        if (saved.remove(key(uri, cookie)) != null) write()
        return memory.remove(uri, cookie)
    }

    @Synchronized
    override fun removeAll(): Boolean {
        saved.clear()
        write()
        return memory.removeAll()
    }

    private fun write() {
        runCatching {
            val tmp = File(file.path + ".tmp")
            tmp.writeText(json.encodeToString(saved.values.toList()))
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }
    }

    private companion object {
        const val YEAR = 365L * 24 * 3600
    }
}
