package com.mangaverse.mobile.data

import android.app.ActivityManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import com.mangaverse.mobile.App
import com.mangaverse.mobile.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.time.LocalDate
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

@Serializable
data class BackupChapter(
    val url: String, val name: String, val scanlator: String? = null, val number: Float = -1f, val dateUpload: Long = 0, val order: Int = 0,
    val read: Boolean = false, val lastPage: Int = 0, val pageCount: Int = 0, val lastRead: Long = 0, val memo: String? = null,
)

@Serializable
data class BackupManga(
    val id: Long, val source: Long, val url: String, val title: String, val author: String? = null, val artist: String? = null,
    val description: String? = null, val genre: String? = null, val status: Int = 0, val thumbnailUrl: String? = null,
    val favorite: Boolean = false, val initialized: Boolean = false, val dateAdded: Long = 0, val memo: String? = null,
    val chapters: List<BackupChapter> = emptyList(),
)

/** Valor de uma preferência com o tipo ([type]: string, bool, int, long, float ou set). */
@Serializable
data class BackupPref(val type: String, val value: String = "", val set: List<String> = emptyList())

@Serializable
data class BackupData(
    val format: Int = FORMAT, val createdAt: Long = 0, val appVersion: String = "",
    val prefs: Map<String, Map<String, BackupPref>> = emptyMap(), val manga: List<BackupManga> = emptyList(),
) {
    companion object { const val FORMAT = 1 }
}

/** Formato do arquivo: JSON compactado (gzip). */
object BackupCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    // senhas e chaves de acesso de fontes não vão para um arquivo que outros apps podem ler
    private val SECRET = Regex("pass(word|wd)?|senha|token|secret|api_?key|cookie", RegexOption.IGNORE_CASE)

    fun write(data: BackupData, out: OutputStream) = GZIPOutputStream(out).use { json.encodeToStream(data, it) }

    fun read(input: InputStream): BackupData {
        val data = try {
            GZIPInputStream(input).use { json.decodeFromStream<BackupData>(it) }
        } catch (e: Exception) {
            throw IllegalArgumentException("Este arquivo não é um backup do MangaVerse ou está danificado.", e)
        }
        require(data.format <= BackupData.FORMAT) { "Este backup é de uma versão mais nova do MangaVerse. Atualize o app e tente de novo." }
        return data
    }

    fun encodePrefs(all: Map<String, *>): Map<String, BackupPref> = all.entries.sortedBy { it.key }.mapNotNull { (k, v) ->
        if (SECRET.containsMatchIn(k)) return@mapNotNull null
        val p = when (v) {
            is String -> BackupPref("string", v)
            is Boolean -> BackupPref("bool", "$v")
            is Int -> BackupPref("int", "$v")
            is Long -> BackupPref("long", "$v")
            is Float -> BackupPref("float", "$v")
            is Set<*> -> BackupPref("set", set = v.filterIsInstance<String>().sorted())
            else -> null
        }
        p?.let { k to it }
    }.toMap()

    /** O modo de leitura é guardado pelo id do título, que muda no aparelho novo: troca o id antigo pelo atual. */
    fun remapReaderKey(key: String, ids: Map<Long, Long>): String? {
        if (!key.startsWith(MODE)) return key
        return key.removePrefix(MODE).toLongOrNull()?.let(ids::get)?.let { MODE + it }
    }

    private const val MODE = "mode."
}

/**
 * Backup da biblioteca, do histórico e dos ajustes. Ao sair do app, uma cópia vai para `Documentos/MangaVerse`, pasta
 * que o Android não apaga ao desinstalar. O app reinstalado não pode ler sozinho esse arquivo (regra do Android), então
 * na primeira abertura ele pergunta e a pessoa aponta o arquivo. Os capítulos baixados não entram.
 * Não há o que ajustar nem exportar: a única opção nos Ajustes é apagar tudo ([wipe]).
 */
class BackupManager(private val app: App) {

    data class Restored(val titles: Int, val readChapters: Int)

    // "device": dados deste aparelho/instalação, que não entram em backup nenhum
    private val device = app.getSharedPreferences(DEVICE_PREFS, Context.MODE_PRIVATE)
    private val lock = Mutex()
    /** Os dados estão sendo apagados: nada mais é gravado até o Android fechar o app. */
    private var wiping = false

    private fun prefFiles(): List<String> = File(app.applicationInfo.dataDir, "shared_prefs").list().orEmpty()
        .map { it.removeSuffix(".xml") }.filter(::belongsToBackup).sorted()

    private fun belongsToBackup(name: String) = name in PREFS || SOURCE_PREFS.matches(name)

    private suspend fun collect(): BackupData = BackupData(
        createdAt = System.currentTimeMillis(), appVersion = BuildConfig.VERSION_NAME,
        prefs = prefFiles().associateWith { BackupCodec.encodePrefs(app.getSharedPreferences(it, Context.MODE_PRIVATE).all - VOLATILE) },
        manga = app.db.backupManga(),
    )

