package com.mangaverse.desktop

import com.mangaverse.desktop.compat.Compat
import com.mangaverse.desktop.web.Browser
import com.mangaverse.mobile.reader.chapterNumberIn
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

class BrowserTest {
    @Test fun `numero do capitulo no titulo da janela`() {
        assertEquals(1203f, chapterNumberIn("One Piece — Capítulo 1203: As Pegadas do Herói · Mugiwaras Oficial"))
        assertEquals(10.5f, chapterNumberIn("Solo Leveling Cap. 10,5 | Site"))
        assertEquals(7f, chapterNumberIn("Chapter 7 - 100 Girlfriends"))
        assertNull(chapterNumberIn("One Piece 1203"))
        assertNull(chapterNumberIn("Um momento…"))
        assertNull(chapterNumberIn("Capa 3"))
    }

    @Test fun `so entram os cookies do site aberto`() {
        assertTrue(Browser.sameSite(".mugiwarasoficial.org", "mugiwarasoficial.org"))
        assertTrue(Browser.sameSite("api.site.com.br", "www.site.com.br"))
        assertFalse(Browser.sameSite(".bing.com", "mugiwarasoficial.org"))
        assertFalse(Browser.sameSite("outro.com.br", "site.com.br"))
    }

    /** Abre o navegador de verdade num site local. Só no Windows. */
    @Test fun `janela comum, titulo acompanhado e cookies copiados ao fechar`() {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val app = TestApp.app
        val seen = CopyOnWriteArrayList<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { x ->
            x.requestURI.query?.let { seen += it }
            if (x.requestURI.path == "/") {
                x.responseHeaders.add("Set-Cookie", "guardado=abc; Max-Age=3600; Path=/")
            }
            val body = "<meta charset=utf-8><title>Obra — Capítulo 1</title><script>fetch('/r?webdriver='+navigator.webdriver);setTimeout(()=>{document.title='Obra — Capítulo 2'},2500)</script>oi".toByteArray()
            x.responseHeaders.add("Content-Type", "text/html")
            x.sendResponseHeaders(200, body.size.toLong()); x.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            repeat(2) { round ->
                Compat.cookies.removeAll()
                val t = System.currentTimeMillis()
                val w = Browser.open("http://localhost:${server.address.port}/", null, app.home, 400, 300)
                val titles = mutableListOf<String>()
                runBlocking { withTimeout(30_000) { w.run { titles += it; if ("Capítulo 2" in it) w.requestClose() } } }
                val closed = System.currentTimeMillis()
                w.finish()
                println("volta $round: janela ${closed - t} ms, cookies em ${System.currentTimeMillis() - closed} ms, títulos $titles, cookies ${Compat.cookies.cookies.map { it.name }}")
                assertTrue(titles.toString(), titles.any { chapterNumberIn(it) == 1f } && chapterNumberIn(titles.last()) == 2f)
                assertEquals("abc", Compat.cookies.cookies.first { it.name == "guardado" }.value)
            }
            println(seen)
            // uma visita por volta: a leitura dos cookies não abre o site de novo
            assertEquals(listOf("webdriver=false", "webdriver=false"), seen.toList())
        } finally {
            server.stop(0)
        }
    }
}
