package com.mangaverse.mobile.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.mangaverse.desktop.Paths
import com.mangaverse.mobile.App
import com.mangaverse.mobile.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.DigestOutputStream
import java.security.MessageDigest

/**
 * Backup da biblioteca, do histórico e dos ajustes, no mesmo formato do celular (`.mvbak`): dá para trazer a biblioteca
 * do app Android e vice-versa. Uma cópia é atualizada sozinha em Documentos/MangaVerse. Capítulos baixados não entram.
 */
class BackupManager(private val app: App) {

    data class Restored(val titles: Int, val readChapters: Int)

    private val lock = Mutex()
    private val device = app.getSharedPreferences(DEVICE_PREFS, Context.MODE_PRIVATE)

    val file: File get() = File(Paths.documents, "$FOLDER/$FILE_NAME")

    private fun prefFiles(): List<String> = File(app.home, "settings").list().orEmpty()
        .filter { it.endsWith(".xml") }.map { it.removeSuffix(".xml") }.filter(::belongsToBackup).sorted()

    private fun belongsToBackup(name: String) = name in PREFS || SOURCE_PREFS.matches(name)

    private suspend fun collect(): BackupData = BackupData(
        createdAt = System.currentTimeMillis(), appVersion = BuildConfig.VERSION_NAME,
        prefs = prefFiles().associateWith { BackupCodec.encodePrefs(app.getSharedPreferences(it, Context.MODE_PRIVATE).all - VOLATILE) },
        manga = app.db.backupManga(),
    )

    /** Atualiza a cópia em Documentos/MangaVerse, se algo mudou. Biblioteca vazia não grava nada (não apaga um backup bom). */
    suspend fun autoSave(): Unit = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                val data = collect()
                if (data.manga.isEmpty()) return@withLock
                val digest = MessageDigest.getInstance("SHA-256")
                DigestOutputStream(OutputStream.nullOutputStream(), digest).use { BackupCodec.write(data.copy(createdAt = 0), it) }
                val hash = digest.digest().joinToString("") { "%02x".format(it) }
                if (file.isFile && hash == device.getString("backup_hash", null)) return@withLock
                save(data, file)
                device.edit().putString("backup_hash", hash).commit()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Backup automático falhou", e)
            }
        }
    }

    /** Salva uma cópia onde a pessoa escolher. */
    suspend fun export(target: File): Unit = withContext(Dispatchers.IO) { lock.withLock { save(collect(), target) } }

    /** Grava num temporário e troca no fim: se algo falhar no meio, o backup anterior continua inteiro. */
    private fun save(data: BackupData, target: File) {
        target.absoluteFile.parentFile.mkdirs()
        val tmp = File(target.path + ".tmp")
        try {
            tmp.outputStream().use { BackupCodec.write(data, it) }
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            tmp.delete()
        }
    }

    /** Junta o backup com o que já está no app. Depois é preciso reabrir ([restart]) para os ajustes valerem. */
    suspend fun restore(from: File): Restored = withContext(Dispatchers.IO) {
        lock.withLock {
            val data = from.inputStream().use { BackupCodec.read(it) }
            val ids = app.db.restoreManga(data.manga)
            for ((name, values) in data.prefs) {
                if (!belongsToBackup(name)) continue
                val editor = app.getSharedPreferences(name, Context.MODE_PRIVATE).edit()
                for ((key, p) in values) {
                    val k = if (name == "reader") BackupCodec.remapReaderKey(key, ids) ?: continue else key
                    runCatching { editor.put(k, p) }
                }
                editor.commit()
            }
            Restored(data.manga.size, data.manga.sumOf { m -> m.chapters.count { it.read } })
        }
    }

    /**
     * Apaga tudo e fecha: a cópia automática em Documentos e a pasta de dados. O Windows não deixa apagar arquivos em uso,
     * então a pasta de dados é apagada na próxima abertura, antes de qualquer coisa ([Paths.wipeIfAsked]).
     */
    suspend fun wipe(): Unit = withContext(Dispatchers.IO) {
        lock.withLock {
            if (file.isFile) check(file.delete()) { "A cópia em Documentos/$FOLDER não pôde ser apagada. Nada mais foi apagado." }
            Paths.askWipe(app.home)
        }
        com.mangaverse.desktop.Restart.now()
    }

    private fun SharedPreferences.Editor.put(key: String, p: BackupPref) {
        when (p.type) {
            "string" -> putString(key, p.value)
            "bool" -> putBoolean(key, p.value.toBooleanStrict())
            "int" -> putInt(key, p.value.toInt())
            "long" -> putLong(key, p.value.toLong())
            "float" -> putFloat(key, p.value.toFloat())
            "set" -> putStringSet(key, p.set.toSet())
        }
    }

    fun restart(): Nothing = com.mangaverse.desktop.Restart.now()

    companion object {
        private const val TAG = "Backup"
        const val DEVICE_PREFS = "device"
        const val FOLDER = "MangaVerse"
        private const val FILE_NAME = "MangaVerse-backup-PC.mvbak"
        // "updates" fica de fora: a versão ignorada e os ajustes de atualização do celular não valem aqui
        private val PREFS = setOf("extensions", "notifications", "reader", "theme", "search", "catalog")
        private val SOURCE_PREFS = Regex("source_-?\\d+")
        private val VOLATILE = setOf("last_check", "last_result", "notified_version", "asked_permission", "asked_permission_twice")
    }
}