    /** Atualiza a cópia em `Documentos/MangaVerse`, se algo mudou. App vazio não grava nada. Antes do Android 10 a pasta exigiria permissão. */
    suspend fun autoSave(): Unit = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@withContext
        lock.withLock {
            if (wiping) return@withLock
            val tmp = File(app.cacheDir, "backup.tmp")
            try {
                val data = collect()
                if (data.manga.isEmpty()) return@withLock
                val digest = MessageDigest.getInstance("SHA-256")
                java.security.DigestOutputStream(NullOutput, digest).use { BackupCodec.write(data.copy(createdAt = 0), it) }
                val hash = digest.digest().joinToString("") { "%02x".format(it) }
                val current = device.getString("backup_uri", null)?.let(Uri::parse)
                if (current != null && hash == device.getString("backup_hash", null) && exists(current)) return@withLock
                // grava antes num temporário: se o Android matar o app no meio, o backup anterior continua inteiro
                tmp.outputStream().use { BackupCodec.write(data, it) }
                val uri = current?.takeIf { copyTo(tmp, it) } ?: newFile().also { check(copyTo(tmp, it)) { "sem acesso à pasta Documentos" } }
                device.edit().putString("backup_uri", uri.toString()).putString("backup_hash", hash).apply()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w(TAG, "Backup automático falhou", e)
            } finally {
                tmp.delete()
            }
        }
    }

    private fun exists(uri: Uri) = runCatching { app.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false }.getOrDefault(false)

    private fun copyTo(file: File, uri: Uri): Boolean = runCatching {
        app.contentResolver.openOutputStream(uri, "wt")?.use { out -> file.inputStream().use { it.copyTo(out) } } != null
    }.getOrDefault(false)

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private fun newFile(): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName())
            put(MediaStore.MediaColumns.MIME_TYPE, MIME)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOCUMENTS}/$FOLDER")
        }
        return app.contentResolver.insert(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: error("não foi possível criar o arquivo")
    }

    /** Junta o backup com o que já está no app. Depois é preciso reabrir o app ([restart]) para os ajustes valerem. */
    suspend fun restore(uri: Uri): Restored = withContext(Dispatchers.IO) {
        lock.withLock {
            val data = (app.contentResolver.openInputStream(uri) ?: error("Não foi possível abrir o arquivo.")).use { BackupCodec.read(it) }
            val ids = app.db.restoreManga(data.manga)
            for ((file, values) in data.prefs) {
                if (!belongsToBackup(file)) continue
                val editor = app.getSharedPreferences(file, Context.MODE_PRIVATE).edit()
                for ((key, p) in values) {
                    val k = if (file == "reader") BackupCodec.remapReaderKey(key, ids) ?: continue else key
                    runCatching { editor.put(k, p) }
                }
                editor.commit()
            }
            adopt(uri)
            Restored(data.manga.size, data.manga.sumOf { m -> m.chapters.count { it.read } })
        }
    }

    /**
     * O arquivo recuperado passa a ser o desta instalação: a pasta fica com um arquivo só, e [wipe] consegue apagá-lo.
     * Vale só para o que está em `Documentos/MangaVerse`; de outro lugar (Download, Google Drive) o app só lê.
     */
    private fun adopt(uri: Uri) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || device.contains("backup_uri")) return
        runCatching {
            if (uri.authority != "com.android.externalstorage.documents" || !DocumentsContract.getDocumentId(uri).startsWith("primary:Documents/$FOLDER/")) return
            app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            device.edit().putString("backup_uri", uri.toString()).remove("backup_hash").commit()
        }.onFailure { Log.w(TAG, "O arquivo recuperado não pôde ser reaproveitado", it) }
    }

    /**
     * Apaga tudo: a cópia em `Documentos/MangaVerse` e os dados do app (biblioteca, histórico, ajustes, extensões e
     * capítulos baixados), como "Limpar dados" nas configurações do Android, que fecha o app em seguida.
     */
    suspend fun wipe(): Unit = withContext(Dispatchers.IO) {
        lock.withLock {
            wiping = true
            try {
                device.getString("backup_uri", null)?.let(Uri::parse)?.let { uri ->
                    if (exists(uri)) check(delete(uri)) { "A cópia em Documentos/$FOLDER não pôde ser apagada. Nada mais foi apagado." }
                }
                check(app.getSystemService(ActivityManager::class.java).clearApplicationUserData()) { "O Android não deixou apagar os dados do app." }
            } catch (e: Exception) {
                wiping = false
                throw e
            }
        }
    }

    private fun delete(uri: Uri): Boolean = runCatching {
        if (DocumentsContract.isDocumentUri(app, uri)) DocumentsContract.deleteDocument(app.contentResolver, uri)
        else app.contentResolver.delete(uri, null, null) > 0
    }.getOrDefault(false)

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

    /** Reabre o app do zero: tema, fontes e avisos são lidos dos ajustes na abertura. */
    fun restart() {
        val launch = app.packageManager.getLaunchIntentForPackage(app.packageName) ?: return
        app.startActivity(Intent.makeRestartActivityTask(launch.component))
        Runtime.getRuntime().exit(0)
    }

    companion object {
        private const val TAG = "Backup"
        const val DEVICE_PREFS = "device"
        const val FOLDER = "MangaVerse"
        private const val MIME = "application/octet-stream"
        private val PREFS = setOf("extensions", "notifications", "reader", "theme", "updates", "search", "catalog")
        private val SOURCE_PREFS = Regex("source_-?\\d+")
        /** Mudam sozinhos a toda hora ou só valem nesta instalação. */
        private val VOLATILE = setOf("last_check", "last_result", "notified_version", "asked_permission", "asked_permission_twice")

        private fun fileName() = "MangaVerse-backup-${LocalDate.now()}.mvbak"
    }
}

private object NullOutput : OutputStream() {
    override fun write(b: Int) = Unit
    override fun write(b: ByteArray, off: Int, len: Int) = Unit
}
