package com.mangaverse.desktop

import androidx.compose.ui.graphics.toPixelMap
import com.mangaverse.desktop.compat.PersistentCookieStore
import com.mangaverse.mobile.data.BackupCodec
import com.mangaverse.mobile.reader.PageLayout
import com.mangaverse.mobile.reader.probePage
import com.mangaverse.mobile.update.AppUpdater
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import java.net.HttpCookie
import java.net.URI
import javax.imageio.ImageIO

class DesktopTest {
    private val db get() = TestApp.app.db

    private fun chapter(u: String, n: Float) = SChapter.create().apply { url = u; name = "Capítulo $n"; chapter_number = n; date_upload = 1000L * n.toLong() }
    private suspend fun title(url: String) = db.networkToLocal(42, SManga.create().apply { this.url = url; title = "Título $url" })

    @Test fun `banco guarda titulo, capitulos, progresso e historico`() = runBlocking {
        val m = title("/a")
        assertEquals("não duplica o mesmo título", m.id, title("/a").id)
        db.setFavorite(m.id, true)
        assertEquals("primeira carga não conta como novidade", 0, db.pendingNews().size)
        db.syncChapters(m.id, listOf(chapter("/a/2", 2f), chapter("/a/1", 1f)))
        val c1 = db.chapters(m.id).first { it.url == "/a/1" }
        db.saveProgress(c1.id, 3, 10, false)
        assertEquals(3, db.getChapter(c1.id)!!.lastPage)
        db.saveProgress(c1.id, 9, 10, true)
        assertTrue(db.getChapter(c1.id)!!.read)
        assertEquals(1, db.history().count { it.manga.id == m.id })
        // capítulo novo depois da primeira carga: vira aviso
        db.syncChapters(m.id, listOf(chapter("/a/3", 3f), chapter("/a/2", 2f), chapter("/a/1", 1f)))
        assertEquals(listOf("/a/3"), db.pendingNews().single { it.manga.id == m.id }.chapters.map { it.url })
        assertTrue("o progresso continua", db.getChapter(c1.id)!!.read)
        db.clearNews(m.id)
        assertTrue(db.pendingNews().none { it.manga.id == m.id })
    }

    @Test fun `banco aguenta varias escritas ao mesmo tempo`() = runBlocking {
        val ids = (1..30).map { i -> async { title("/p$i").also { db.syncChapters(it.id, (1..20).map { n -> chapter("/p$i/$n", n.toFloat()) }) }.id } }.awaitAll()
        assertEquals(30, ids.toSet().size)
        ids.forEach { assertEquals(20, db.chapters(it).size) }
    }

    @Test fun `backup do pc volta inteiro e e o mesmo formato do celular`() = runBlocking {
        val m = title("/backup")
        db.setFavorite(m.id, true)
        db.syncChapters(m.id, listOf(chapter("/b/1", 1f)))
        db.markRead(db.chapters(m.id).map { it.id }, true)
        val f = File(Paths.data, "teste.mvbak")
        TestApp.app.backup.export(f)
        val data = f.inputStream().use { BackupCodec.read(it) }
        assertTrue(data.manga.any { it.url == "/backup" && it.chapters.single().read })
        db.setFavorite(m.id, false)
        val r = TestApp.app.backup.restore(f)
        assertTrue(r.titles >= 1)
        assertTrue(db.getManga(m.id)!!.favorite)
    }

    @Test fun `tira longa e lida em fatias na ordem certa`() = runBlocking {
        TestApp.app
        val img = BufferedImage(100, 3000, BufferedImage.TYPE_INT_RGB)
        img.createGraphics().apply { color = Color.RED; fillRect(0, 0, 100, 1024); color = Color.BLUE; fillRect(0, 1024, 100, 1976); dispose() }
        val f = File(Paths.data, "tira.png").also { ImageIO.write(img, "png", it) }
        val tall = probePage(TestApp.app, f) as PageLayout.Tall
        assertEquals(3000, (0 until tall.slices).sumOf { tall.sliceRect(it).height() })
        val first = tall.decode(0, 100)!!.toPixelMap()
        val second = tall.decode(1, 100)!!.toPixelMap()
        assertTrue(first[50, 10].red > .9f && first[50, 10].blue < .1f)
        assertTrue(second[50, 10].blue > .9f && second[50, 10].red < .1f)
        ImageIO.write(BufferedImage(100, 150, BufferedImage.TYPE_INT_RGB), "png", f)
        assertEquals(PageLayout.Normal, probePage(TestApp.app, f))
    }

    @Test fun `cookies continuam depois de fechar o app`() {
        val f = File.createTempFile("cookies", ".json").also { it.delete() }
        val site = URI("https://site.exemplo/")
        PersistentCookieStore(f).apply {
            add(site, HttpCookie("cf_clearance", "abc").apply { domain = ".site.exemplo"; path = "/"; maxAge = 3600; secure = true; version = 0 })
            add(site, HttpCookie("sessao", "x").apply { path = "/"; version = 0 })
        }
        val again = PersistentCookieStore(f).get(URI("https://www.site.exemplo/obra"))
        assertEquals(listOf("cf_clearance"), again.map { it.name })
        f.delete()
    }

    @Test fun `atualizacao so olha as releases do pc`() {
        fun rel(tag: String, file: String, digest: String?) = """{"tag_name":"$tag","body":"n","html_url":"h","assets":[{"name":"$file","browser_download_url":"https://x/$file","size":5${digest?.let { ",\"digest\":\"$it\"" } ?: ""}}]}"""
        val json = "[" + listOf(
            rel("mobile-v9.0.0", "MangaVerse-9.0.0.apk", "sha256:aa"), rel("desktop-v1.0.9", "MangaVerse-1.0.9.exe", "sha256:bb"),
            rel("desktop-v1.0.10", "MangaVerse-1.0.10.exe", "sha256:cc"), rel("desktop-v3.0.0", "sem-hash.exe", null),
        ).joinToString(",") + "]"
        val r = AppUpdater.parse(json)
        assertNotNull(r)
        assertEquals("1.0.10", r!!.version)
        assertEquals("cc", r.sha256)
        assertNull(AppUpdater.parse("[]"))
    }
}
