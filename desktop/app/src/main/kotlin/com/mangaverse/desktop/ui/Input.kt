package com.mangaverse.desktop.ui

import com.sun.jna.ptr.IntByReference
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.pointerInput
import com.mangaverse.mobile.reader.ZoomState
import com.sun.jna.Native
import com.sun.jna.win32.StdCallLibrary
import kotlinx.coroutines.delay

/** Estado da janela que as telas precisam conhecer. */
object WindowControl {
    var fullscreen by mutableStateOf(false)
    /** Teclas do leitor aberto; devolve `true` se usou a tecla. */
    var readerKeys: ((KeyEvent) -> Boolean)? = null
}

/** Teclado no leitor. */
@Composable
fun ReaderKeys(
    vertical: Boolean, rtl: Boolean, forward: () -> Unit, backward: () -> Unit, scroll: (Float) -> Unit, first: () -> Unit, last: () -> Unit,
    nextChapter: () -> Unit, prevChapter: () -> Unit, toggleControls: () -> Unit, toggleGuided: () -> Unit, zoom: ZoomState, enabled: Boolean,
) {
    val handler by rememberUpdatedState { e: KeyEvent ->
        if (!enabled || e.type != KeyEventType.KeyDown || e.isAltPressed || e.isMetaPressed) return@rememberUpdatedState false
        when {
            // num mangá lido da direita para a esquerda, "para a frente" é a seta da esquerda
            e.isCtrlPressed -> when (e.key) {
                Key.DirectionRight -> if (rtl) prevChapter() else nextChapter()
                Key.DirectionLeft -> if (rtl) nextChapter() else prevChapter()
                Key.Zero, Key.NumPad0 -> zoom.reset()
                Key.Equals, Key.Plus, Key.NumPadAdd -> zoom.step(1.25f)
                Key.Minus, Key.NumPadSubtract -> zoom.step(.8f)
                else -> return@rememberUpdatedState false
            }
            else -> when (e.key) {
                Key.DirectionRight -> if (rtl) backward() else forward()
                Key.DirectionLeft -> if (rtl) forward() else backward()
                Key.DirectionDown -> if (vertical) scroll(.25f) else forward()
                Key.DirectionUp -> if (vertical) scroll(-.25f) else backward()
                Key.PageDown -> forward()
                Key.PageUp -> backward()
                Key.Spacebar -> if (e.isShiftPressed) backward() else forward()
                Key.MoveHome -> first()
                Key.MoveEnd -> last()
                Key.O -> toggleControls()
                Key.Q -> toggleGuided()
                else -> return@rememberUpdatedState false
            }
        }
        true
    }
    DisposableEffect(Unit) {
        val mine: (KeyEvent) -> Boolean = { handler(it) }
        WindowControl.readerKeys = mine
        onDispose { if (WindowControl.readerKeys === mine) WindowControl.readerKeys = null }
    }
}

private fun ZoomState.step(factor: Float, at: Offset = Offset(size.width / 2f, size.height / 2f)) { transform(factor, Offset.Zero, at) }

/** Roda do mouse no leitor: com Ctrl dá zoom no ponto; nos modos de página, vira a página (na rolagem contínua, rola). */
fun readerWheel(vertical: Boolean, zoom: ZoomState, forward: () -> Unit, backward: () -> Unit): Modifier = Modifier.pointerInput(vertical, zoom) {
    var lastFlip = 0L
    awaitEachGesture {
        val e = awaitPointerEvent(PointerEventPass.Initial)
        if (e.type != PointerEventType.Scroll) return@awaitEachGesture
        val c = e.changes.firstOrNull() ?: return@awaitEachGesture
        val dy = c.scrollDelta.y + c.scrollDelta.x
        if (dy == 0f) return@awaitEachGesture
        when {
            e.keyboardModifiers.isCtrlPressed -> zoom.step(if (dy < 0) 1.15f else 1 / 1.15f, c.position)
            vertical -> return@awaitEachGesture
            zoom.zoomed -> zoom.transform(1f, Offset(0f, -dy * 90f), Offset(size.width / 2f, size.height / 2f))
            else -> {
                // um giro da roda manda vários eventos: vira uma página por vez
                val now = c.uptimeMillis
                if (now - lastFlip > 260) { lastFlip = now; if (dy > 0) forward() else backward() }
            }
        }
        e.changes.forEach { it.consume() }
    }
}

private interface Kernel32 : StdCallLibrary {
    fun SetThreadExecutionState(flags: Int): Int
}

private val kernel32: Kernel32? by lazy { runCatching { Native.load("kernel32", Kernel32::class.java) }.getOrNull() }

private interface User32 : StdCallLibrary {
    fun SystemParametersInfoW(action: Int, param: Int, value: IntByReference, flags: Int): Boolean
}

private val user32: User32? by lazy { runCatching { Native.load("user32", User32::class.java) }.getOrNull() }

/** Configurações do Windows → Acessibilidade → Efeitos visuais → Efeitos de animação desligado. */
fun animationsOff(): Boolean {
    val on = IntByReference(1)
    val asked = runCatching { user32?.SystemParametersInfoW(0x1042, 0, on, 0) }.getOrNull() // SPI_GETCLIENTAREAANIMATION
    return asked == true && on.value == 0
}

private interface WinInet : StdCallLibrary {
    fun InternetGetConnectedState(flags: IntByReference, reserved: Int): Boolean
}

/** O Windows não tem nenhuma conexão (não faz pedido nenhum para descobrir). */
fun offline(): Boolean {
    val windows = runCatching { !Native.load("wininet", WinInet::class.java).InternetGetConnectedState(IntByReference(), 0) }.getOrNull()
    return windows ?: runCatching { java.net.NetworkInterface.getNetworkInterfaces().asSequence().none { it.isUp && !it.isLoopback } }.getOrDefault(false)
}

/** Impede a tela de apagar enquanto a pessoa lê. */
@Composable
fun KeepScreenOn(on: Boolean) {
    LaunchedEffect(on) {
        // sem o modo contínuo, cada chamada só zera o relógio de inatividade do Windows: ao sair do leitor nada fica preso
        while (on) { kernel32?.SetThreadExecutionState(0x2 or 0x1); delay(45_000) }
    }
}
