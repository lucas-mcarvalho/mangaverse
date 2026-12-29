@file:OptIn(ExperimentalTestApi::class)

package com.mangaverse.desktop

import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.mangaverse.mobile.data.readingOrder
import com.mangaverse.mobile.ui.Nav
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.Toolkit
import java.io.File
import javax.swing.SwingUtilities
import javax.swing.Timer
import kotlin.time.Duration.Companion.seconds

/** Usa o app como uma pessoa usaria, com fontes reais, e guarda uma foto de cada tela em `build/telas`. Só com `-Ponline=true`. */
class ScreensTest {
    private val out = File(System.getProperty("telas")).apply { mkdirs() }

    private fun ComposeUiTest.photo(name: String) {
        waitForIdle()
        val roots = onAllNodes(isRoot())
        // a última raiz é a janela de diálogo, quando há uma
        val n = roots.fetchSemanticsNodes().size
        val png = Image.makeFromBitmap(roots[0].captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!.bytes
        File(out, "$name.png").writeBytes(png)
        println("foto $name (raízes: $n)")
    }

    private fun ComposeUiTest.pause(ms: Long) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            // o teste ocupa a thread do Swing: aqui ela atende o que o app deixou na fila
            val loop = Toolkit.getDefaultToolkit().systemEventQueue.createSecondaryLoop()
            Timer(20) { loop.exit() }.apply { isRepeats = false; start() }
            loop.enter()
            waitForIdle()
        }
    }

    private fun ComposeUiTest.until(what: String, ms: Long, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!ok()) { check(System.currentTimeMillis() < end) { "não apareceu: $what" }; pause(100) }
    }

    private fun ComposeUiTest.waitText(text: String, ms: Long = 30_000) =
        until("texto “$text”", ms) { onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    @Test fun `da instalacao da fonte ate a leitura e o download`() {
        assumeTrue(System.getProperty("online") == "true")
        val app = TestApp.app
        val ext = app.extensions
        runBlocking {
            ext.refreshRepo()
            for (name in listOf("AcervoEremita", "Akaito Mangás", "MangaDex")) if (ext.installed.value.none { it.name == name }) ext.install(ext.available.value.first { it.name == name })
        }
        val source = ext.installed.value.first { it.name == "AcervoEremita" }.sources.first() as HttpSource
        val (manga, chapters) = runBlocking {
            val first = source.getPopularManga(1).mangas.first()
            val m = app.db.networkToLocal(source.id, first)
            com.mangaverse.mobile.data.refreshManga(app, m, true)
            app.db.setFavorite(m.id, true)
            app.db.getManga(m.id)!! to readingOrder(app.db.chapters(m.id))
        }
        // na mesma thread em que a interface roda no app
        SwingUtilities.invokeAndWait { runDesktopComposeUiTest(width = 1280, height = 840, testTimeout = 100.seconds) { try {
            lateinit var nav: Nav
            setContent { AppContent(app) { nav = it } }
            pause(1500); photo("01-boas-vindas")
            onNodeWithText("Começar do zero").performClick()
            pause(1500); photo("02-guia")
            runOnIdle { nav.back() }
            waitText("EM ALTA"); pause(1500); photo("03-inicio")
            onNodeWithText("Biblioteca").performClick(); pause(1500); photo("04-biblioteca")
            onAllNodesWithText(manga.title, substring = true).onFirst().performClick()
            waitText("capítulo"); pause(3000); photo("05-obra")

            runOnIdle { nav.read(chapters.first().id) }
            pause(6000); photo("06-leitor")
            val keys = checkNotNull(com.mangaverse.desktop.ui.WindowControl.readerKeys) { "o leitor não registrou o teclado" }
            println("teclas do leitor registradas: $keys")
            runOnIdle { nav.back() }
            pause(800)

            // capítulo já baixado (o download em si é testado em DownloadTest): abre do disco
            val d = File(app.getExternalFilesDir(null), "downloads/${manga.id}/${chapters[2].id}").apply { mkdirs() }
            for (i in 1..3) File(out, "05-obra.png").copyTo(File(d, "00$i.png"), overwrite = true)
            File(d, ".done").createNewFile()
            assertTrue(app.downloads.pages(manga.id, chapters[2].id)!!.size == 3)
            runOnIdle { nav.read(chapters[2].id) }
            pause(2500); photo("07-leitor-baixado")
            runOnIdle { nav.back() }

            for ((route, file) in listOf("HISTORY" to "08-historico", "BROWSE" to "09-explorar", "SEARCH" to "10-pesquisar")) {
                runOnIdle { nav.homeTab(route) }; pause(1500); photo(file)
            }
            runOnIdle { nav.extensions() }; pause(3000); photo("11-extensoes"); runOnIdle { nav.back() }
            runOnIdle { nav.settings() }; pause(1200); photo("12-ajustes"); runOnIdle { nav.back() }
            runOnIdle { nav.search("one piece") }; pause(6000); photo("13-resultado")
        } catch (e: Throwable) { e.printStackTrace(); throw e } // ao fechar, outro erro pode esconder este
        } }
    }
}
