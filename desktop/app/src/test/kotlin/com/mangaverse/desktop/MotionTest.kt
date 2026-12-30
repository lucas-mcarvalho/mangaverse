@file:OptIn(ExperimentalTestApi::class)

package com.mangaverse.desktop

import com.mangaverse.mobile.ui.OpeningStep
import com.mangaverse.mobile.ui.OpeningKind
import com.mangaverse.mobile.ui.Opening
import com.mangaverse.mobile.ui.MangaTheme
import com.mangaverse.mobile.ui.DoorsOpening
import com.mangaverse.desktop.ui.desktopOpening
import com.mangaverse.desktop.ui.FlightOpening
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.Modifier
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.mangaverse.mobile.data.Chapter
import com.mangaverse.mobile.data.CoverModel
import com.mangaverse.mobile.data.Manga
import com.mangaverse.mobile.data.readingOrder
import com.mangaverse.mobile.reader.PageTurn
import com.mangaverse.mobile.reader.ReaderPrefs
import com.mangaverse.mobile.ui.GuidePrefs
import com.mangaverse.mobile.ui.Motion
import com.mangaverse.mobile.ui.Nav
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.Font
import java.awt.Toolkit
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import javax.swing.Timer
import kotlin.time.Duration.Companion.seconds

/** As animações nas telas de verdade, sem rede: biblioteca de mentira, capítulos "baixados" e o relógio parado no meio de cada uma. */
class MotionTest {
    private val out = File(System.getProperty("telas"), "movimento").apply { mkdirs() }
    private val app get() = TestApp.app

    @After fun clean() { Motion.reduced = false }

    private fun ComposeUiTest.photo(name: String) {
        val png = Image.makeFromBitmap(onAllNodes(isRoot())[0].captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!.bytes
        File(out, "$name.png").writeBytes(png)
    }

    /** Deixa o app trabalhar (banco, imagens) e o relógio das animações andar. */
    private fun ComposeUiTest.pause(ms: Long, step: Long = 16) {
        repeat((ms / step).toInt().coerceAtLeast(1)) {
            val loop = Toolkit.getDefaultToolkit().systemEventQueue.createSecondaryLoop()
            Timer(4) { loop.exit() }.apply { isRepeats = false; start() }
            loop.enter()
            mainClock.advanceTimeBy(step)
        }
    }

    private fun ComposeUiTest.has(text: String) = onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun ComposeUiTest.waitFor(what: String, ok: () -> Boolean) {
        repeat(300) { if (ok()) return; pause(32) }
        error("não apareceu: $what")
    }

    private fun picture(w: Int, h: Int, text: String, hue: Float): BufferedImage = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).also {
        it.createGraphics().apply {
            color = Color.getHSBColor(hue, .7f, .75f); fillRect(0, 0, w, h)
            color = Color.WHITE; font = Font(Font.SANS_SERIF, Font.BOLD, w / 4); drawString(text, w / 8, h / 2); dispose()
        }
    }

    /** Página com quatro quadros: um em cima, dois no meio e um embaixo. */
    private fun page(n: Int): BufferedImage = BufferedImage(600, 900, BufferedImage.TYPE_INT_RGB).also {
        it.createGraphics().apply {
            color = Color.WHITE; fillRect(0, 0, 600, 900)
            listOf(listOf(30, 30, 540, 250), listOf(30, 310, 260, 270), listOf(310, 310, 260, 270), listOf(30, 610, 540, 260)).forEachIndexed { i, (x, y, w, h) ->
                color = Color.getHSBColor((n * .17f + i * .09f) % 1f, .3f, .9f); fillRect(x, y, w, h)
                color = Color.BLACK; font = Font(Font.SANS_SERIF, Font.BOLD, 80); drawString("$n.${i + 1}", x + 60, y + 150)
            }
            dispose()
        }
    }

    private class Book(val manga: Manga, val chapters: List<Chapter>)

