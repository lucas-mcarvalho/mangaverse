package com.mangaverse.desktop

import com.mangaverse.mobile.ui.MotionHost
import com.mangaverse.mobile.ui.Motion
import com.mangaverse.desktop.ui.animationsOff
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.activity.compose.BackStack
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import androidx.navigation.compose.rememberNavController
import com.mangaverse.desktop.compat.Compat
import com.mangaverse.desktop.ui.DesktopNavHost
import com.mangaverse.desktop.ui.SideBar
import com.mangaverse.desktop.ui.Tray
import com.mangaverse.desktop.ui.WindowControl
import com.mangaverse.desktop.ui.currentRoute
import com.mangaverse.desktop.web.Browser
import com.mangaverse.mobile.App
import com.mangaverse.mobile.ui.LocalNav
import com.mangaverse.mobile.ui.MangaTheme
import com.mangaverse.mobile.ui.Nav
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.skia.Image
import xyz.nulldev.androidcompat.AndroidCompat
import java.awt.AWTEvent
import java.awt.Dimension
import java.awt.Toolkit
import java.awt.event.AWTEventListener
import java.awt.event.MouseEvent
import java.io.File
import java.util.Properties
import javax.swing.JOptionPane
import kotlin.system.exitProcess

/** Prepara as pastas, o ambiente das extensões e o app, sem janela (usado também pelos testes). */
fun startApp(home: File): App {
    Paths.wipeIfAsked(home)
    Compat.start(home, Browser.userAgent)
    val app = App(home)
    AndroidCompat().startApp(app)
    return app
}

private var windowShown by mutableStateOf(true)
private var toFront by mutableStateOf(0)

/** Sem console no Windows: o que o app e as extensões escrevem vai para `logs/mangaverse.log` (e o da vez anterior fica guardado). */
private fun logToFile(home: File) {
    val log = File(home, "logs/mangaverse.log").apply { parentFile.mkdirs() }
    val old = File(log.parentFile, "mangaverse-anterior.log")
    runCatching { old.delete(); log.renameTo(old) }
    val out = java.io.PrintStream(log.outputStream().buffered(4096), true, Charsets.UTF_8)
    System.setOut(out)
    System.setErr(out)
}

fun main() {
    val home = Paths.data
    System.setProperty("skiko.data.path", File(home, "skiko").absolutePath)
    val instance = SingleInstance(home)
    if (!instance.acquire { windowShown = true; toFront++ }) return
    Restart.instance = instance
    if (System.console() == null) logToFile(home)
    val app = try {
        startApp(home)
    } catch (e: Throwable) {
        e.printStackTrace()
        JOptionPane.showMessageDialog(null, "O MangaVerse não conseguiu abrir.\n\n${e.message ?: e.javaClass.simpleName}", "MangaVerse", JOptionPane.ERROR_MESSAGE)
        exitProcess(1)
    }

    val iconBytes = App::class.java.getResourceAsStream("/icon.png")!!.use { it.readBytes() }
    val icon = BitmapPainter(Image.makeFromEncoded(iconBytes).toComposeImageBitmap())
    val saved = SavedWindow(File(home, "janela.properties"))

    fun quit() {
        saved.write()
        Tray.remove()
        Browser.quit()
        // a cópia em Documentos é pequena; se travar (pasta na nuvem), não segura o fechamento
        runBlocking { withTimeoutOrNull(8_000) { app.backup.autoSave() } }
        exitProcess(0)
    }

    // as imagens e as telas dependem dele; se faltar, melhor saber pelo registro
    runCatching { Dispatchers.Main.immediate.isDispatchNeeded(kotlin.coroutines.EmptyCoroutineContext) }.onFailure { it.printStackTrace() }
    println("MangaVerse ${com.mangaverse.mobile.BuildConfig.VERSION_NAME} aberto; navegador para os sites: ${Browser.name}")

    Tray.install(Toolkit.getDefaultToolkit().createImage(iconBytes), show = { windowShown = true; toFront++ }, quit = ::quit)
    app.startBackground()

    application(exitProcessOnExit = false) {
        val state = saved.state
        LaunchedEffect(Unit) {
            // F11 e o botão do leitor pedem; a janela obedece e volta ao que era
            var before = WindowPlacement.Floating
            snapshotFlow { WindowControl.fullscreen }.collect { full ->
                if (full) { before = state.placement; state.placement = WindowPlacement.Fullscreen }
                else if (state.placement == WindowPlacement.Fullscreen) state.placement = if (before == WindowPlacement.Fullscreen) WindowPlacement.Floating else before
            }
        }
        var navRef by remember { mutableStateOf<Nav?>(null) }
        fun back() {
            if (WindowControl.fullscreen) WindowControl.fullscreen = false
            else if (!BackStack.handle()) navRef?.let { if (it.controller.previousBackStackEntry != null) it.back() }
        }
        Window(
            onCloseRequest = { if (app.notifications.settings.value.tray) { saved.write(); windowShown = false } else quit() },
            state = state, visible = windowShown, title = "MangaVerse", icon = icon,
            onKeyEvent = { e ->
                if (e.type != KeyEventType.KeyDown) return@Window false
                when {
                    e.key == Key.F11 -> { WindowControl.fullscreen = !WindowControl.fullscreen; true }
                    e.key == Key.Escape || e.key == Key.Back || (e.isAltPressed && e.key == Key.DirectionLeft) -> { back(); true }
                    else -> WindowControl.readerKeys?.invoke(e) ?: false
                }
            },
        ) {
            LaunchedEffect(Unit) {
                window.minimumSize = Dimension(720, 520)
                // botão lateral "voltar" do mouse
                Toolkit.getDefaultToolkit().addAWTEventListener(
                    AWTEventListener { ev -> if (ev is MouseEvent && ev.id == MouseEvent.MOUSE_PRESSED && ev.button == 4) back() }, AWTEvent.MOUSE_EVENT_MASK,
                )
            }
            LaunchedEffect(toFront) { if (toFront > 0) { state.isMinimized = false; window.toFront(); window.requestFocus() } }
            // a opção do Windows pode mudar com o app aberto: confere ao voltar para a janela
            val focused = LocalWindowInfo.current.isWindowFocused
            LaunchedEffect(focused) { Motion.reduced = animationsOff() }
            AppContent(app) { navRef = it }
        }
    }
}

