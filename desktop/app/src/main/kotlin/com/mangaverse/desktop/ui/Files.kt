package com.mangaverse.desktop.ui

import com.mangaverse.desktop.Paths
import com.mangaverse.mobile.data.BackupManager
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.time.LocalDate

private fun dialog(title: String, mode: Int, name: String?): File? {
    val d = FileDialog(null as Frame?, title, mode)
    d.directory = File(Paths.documents, BackupManager.FOLDER).takeIf { it.isDirectory }?.path ?: Paths.documents.path
    d.file = name
    d.isVisible = true
    return d.file?.let { File(d.directory, it) }
}

/** Janela do Windows para escolher o backup (`.mvbak`; o celular às vezes salva com `.gz` ou `.json` no fim). */
fun pickBackup(): File? = dialog("Escolha o backup do MangaVerse", FileDialog.LOAD, null)

fun saveBackupAs(): File? = dialog("Salvar uma cópia do backup", FileDialog.SAVE, "MangaVerse-backup-${LocalDate.now()}.mvbak")
    ?.let { if (it.name.contains('.')) it else File(it.path + ".mvbak") }
