package com.mangaverse.desktop

import java.io.File
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.channels.FileLock
import kotlin.concurrent.thread
import kotlin.system.exitProcess

object Paths {
    /** Tudo o que o MangaVerse cria na pasta de dados. */
    private val DATA = listOf("android-compat", "settings", "navegador", "cookies.json", "janela.properties")

    val data: File by lazy {
        System.getProperty("mangaverse.data")?.let(::File)
            ?: File(System.getenv("LOCALAPPDATA") ?: "${System.getProperty("user.home")}/.local/share", "MangaVerse")
    }

    /** Pasta Documentos de verdade (pode estar no OneDrive). */
    val documents: File by lazy { javax.swing.filechooser.FileSystemView.getFileSystemView().defaultDirectory }

    private fun wipeMark(dir: File) = File(dir, "apagar-na-proxima-abertura")

    fun askWipe(dir: File) { wipeMark(dir).writeText("") }

    /** A próxima abertura apaga tudo: nada guardado antes vale, nem o tamanho da janela. */
    fun wipeAsked(dir: File) = wipeMark(dir).isFile

    /** Pedido de "Apagar todos os dados" feito na execução anterior. */
    fun wipeIfAsked(dir: File) {
        if (!wipeMark(dir).isFile) return
        // só o que o MangaVerse cria: se houver outra coisa na pasta, fica
        DATA.forEach { File(dir, it).deleteRecursively() }
        wipeMark(dir).delete()
    }
}

/** Um MangaVerse por vez: abrir de novo traz a janela que já está aberta, em vez de dois apps mexerem no mesmo banco. */
class SingleInstance(dir: File) {
    private val portFile = File(dir.apply { mkdirs() }, "instancia")
    private val lockFile = RandomAccessFile(File(dir, "instancia.lock"), "rw")
    private var lock: FileLock? = null

    /** `false` se já havia um aberto (que é chamado para a frente). */
    fun acquire(onShow: () -> Unit): Boolean {
        lock = runCatching { lockFile.channel.tryLock() }.getOrNull()
        if (lock == null) {
            runCatching { Socket(InetAddress.getLoopbackAddress(), portFile.readText().trim().toInt()).use { it.getOutputStream().write(1) } }
            return false
        }
        val server = ServerSocket(0, 4, InetAddress.getLoopbackAddress())
        portFile.writeText("${server.localPort}")
        thread(isDaemon = true, name = "instancia") {
            while (true) runCatching { server.accept().use { onShow() } }.onFailure { Thread.sleep(200) }
        }
        return true
    }

    fun release() { runCatching { lock?.release(); lockFile.close() } }
}

object Restart {
    var instance: SingleInstance? = null

    /** Fecha e abre o app de novo. */
    fun now(): Nothing {
        instance?.release()
        ProcessHandle.current().info().command().orElse(null)?.let { exe ->
            // instalado, o processo é o próprio MangaVerse.exe; em desenvolvimento é o java, que só fecha
            if (File(exe).name.equals("MangaVerse.exe", true)) ProcessBuilder(exe).start()
        }
        exitProcess(0)
    }
}