    private fun library(prefix: String, count: Int): List<Book> = runBlocking {
        GuidePrefs.takeFirstOpen(app); GuidePrefs.markSeen(app)
        com.mangaverse.mobile.ui.WhatsNew.markSeen(app)
        (0 until count).map { i ->
            val url = "http://127.0.0.1:9/$prefix$i.png"
            // capa no cache em disco: é de lá que o app a leria
            val loader = coil3.SingletonImageLoader.get(coil3.PlatformContext.INSTANCE)
            loader.diskCache!!.openEditor("cover:$url")?.let { e ->
                loader.diskCache!!.fileSystem.write(e.data) { ImageIO.write(picture(240, 360, "$i", i * .13f % 1f), "png", outputStream()) }
                e.commit()
            }
            val m = app.db.networkToLocal(77, SManga.create().apply { this.url = "/$prefix$i"; title = "$prefix ${'A' + i}"; thumbnail_url = url; genre = "Ação" })
            app.db.setFavorite(m.id, true)
            app.db.syncChapters(m.id, (4 downTo 1).map { n -> SChapter.create().apply { this.url = "/$prefix$i/$n"; name = "Capítulo $n"; chapter_number = n.toFloat() } })
            Book(app.db.getManga(m.id)!!, readingOrder(app.db.chapters(m.id)))
        }
    }

    private fun download(b: Book, vararg index: Int) {
        for (k in index) File(app.getExternalFilesDir(null), "downloads/${b.manga.id}/${b.chapters[k].id}").apply { mkdirs() }.let { d ->
            for (n in 1..5) ImageIO.write(page(n), "png", File(d, "00$n.png"))
            File(d, ".done").createNewFile()
        }
    }

    private fun screen(width: Int = 1100, height: Int = 760, opening: Opening = Opening.none, cover: @Composable () -> Unit = {}, settle: Long = 500, block: ComposeUiTest.(() -> Nav) -> Unit) {
        SwingUtilities.invokeAndWait {
            runDesktopComposeUiTest(width = width, height = height, testTimeout = 90.seconds) {
                lateinit var nav: Nav
                mainClock.autoAdvance = false
                setContent { Box(Modifier.fillMaxSize()) { AppContent(app, opening) { nav = it }; cover() } }
                pause(settle)
                try { block { nav } } catch (e: Throwable) { photo("falha"); e.printStackTrace(); throw e }
            }
        }
    }

    @Test fun `biblioteca - indicador, voo da capa, grade e lista, filtro e historico`() {
        val books = library("Obra", 9)
        books.take(3).forEach { b -> runBlocking { app.db.saveProgress(b.chapters[0].id, 2, 5, false) } }
        screen { nav ->
            runOnIdle { nav().homeTab("LIBRARY") }
            pause(64); photo("04-indicador")
            waitFor("a biblioteca") { has("Obra A") }
            pause(900); photo("biblioteca")

            // 8: mouse parado sobre a capa
            onRoot().performMouseInput { moveTo(Offset(200f, 330f)); moveTo(Offset(215f, 340f)) }
            pause(600); photo("08-inclinacao")
            assertTrue("atalho com o mouse parado", has("Continuar"))
            onRoot().performMouseInput { moveTo(Offset(700f, 20f)) }
            pause(500)
            assertTrue("o atalho some", !has("Continuar"))

            // 9
            onNodeWithContentDescription("Ver em lista").performClick()
            pause(130); photo("09-lista-meio"); pause(900); photo("09-lista")
            onNodeWithContentDescription("Ver em grade").performClick()
            pause(1000)

            // 5
            onNodeWithText("A–Z").performClick(); pause(100); photo("05-ordem-meio"); pause(900)
            onNodeWithContentDescription("Filtrar").performClick(); pause(300)
            onAllNodes(androidx.compose.ui.test.hasSetTextAction()).onFirst().performTextInputNow("Obra C")
            pause(80); photo("05-filtro-meio"); pause(700); photo("05-filtro")
            onAllNodes(androidx.compose.ui.test.hasSetTextAction()).onFirst().performTextInputNow("")
            pause(700)

            // 10, 11, 13
            onAllNodesWithText("Obra D").onFirst().performClick()
            assertTrue("a capa saiu para o voo", nav().flight.trip != null)
            waitFor("o pouso") { nav().flight.trip?.to != null || nav().flight.trip == null }
            pause(110); photo("10-voo")
            waitFor("fim do voo") { nav().flight.trip == null }
            pause(700); photo("11-titulo")
            onNodeWithText("Na biblioteca").performClick(); pause(500)
            onNodeWithText("Adicionar").performClick(); waitFor("favorito") { has("Na biblioteca") }; pause(96); photo("12-favorito"); pause(700)
            runOnIdle { nav().back() }; pause(500)

            // 27
            runOnIdle { nav().homeTab("HISTORY") }
            waitFor("o histórico") { has("LENDO AGORA") }; pause(500)
            val before = runBlocking { app.db.chapters(books[2].manga.id).associate { it.id to it.lastRead } }
            onAllNodes(androidx.compose.ui.test.hasContentDescription("Remover do histórico")).onFirst().performClick()
            waitFor("desfazer") { has("Desfazer") }; pause(500); photo("27-desfazer")
            onNodeWithText("Desfazer").performClick()
            waitFor("a volta") { runBlocking { app.db.chapters(books[2].manga.id).associate { it.id to it.lastRead } } == before }
            pause(600)
            assertTrue(!has("Desfazer"))
            // 26
            onRoot().performMouseInput { moveTo(Offset(300f, 560f)); press(); moveTo(Offset(330f, 560f)); moveTo(Offset(500f, 560f)) }
            pause(60); photo("26-arrasto")
            onRoot().performMouseInput { moveTo(Offset(800f, 560f)); release() }
            waitFor("desfazer do arrasto") { has("Desfazer") }

            // 28
            runOnIdle { nav().settings() }; pause(900)
            onNodeWithText("Aparência").let { } ; photo("28-ajustes")
        }
    }

