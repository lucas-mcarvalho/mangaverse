package com.mangaverse.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import kotlinx.coroutines.delay

private interface Dwm : StdCallLibrary {
    fun DwmSetWindowAttribute(window: Pointer, attribute: Int, value: IntByReference, size: Int): Int
}

private val dwm: Dwm? by lazy { runCatching { Native.load("dwmapi", Dwm::class.java) }.getOrNull() }

private const val DARK_MODE = 20     // Windows 10 (2004) em diante: barra e botões no modo escuro
private const val CAPTION_COLOR = 35 // Windows 11: a cor exata da barra
private const val TEXT_COLOR = 36

/** Cor no formato do Windows (0x00BBGGRR). */
internal fun colorRef(c: Color): Int = c.toArgb().let { (it and 0xFF shl 16) or (it and 0xFF00) or (it shr 16 and 0xFF) }

/** Pinta a barra de título do Windows com o fundo do app; sem isso ela segue o tema claro do sistema. */
@Composable
fun TitleBarColor(window: ComposeWindow, background: Color, text: Color) {
    LaunchedEffect(window, background, text) {
        val d = dwm ?: return@LaunchedEffect
        // a janela do Windows só existe depois que ela é mostrada
        while (!window.isDisplayable) delay(16)
        val handle = Pointer(window.windowHandle)
        fun set(attribute: Int, value: Int) = d.DwmSetWindowAttribute(handle, attribute, IntByReference(value), Int.SIZE_BYTES)
        set(DARK_MODE, 1)
        set(CAPTION_COLOR, colorRef(background))
        set(TEXT_COLOR, colorRef(text))
    }
}