/** Tudo o que aparece dentro da janela (separado para os testes desenharem sem abrir uma). */
@Composable
fun AppContent(app: App, onNav: (Nav) -> Unit) {
    CompositionLocalProvider(LocalContext provides app) {
        MangaTheme {
            val controller = rememberNavController()
            val nav = remember(controller) { Nav(controller).also(onNav) }
            CompositionLocalProvider(LocalNav provides nav) {
                val route = currentRoute(controller)
                val immersive = route == null || route.startsWith("read/") || route == "guide"
                LaunchedEffect(immersive) { if (!immersive) WindowControl.fullscreen = false }
                MotionHost(nav) {
                    Row(Modifier.fillMaxSize()) {
                        if (!immersive) SideBar(controller)
                        DesktopNavHost(controller, Modifier.weight(1f).fillMaxHeight())
                    }
                }
                val open by Tray.pending.collectAsState()
                LaunchedEffect(open) { open?.let { Tray.pending.value = null; it(nav) } }
            }
        }
    }
}

/** Tamanho e posição da janela, guardados entre uma abertura e outra. */
private class SavedWindow(private val file: File) {
    val state: WindowState = Properties().let { p ->
        runCatching { file.inputStream().use(p::load) }
        val screen = Toolkit.getDefaultToolkit().screenSize
        val w = p.getProperty("w")?.toFloatOrNull() ?: 1280f
        val h = p.getProperty("h")?.toFloatOrNull() ?: 840f
        val x = p.getProperty("x")?.toFloatOrNull()
        val y = p.getProperty("y")?.toFloatOrNull()
        // a posição só vale se ainda cair na tela (o monitor pode ter mudado)
        val ok = x != null && y != null && x > -50 && y > -10 && x < screen.width - 200 && y < screen.height - 120
        WindowState(
            placement = if (p.getProperty("max") == "true") WindowPlacement.Maximized else WindowPlacement.Floating,
            position = if (ok) WindowPosition(x!!.dp, y!!.dp) else WindowPosition(Alignment.Center),
            size = DpSize(w.coerceIn(720f, 4000f).dp, h.coerceIn(520f, 3000f).dp),
        )
    }

    fun write() {
        val p = Properties()
        p["max"] = "${state.placement == WindowPlacement.Maximized}"
        if (state.placement == WindowPlacement.Floating) {
            p["w"] = "${state.size.width.value}"; p["h"] = "${state.size.height.value}"
            if (state.position.isSpecified) { p["x"] = "${state.position.x.value}"; p["y"] = "${state.position.y.value}" }
        }
        runCatching { file.outputStream().use { p.store(it, null) } }
    }
}