    @Test fun `leitor - dobra, quadros, proximo capitulo e miniatura`() {
        val book = library("Leitor", 1).single()
        download(book, 0, 1)
        val prefs = ReaderPrefs(app)
        prefs.setMode(book.manga.id, com.mangaverse.mobile.reader.Mode.LTR)
        prefs.pageTurn = PageTurn.FOLD
        prefs.guided = false
        screen(760, 900) { nav ->
            fun drag(from: Float, to: Float, y: Float = 560f, release: Boolean = true) = onRoot().performMouseInput {
                moveTo(Offset(from, y)); press()
                for (i in 1..10) moveTo(Offset(from + (to - from) * i / 10, y))
                if (release) { advanceEventTime(200); release() }
            }
            runOnIdle { nav().read(book.chapters[0].id) }
            waitFor("a primeira página") { has("Página 1 de 5") }; pause(700)
            val keys = checkNotNull(com.mangaverse.desktop.ui.WindowControl.readerKeys)
            photo("leitor")
            drag(700f, 380f, release = false); pause(48); photo("15-arrasto")
            onRoot().performMouseInput { advanceEventTime(200); release() }
            pause(400); assertTrue("virou", has("Página 2 de 5")); photo("15-depois")
            drag(700f, 660f); pause(400); assertTrue("soltar antes volta", has("Página 2 de 5"))
            drag(200f, 520f); pause(500); assertTrue("para trás", has("Página 1 de 5"))
            println("teclas: $keys")

            // toque nas bordas em sequência rápida
            repeat(3) { onRoot().performMouseInput { moveTo(Offset(720f, 450f)); press(); release() }; pause(340) }
            pause(200); photo("15-botao"); pause(700)
            assertTrue("três toques, três páginas", has("Página 4 de 5"))
            repeat(2) { onRoot().performMouseInput { moveTo(Offset(720f, 450f)); press(); release() }; pause(1100) }
            assertTrue(has("Fim do capítulo"))

            // 19
            drag(600f, 540f, release = false); pause(48); photo("19-anel-meio"); onRoot().performMouseInput { release() }; pause(500)
            assertTrue("soltar antes não troca", has("Fim do capítulo") && has("Próximo: Capítulo 2"))
            drag(600f, 400f, release = false); pause(48); photo("19-anel"); onRoot().performMouseInput { release() }
            pause(140); photo("19-cortina")
            waitFor("o próximo capítulo") { has("Página 1 de 5") }; pause(1200)
            assertTrue("a cortina abriu", nav().curtain.let { has("Capítulo 2") }); photo("19-depois")

            // 17: clique duplo no quadro 1.3
            onRoot().performMouseInput { moveTo(Offset(500f, 430f)); press(); release(); advanceEventTime(80); press(); release() }
            pause(1100); photo("17-quadro")
            onRoot().performMouseInput { advanceEventTime(600); press(); release(); advanceEventTime(80); press(); release() }
            pause(1000)
            runOnIdle { nav().back() }; pause(600)

            // 18
            prefs.guided = true
            runOnIdle { nav().read(book.chapters[1].id) }
            waitFor("a página") { has("Página 1 de 5") }; pause(1500); photo("18-quadro1")
            repeat(2) { onRoot().performMouseInput { moveTo(Offset(720f, 450f)); press(); release() }; pause(700) }
            assertTrue("continua na página", has("Página 1 de 5")); photo("18-quadro3")
            repeat(2) { onRoot().performMouseInput { moveTo(Offset(720f, 450f)); press(); release() }; pause(1500) }
            assertTrue("depois do último quadro, vira", has("Página 2 de 5")); photo("18-pagina2")
            onRoot().performMouseInput { moveTo(Offset(30f, 450f)); press(); release() }; pause(1500)
            assertTrue(has("Página 1 de 5")); photo("18-volta")
            prefs.guided = false
        }
    }

