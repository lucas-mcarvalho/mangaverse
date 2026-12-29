package com.mangaverse.desktop.ui

import com.mangaverse.mobile.ui.Nav
import java.awt.EventQueue
import java.awt.Image
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.TrayIcon
import kotlinx.coroutines.flow.MutableStateFlow

/** Ícone perto do relógio: por ele saem os avisos do Windows e o app volta à tela. */
object Tray {
    private var icon: TrayIcon? = null
    private var onClick: ((Nav) -> Unit)? = null

    /** O que fazer quando a janela voltar (abrir o título do aviso). */
    val pending = MutableStateFlow<((Nav) -> Unit)?>(null)

    fun install(image: Image, show: () -> Unit, quit: () -> Unit) {
        if (icon != null || !SystemTray.isSupported()) return
        val menu = PopupMenu().apply {
            add(MenuItem("Abrir o MangaVerse").apply { addActionListener { show() } })
            add(MenuItem("Sair").apply { addActionListener { quit() } })
        }
        val i = TrayIcon(image, "MangaVerse", menu).apply { isImageAutoSize = true }
        // o Windows usa o mesmo evento para o clique no aviso e o clique duplo no ícone
        i.addActionListener { onClick?.let { pending.value = it; onClick = null }; show() }
        runCatching { SystemTray.getSystemTray().add(i); icon = i }
    }

    fun remove() { icon?.let { SystemTray.getSystemTray().remove(it) }; icon = null }

    /** `false` se não deu para mostrar. */
    fun notify(title: String, text: String, click: (Nav) -> Unit): Boolean {
        val i = icon ?: return false
        EventQueue.invokeLater { onClick = click; i.displayMessage(title, text, TrayIcon.MessageType.NONE) }
        return true
    }
}