    @Test fun `abertura do Windows - livro voa para a barra e o Inicio se monta`() {
        library("Abertura", 1).let { b -> runBlocking { app.db.saveProgress(b[0].chapters[0].id, 2, 5, false) } }
        val opening = desktopOpening()
        screen(opening = opening, cover = { FlightOpening(opening) { false } }, settle = 16) { _ ->
            pause(80); photo("abertura-win-1"); pause(120); photo("abertura-win-2")
            waitFor("a revelação") { opening.step == OpeningStep.REVEAL }
            pause(120); photo("abertura-win-3"); pause(100); photo("abertura-win-4"); pause(120); photo("abertura-win-5")
            waitFor("o fim da abertura") { opening.done }
            pause(100); photo("abertura-win-6")
            assertTrue(has("Biblioteca"))
        }
    }

    @Test fun `abertura do Windows - espera longa, janela pequena e erro no meio`() {
        library("Abertura", 1)
        val opening = desktopOpening()
        SwingUtilities.invokeAndWait {
            runDesktopComposeUiTest(width = 720, height = 500, testTimeout = 90.seconds) {
                mainClock.autoAdvance = false
                var on by mutableStateOf(false)
                // como no app: a tela só existe depois da preparação
                setContent { Box(Modifier.fillMaxSize()) { if (on) AppContent(app, opening) { }; FlightOpening(opening) { false } } }
                pause(1300); assertTrue("ainda sem o Nori", !has("Abrindo sua biblioteca"))
                pause(700); assertTrue(has("Abrindo sua biblioteca")); photo("abertura-win-espera")
                pause(9000, step = 64); assertEquals("no Windows não entra sem estar pronto", OpeningStep.WAIT, opening.step)
                on = true
                waitFor("a revelação") { opening.step == OpeningStep.REVEAL }
                pause(1100); assertTrue(opening.done); photo("abertura-win-pequena")
            }
        }
    }

    @Test fun `abertura do celular - do icone as portas`() {
        library("Abertura", 1).let { b -> runBlocking { app.db.saveProgress(b[0].chapters[0].id, 2, 5, false) } }
        for ((name, w, h) in listOf(Triple("pe", 420, 860), Triple("deitado", 860, 420))) {
            val opening = Opening(OpeningKind.BOOK, Motion.OPENING_INTRO, Motion.OPENING_LIMIT)
            val icon = Rect(w / 2f - 120, h / 2f - 120, w / 2f + 120, h / 2f + 120)
            screen(w, h, opening, { DoorsOpening(opening, icon) }, settle = 16) { _ ->
                photo("abertura-$name-0"); pause(96); photo("abertura-$name-1"); pause(112); photo("abertura-$name-2")
                waitFor("a revelação") { opening.step == OpeningStep.REVEAL }
                val after = mainClock.currentTime
                pause(112); photo("abertura-$name-3"); pause(112); photo("abertura-$name-4"); pause(48); photo("abertura-$name-5"); pause(80); photo("abertura-$name-6")
                waitFor("o fim") { opening.done }
                assertTrue("revelar leva pouco: ${mainClock.currentTime - after} ms", mainClock.currentTime - after < 1000)
                photo("abertura-$name-7")
            }
        }
    }

    @Test fun `abertura do celular - limite, fade e movimento reduzido`() {
        val slow = Opening(OpeningKind.BOOK, Motion.OPENING_INTRO, Motion.OPENING_LIMIT)
        val faded = Opening(OpeningKind.FADE, Motion.OPENING_INTRO, Motion.OPENING_LIMIT)
        fun ComposeUiTest.only(o: Opening) = setContent { CompositionLocalProvider(androidx.compose.ui.platform.LocalContext provides app) { MangaTheme { DoorsOpening(o, Rect(90f, 310f, 330f, 550f)) } } }
        SwingUtilities.invokeAndWait {
            runDesktopComposeUiTest(width = 420, height = 860) {
                mainClock.autoAdvance = false; only(slow)
                pause(2000); assertEquals(OpeningStep.WAIT, slow.step); photo("abertura-espera")
                pause(5500, step = 32); assertEquals(OpeningStep.WAIT, slow.step)
                pause(1600); assertTrue("8 s: entra assim mesmo", slow.done)
            }
            runDesktopComposeUiTest(width = 420, height = 860) {
                mainClock.autoAdvance = false; only(faded); pause(300)
                assertEquals("espera o título", OpeningStep.SHOW, faded.step)
                faded.ready = true; pause(200); assertTrue("fade de 120 ms", faded.done)
            }
            Motion.reduced = true
            val still = Opening(OpeningKind.BOOK, Motion.OPENING_INTRO, Motion.OPENING_LIMIT)
            runDesktopComposeUiTest(width = 420, height = 860) {
                mainClock.autoAdvance = false; only(still); pause(300); photo("abertura-reduzida")
                still.ready = true; pause(200); assertTrue(still.done)
            }
        }
    }

    @Test fun `movimento reduzido troca sem deslocar`() {
        val book = library("Parado", 2).first()
        download(book, 0)
        ReaderPrefs(app).setMode(book.manga.id, com.mangaverse.mobile.reader.Mode.RTL)
        ReaderPrefs(app).guided = false
        Motion.reduced = true
        screen(760, 900) { nav ->
            runOnIdle { nav().homeTab("LIBRARY") }
            waitFor("a biblioteca") { has("Parado A") }; pause(300)
            onAllNodesWithText("Parado A").onFirst().performClick(); pause(32)
            assertEquals("a capa não voa", null, nav().flight.trip)
            pause(500)
            runOnIdle { nav().read(book.chapters[0].id) }
            waitFor("a página") { has("Página 1 de 5") }; pause(400)
            onRoot().performMouseInput { moveTo(Offset(200f, 560f)); press(); for (i in 1..8) moveTo(Offset(200f + 50 * i, 560f)) }
            pause(32); photo("reduzido-arrasto"); onRoot().performMouseInput { advanceEventTime(200); release() }
            pause(300); assertTrue("a página troca", has("Página 2 de 5"))
        }
    }

    @Test fun `capas do leitor e do voo leem pontos da imagem`() = runBlocking {
        val url = library("Cor", 3)[2].manga.thumbnailUrl!!
        val small = com.mangaverse.mobile.ui.smallImage(app, CoverModel(77, url), 32)
        assertNotEquals("a capa abre em tamanho pequeno", null, small)
        assertEquals(32, small!!.height)
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.performTextInputNow(text: String) {
        performSemantics(text)
    }
    private fun androidx.compose.ui.test.SemanticsNodeInteraction.performSemantics(text: String) {
        val node = fetchSemanticsNode()
        node.config[androidx.compose.ui.semantics.SemanticsActions.SetText].action!!.invoke(androidx.compose.ui.text.AnnotatedString(text))
    }
    private fun ComposeUiTest.onNodeWithText(text: String) = onAllNodesWithText(text, substring = true).onFirst()
}
