package com.mangaverse.mobile.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** Um título salvo no aparelho (vem de uma fonte; `favorite` = está na biblioteca). */
data class Manga(
    val id: Long, val source: Long, val url: String, val title: String, val author: String?, val artist: String?,
    val description: String?, val genre: String?, val status: Int, val thumbnailUrl: String?, val favorite: Boolean,
    val initialized: Boolean, val dateAdded: Long, val lastUpdate: Long, val memo: String? = null,
) {
    val genres: List<String> get() = genre?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()

    fun toSManga(): SManga = SManga.create().also {
        it.url = url
        it.title = title
        it.author = author
        it.artist = artist
        it.description = description
        it.genre = genre
        it.status = status
        it.thumbnail_url = thumbnailUrl
        it.initialized = initialized
        memo.toMemo()?.let { m -> it.memo = m }
    }
}

data class Chapter(
    val id: Long, val mangaId: Long, val url: String, val name: String, val scanlator: String?, val number: Float,
    val dateUpload: Long, val sourceOrder: Int, val read: Boolean, val lastPage: Int, val pageCount: Int, val lastRead: Long,
    val memo: String? = null,
) {
    fun toSChapter(): SChapter = SChapter.create().also {
        it.url = url
        it.name = name
        it.scanlator = scanlator
        it.chapter_number = number
        it.date_upload = dateUpload
        memo.toMemo()?.let { m -> it.memo = m }
    }
}

data class LibraryManga(val manga: Manga, val total: Int, val read: Int, val lastRead: Long) {
    val unread get() = total - read
}

/** Último capítulo lido de um título, com o progresso da obra inteira ([readCount] de [total] capítulos lidos). */
data class HistoryItem(val chapter: Chapter, val manga: Manga, val total: Int = 0, val readCount: Int = 0)

val STATUS_LABEL = mapOf(
    SManga.ONGOING to "Em andamento", SManga.COMPLETED to "Completo", SManga.LICENSED to "Licenciado",
    SManga.PUBLISHING_FINISHED to "Publicação encerrada", SManga.CANCELLED to "Cancelado", SManga.ON_HIATUS to "Em hiato",
)

/** Avaliação de uma fonte para um título (caçador de fontes): nota e componentes guardados separados. */
data class SourceEval(
    val mangaId: Long, val sourceId: Long, val pkg: String?, val url: String, val title: String, val sourceName: String,
    val lang: String?, val score: Int, val coverage: Int, val freshness: Int, val pageTest: Int, val language: Int, val latency: Int,
    val chapterCount: Int, val lastChapter: Float?, val lastUpdate: Long?, val pageTestOk: Boolean, val pageTestError: String?,
    val latencyMs: Int?, val installedByHunt: Boolean, val evaluatedAt: Long,
) {
    val measures get() = SourceScore.Measures(chapterCount, lastChapter, lastUpdate, pageTestOk, lang, latencyMs)

    fun withScore(r: SourceScore.Result) =
        copy(score = r.total, coverage = r.coverage, freshness = r.freshness, pageTest = r.pageTest, language = r.language, latency = r.latency)
}

/** Banco local (SQLite). Cada escrita incrementa [changes], que as telas observam para recarregar. */
class Db(context: Context) : SQLiteOpenHelper(context, "mangaverse.db", null, 5) {

    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE manga(
                id INTEGER PRIMARY KEY AUTOINCREMENT, source INTEGER NOT NULL, url TEXT NOT NULL, title TEXT NOT NULL,
                author TEXT, artist TEXT, description TEXT, genre TEXT, status INTEGER NOT NULL DEFAULT 0, thumbnail_url TEXT,
                favorite INTEGER NOT NULL DEFAULT 0, initialized INTEGER NOT NULL DEFAULT 0, date_added INTEGER NOT NULL DEFAULT 0,
                last_update INTEGER NOT NULL DEFAULT 0, memo TEXT, UNIQUE(source, url))""",
        )
        db.execSQL(
            """CREATE TABLE chapter(
                id INTEGER PRIMARY KEY AUTOINCREMENT, manga_id INTEGER NOT NULL REFERENCES manga(id) ON DELETE CASCADE,
                url TEXT NOT NULL, name TEXT NOT NULL, scanlator TEXT, number REAL NOT NULL DEFAULT -1, date_upload INTEGER NOT NULL DEFAULT 0,
                source_order INTEGER NOT NULL DEFAULT 0, read INTEGER NOT NULL DEFAULT 0, last_page INTEGER NOT NULL DEFAULT 0,
                page_count INTEGER NOT NULL DEFAULT 0, last_read INTEGER NOT NULL DEFAULT 0, date_fetch INTEGER NOT NULL DEFAULT 0,
                memo TEXT, notify INTEGER NOT NULL DEFAULT 0, UNIQUE(manga_id, url))""",
        )
        db.execSQL("CREATE INDEX ix_chapter_manga ON chapter(manga_id)")
        db.execSQL("CREATE INDEX ix_chapter_last_read ON chapter(last_read)")
        createSourceEval(db)
        createTitleRating(db)
    }

    /** Veredito +18 de títulos de fontes "MIXED" (comuns com alguns títulos adultos), por fonte e endereço. */
    private fun createTitleRating(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE title_rating(
                source_id INTEGER NOT NULL, url TEXT NOT NULL, adult INTEGER NOT NULL, checked_at INTEGER NOT NULL,
                PRIMARY KEY(source_id, url))""",
        )
    }

    private fun createSourceEval(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE source_eval(
                manga_id INTEGER NOT NULL REFERENCES manga(id) ON DELETE CASCADE, source_id INTEGER NOT NULL, pkg TEXT,
                url TEXT NOT NULL, title TEXT NOT NULL, source_name TEXT NOT NULL, lang TEXT,
                score INTEGER NOT NULL, coverage INTEGER NOT NULL, freshness INTEGER NOT NULL, page_test INTEGER NOT NULL,
                language INTEGER NOT NULL, latency INTEGER NOT NULL, chapter_count INTEGER NOT NULL, last_chapter REAL,
                last_update INTEGER, page_test_ok INTEGER NOT NULL, page_test_error TEXT, latency_ms INTEGER,
                installed_by_hunt INTEGER NOT NULL DEFAULT 0, evaluated_at INTEGER NOT NULL,
                PRIMARY KEY(manga_id, source_id, url))""",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            // extensions-lib 1.6: dados extras que a fonte precisa de volta (ex.: caminho do título no Madara)
            db.execSQL("ALTER TABLE manga ADD COLUMN memo TEXT")
            db.execSQL("ALTER TABLE chapter ADD COLUMN memo TEXT")
        }
        if (oldVersion < 3) createSourceEval(db) // caçador de fontes
        if (oldVersion < 4) createTitleRating(db) // filtro +18 por título
        // capítulo novo que ainda não virou notificação (fica marcado até o aviso sair de verdade)
        if (oldVersion < 5) db.execSQL("ALTER TABLE chapter ADD COLUMN notify INTEGER NOT NULL DEFAULT 0")
    }

    /** Vereditos +18 já conhecidos dos títulos [urls] da fonte (url → adulto). */
    suspend fun titleRatings(sourceId: Long, urls: Collection<String>): Map<String, Boolean> = io {
        if (urls.isEmpty()) return@io emptyMap()
        val out = HashMap<String, Boolean>()
        urls.distinct().chunked(400).forEach { part ->
            rawQuery(
                "SELECT url, adult FROM title_rating WHERE source_id = ? AND url IN (${part.joinToString(",") { "?" }})",
                arrayOf(sourceId.toString()) + part.toTypedArray(),
            ).use { c -> while (c.moveToNext()) out[c.getString(0)] = c.getInt(1) == 1 }
        }
        out
    }

    suspend fun saveTitleRating(sourceId: Long, url: String, adult: Boolean) = io {
        insertWithOnConflict("title_rating", null, ContentValues().apply {
            put("source_id", sourceId)
            put("url", url)
            put("adult", if (adult) 1 else 0)
            put("checked_at", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun changed() {
        _changes.value++
    }

    private suspend fun <T> io(block: SQLiteDatabase.() -> T): T = withContext(Dispatchers.IO) { writableDatabase.block() }

    // ---------------- títulos ----------------

    /** Título vindo de uma listagem da fonte: cria se não existir e devolve o registro local. */
    suspend fun networkToLocal(source: Long, s: SManga): Manga = io {
        val existing = queryManga("source = ? AND url = ?", arrayOf(source.toString(), s.url)).firstOrNull()
        if (existing != null) {
            // atualiza a capa/título se a listagem trouxe algo melhor e ainda não temos os detalhes
            val memo = s.memoString()
            val needsMemo = existing.memo == null && memo != null
            if (needsMemo || (!existing.initialized && (existing.title != s.title || existing.thumbnailUrl != s.thumbnail_url))) {
                update("manga", ContentValues().apply {
                    if (!existing.initialized) {
                        put("title", s.title)
                        if (!s.thumbnail_url.isNullOrBlank()) put("thumbnail_url", s.thumbnail_url)
                    }
                    if (needsMemo) put("memo", memo)
                }, "id = ?", arrayOf(existing.id.toString()))
                return@io getMangaSync(existing.id)!!
            }
            return@io existing
        }
        val id = insertOrThrow("manga", null, ContentValues().apply {
            put("source", source)
            put("url", s.url)
            put("title", s.title)
            put("thumbnail_url", s.thumbnail_url)
            put("author", s.author)
            put("artist", s.artist)
            put("description", s.description)
            put("genre", s.genre)
            put("status", s.status)
            put("memo", s.memoString())
        })
        getMangaSync(id)!!
    }

    suspend fun getManga(id: Long): Manga? = io { getMangaSync(id) }

    private fun SQLiteDatabase.getMangaSync(id: Long) = queryManga("id = ?", arrayOf(id.toString())).firstOrNull()

    private fun SQLiteDatabase.queryManga(where: String, args: Array<String>): List<Manga> =
        rawQuery("SELECT * FROM manga WHERE $where", args).use { c -> c.list { manga(it) } }

    suspend fun updateDetails(id: Long, s: SManga) = io {
        update("manga", ContentValues().apply {
            if (s.title.isNotBlank()) put("title", s.title)
            put("author", s.author)
            put("artist", s.artist)
            put("description", s.description)
            put("genre", s.genre)
            put("status", s.status)
            if (!s.thumbnail_url.isNullOrBlank()) put("thumbnail_url", s.thumbnail_url)
            s.memoString()?.let { put("memo", it) }
            put("initialized", 1)
        }, "id = ?", arrayOf(id.toString()))
        changed()
    }

    suspend fun setFavorite(id: Long, favorite: Boolean) = io {
        update("manga", ContentValues().apply {
            put("favorite", if (favorite) 1 else 0)
            if (favorite) put("date_added", System.currentTimeMillis())
        }, "id = ?", arrayOf(id.toString()))
        changed()
    }

    suspend fun library(): List<LibraryManga> = io {
        rawQuery(
            """SELECT m.*, COUNT(c.id) AS total, COALESCE(SUM(c.read), 0) AS read_count, COALESCE(MAX(c.last_read), 0) AS max_read
               FROM manga m LEFT JOIN chapter c ON c.manga_id = m.id WHERE m.favorite = 1 GROUP BY m.id""",
            null,
        ).use { c -> c.list { LibraryManga(manga(it), it.int("total"), it.int("read_count"), it.long("max_read")) } }
    }

    // ---------------- capítulos ----------------

    /** Capítulos na ordem da fonte (o primeiro costuma ser o mais novo). */
    suspend fun chapters(mangaId: Long): List<Chapter> = io {
        rawQuery("SELECT * FROM chapter WHERE manga_id = ? ORDER BY source_order", arrayOf(mangaId.toString())).use { c -> c.list { chapter(it) } }
    }

    suspend fun getChapter(id: Long): Chapter? = io {
        rawQuery("SELECT * FROM chapter WHERE id = ?", arrayOf(id.toString())).use { c -> c.list { chapter(it) }.firstOrNull() }
    }

    /**
     * Sincroniza com a lista da fonte: insere os novos, atualiza nome/número e remove os que sumiram.
     * Devolve quantos capítulos são novos. Num título da biblioteca, os novos ficam marcados para virar notificação
     * ([pendingNews]), menos na primeira carga e quando é só outra versão de um número que já existia.
     */
    suspend fun syncChapters(mangaId: Long, remote: List<SChapter>): Int = io {
        var added = 0
        beginTransaction()
        try {
            val numbers = HashSet<Float>()
            val existing = rawQuery("SELECT id, url, number FROM chapter WHERE manga_id = ?", arrayOf(mangaId.toString())).use { c ->
                c.list {
                    numbers += it.getFloat(it.getColumnIndexOrThrow("number"))
                    it.string("url") to it.long("id")
                }
            }.toMap()
            // a fonte falhou e devolveu a lista vazia: não apaga os capítulos (nem o progresso) que já temos
            if (remote.isEmpty() && existing.isNotEmpty()) return@io 0
            val announce = existing.isNotEmpty() && getMangaSync(mangaId)?.favorite == true
            val seen = HashSet<String>()
            val now = System.currentTimeMillis()
            remote.forEachIndexed { i, s ->
                if (!seen.add(s.url)) return@forEachIndexed
                val number = s.chapter_number.takeIf { it >= 0f } ?: parseNumber(s.name)
                val values = ContentValues().apply {
                    put("name", s.name.ifBlank { "Capítulo" })
                    put("scanlator", s.scanlator)
                    put("number", number)
                    put("date_upload", s.date_upload)
                    put("source_order", i)
                    put("memo", s.memoString())
                }
                val id = existing[s.url]
                if (id != null) {
                    update("chapter", values, "id = ?", arrayOf(id.toString()))
                } else {
                    values.put("manga_id", mangaId)
                    values.put("url", s.url)
                    values.put("date_fetch", now)
                    if (announce && (number < 0f || number !in numbers)) values.put("notify", 1)
                    insert("chapter", null, values)
                    added++
                }
            }
            existing.filterKeys { it !in seen }.values.forEach { delete("chapter", "id = ?", arrayOf(it.toString())) }
            update("manga", ContentValues().apply { put("last_update", now) }, "id = ?", arrayOf(mangaId.toString()))
            setTransactionSuccessful()
        } finally {
            endTransaction()
        }
        changed()
        added
    }

    /** Capítulos novos da biblioteca (dos últimos 7 dias) que ainda não foram avisados nem lidos. */
    suspend fun pendingNews(): List<NewChapters> = io {
        val since = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
        rawQuery(
            """SELECT c.* FROM chapter c JOIN manga m ON m.id = c.manga_id
               WHERE c.notify = 1 AND c.read = 0 AND m.favorite = 1 AND c.date_fetch > $since ORDER BY c.manga_id, c.source_order""",
            null,
        ).use { c -> c.list { chapter(it) } }
            .groupBy { it.mangaId }
            .mapNotNull { (id, list) -> getMangaSync(id)?.let { NewChapters(it, list) } }
    }

    /** Os capítulos novos do título já foram avisados (ou a pessoa abriu a página dele). */
    suspend fun clearNews(mangaId: Long): Unit = io {
        update("chapter", ContentValues().apply { put("notify", 0) }, "manga_id = ? AND notify = 1", arrayOf(mangaId.toString()))
    }

    suspend fun markRead(ids: Collection<Long>, read: Boolean) = io {
        beginTransaction()
        try {
            ids.forEach { id ->
                update("chapter", ContentValues().apply {
                    put("read", if (read) 1 else 0)
                    if (!read) put("last_page", 0)
                }, "id = ?", arrayOf(id.toString()))
            }
            setTransactionSuccessful()
        } finally {
            endTransaction()
        }
        changed()
    }

    suspend fun saveProgress(chapterId: Long, page: Int, pageCount: Int, completed: Boolean) = io {
        update("chapter", ContentValues().apply {
            put("last_page", page)
            put("page_count", pageCount)
            put("last_read", System.currentTimeMillis())
            if (completed) put("read", 1)
        }, "id = ?", arrayOf(chapterId.toString()))
        changed()
    }

    /** O último capítulo lido de cada título: um só, mesmo que duas versões dele tenham a mesma hora (a troca de fonte copia a data para todas). */
    suspend fun history(): List<HistoryItem> = io {
        rawQuery(
            """SELECT c.*, m.id AS m_id, m.source AS m_source, m.url AS m_url, m.title AS m_title, m.thumbnail_url AS m_thumb, m.favorite AS m_fav,
                      (SELECT COUNT(*) FROM chapter t WHERE t.manga_id = c.manga_id) AS h_total,
                      (SELECT COUNT(*) FROM chapter r WHERE r.manga_id = c.manga_id AND r.read = 1) AS h_read
               FROM chapter c JOIN manga m ON m.id = c.manga_id
               WHERE c.last_read > 0 AND c.id = (SELECT id FROM chapter WHERE manga_id = c.manga_id ORDER BY last_read DESC, number DESC, id DESC LIMIT 1)
               ORDER BY c.last_read DESC LIMIT 300""",
            null,
        ).use { c ->
            c.list {
                val m = Manga(
                    it.long("m_id"), it.long("m_source"), it.string("m_url"), it.string("m_title"), null, null, null, null, 0,
                    it.stringOrNull("m_thumb"), it.int("m_fav") == 1, false, 0, 0,
                )
                HistoryItem(chapter(it), m, it.int("h_total"), it.int("h_read"))
            }
        }
    }

    /** Tira o título do histórico. Devolve quando cada capítulo tinha sido lido, para [restoreHistory]. */
    suspend fun clearHistory(mangaId: Long): Map<Long, Long> = io {
        val dates = rawQuery("SELECT id, last_read FROM chapter WHERE manga_id = ? AND last_read > 0", arrayOf(mangaId.toString()))
            .use { c -> c.list { it.long("id") to it.long("last_read") } }.toMap()
        update("chapter", ContentValues().apply { put("last_read", 0) }, "manga_id = ?", arrayOf(mangaId.toString()))
        changed()
        dates
    }

    /** Desfaz [clearHistory]. Um capítulo lido de novo nesse meio-tempo fica com a data nova. */
    suspend fun restoreHistory(dates: Map<Long, Long>) = io {
        beginTransaction()
        try {
            dates.forEach { (id, at) ->
                update("chapter", ContentValues().apply { put("last_read", at) }, "id = ? AND last_read = 0", arrayOf(id.toString()))
            }
            setTransactionSuccessful()
        } finally {
            endTransaction()
        }
        changed()
    }

    // ---------------- backup ----------------

    /** Títulos da biblioteca e os que têm alguma leitura, com todos os capítulos (senão a próxima atualização acharia que são novos). */
    suspend fun backupManga(): List<BackupManga> = io {
        queryManga(
            "favorite = 1 OR id IN (SELECT manga_id FROM chapter WHERE read = 1 OR last_read > 0 OR last_page > 0) ORDER BY id", emptyArray(),
        ).map { m ->
            val chapters = rawQuery("SELECT * FROM chapter WHERE manga_id = ? ORDER BY source_order", arrayOf(m.id.toString())).use { c -> c.list { chapter(it) } }
            BackupManga(
                m.id, m.source, m.url, m.title, m.author, m.artist, m.description, m.genre, m.status, m.thumbnailUrl, m.favorite, m.initialized, m.dateAdded, m.memo,
                chapters.map { BackupChapter(it.url, it.name, it.scanlator, it.number, it.dateUpload, it.sourceOrder, it.read, it.lastPage, it.pageCount, it.lastRead, it.memo) },
            )
        }
    }

    /**
     * Junta o backup com o que já existe no aparelho, sem apagar nada: vale a leitura mais recente de cada capítulo.
     * Devolve o id de cada título no backup → id local.
     */
    suspend fun restoreManga(items: List<BackupManga>): Map<Long, Long> = io {
        val ids = HashMap<Long, Long>()
        beginTransaction()
        try {
            for (b in items) {
                val old = queryManga("source = ? AND url = ?", arrayOf(b.source.toString(), b.url)).firstOrNull()
                val values = ContentValues().apply {
                    if (old == null || !old.initialized) {
                        put("title", b.title); put("author", b.author); put("artist", b.artist); put("description", b.description)
                        put("genre", b.genre); put("status", b.status); put("thumbnail_url", b.thumbnailUrl); put("memo", b.memo)
                        put("initialized", if (b.initialized) 1 else 0)
                    }
                    if (b.favorite && old?.favorite != true) { put("favorite", 1); put("date_added", b.dateAdded) }
                }
                val id = if (old == null) {
                    values.put("source", b.source)
                    values.put("url", b.url)
                    insertOrThrow("manga", null, values)
                } else {
                    if (values.size() > 0) update("manga", values, "id = ?", arrayOf(old.id.toString()))
                    old.id
                }
                ids[b.id] = id
                val local = rawQuery("SELECT * FROM chapter WHERE manga_id = ?", arrayOf(id.toString())).use { c -> c.list { chapter(it) } }.associateBy { it.url }
                for (c in b.chapters) {
                    val mine = local[c.url]
                    if (mine == null && local.isNotEmpty()) continue // a lista do aparelho já veio da fonte e é mais nova
                    val v = ContentValues().apply {
                        if (mine == null) {
                            put("manga_id", id); put("url", c.url); put("name", c.name); put("scanlator", c.scanlator); put("number", c.number)
                            put("date_upload", c.dateUpload); put("source_order", c.order); put("memo", c.memo)
                        }
                        if (c.read) put("read", 1)
                        if (mine == null || c.lastRead > mine.lastRead) {
                            put("last_page", c.lastPage); put("page_count", c.pageCount); put("last_read", c.lastRead)
                        }
                    }
                    if (mine == null) insertWithOnConflict("chapter", null, v, SQLiteDatabase.CONFLICT_IGNORE)
                    else if (v.size() > 0) update("chapter", v, "id = ?", arrayOf(mine.id.toString()))
                }
            }
            setTransactionSuccessful()
        } finally {
            endTransaction()
        }
        changed()
        ids
    }

    // ---------------- caçador de fontes ----------------

    suspend fun saveEvaluation(e: SourceEval) = io {
        insertWithOnConflict("source_eval", null, ContentValues().apply {
            put("manga_id", e.mangaId)
            put("source_id", e.sourceId)
            put("pkg", e.pkg)
            put("url", e.url)
            put("title", e.title)
            put("source_name", e.sourceName)
            put("lang", e.lang)
            put("score", e.score)
            put("coverage", e.coverage)
            put("freshness", e.freshness)
            put("page_test", e.pageTest)
            put("language", e.language)
            put("latency", e.latency)
            put("chapter_count", e.chapterCount)
            put("last_chapter", e.lastChapter)
            put("last_update", e.lastUpdate)
            put("page_test_ok", if (e.pageTestOk) 1 else 0)
            put("page_test_error", e.pageTestError)
            put("latency_ms", e.latencyMs)
            put("installed_by_hunt", if (e.installedByHunt) 1 else 0)
            put("evaluated_at", e.evaluatedAt)
        }, SQLiteDatabase.CONFLICT_REPLACE)
        changed()
    }

    /** Fontes usadas por títulos da biblioteca (a extensão delas não deve ser desinstalada pelo ranking). */
    suspend fun sourcesInLibrary(): Set<Long> = io {
        rawQuery("SELECT DISTINCT source FROM manga WHERE favorite = 1", null).use { c -> c.list { it.long("source") } }.toSet()
    }

    /** Avaliações do título, da melhor nota para a pior. */
    suspend fun evaluations(mangaId: Long): List<SourceEval> = io {
        rawQuery("SELECT * FROM source_eval WHERE manga_id = ? ORDER BY score DESC, page_test_ok DESC", arrayOf(mangaId.toString()))
            .use { c -> c.list { sourceEval(it) } }
    }

    /**
     * Troca a fonte de um título: o novo entra na biblioteca no lugar do antigo e recebe os capítulos lidos (pelo número)
     * e o histórico de leitura. O antigo continua no aparelho (downloads e avaliações), só sai da biblioteca.
     */
    suspend fun migrateProgress(fromId: Long, toId: Long) = io {
        beginTransaction()
        try {
            val read = rawQuery("SELECT number, MAX(last_read) AS lr FROM chapter WHERE manga_id = ? AND read = 1 AND number >= 0 GROUP BY number",
                arrayOf(fromId.toString())).use { c -> c.list { it.getFloat(it.getColumnIndexOrThrow("number")) to it.long("lr") } }
            for ((number, lastRead) in read) {
                execSQL(
                    "UPDATE chapter SET read = 1, last_read = MAX(last_read, ?) WHERE manga_id = ? AND ABS(number - ?) < 0.001",
                    arrayOf<Any>(lastRead, toId, number),
                )
            }
            val old = getMangaSync(fromId)
            if (old?.favorite == true) {
                update("manga", ContentValues().apply {
                    put("favorite", 1)
                    put("date_added", old.dateAdded.takeIf { it > 0 } ?: System.currentTimeMillis())
                }, "id = ?", arrayOf(toId.toString()))
                update("manga", ContentValues().apply { put("favorite", 0) }, "id = ?", arrayOf(fromId.toString()))
            }
            setTransactionSuccessful()
        } finally {
            endTransaction()
        }
        changed()
    }

    // ---------------- leitura de cursores ----------------

    private fun manga(c: Cursor) = Manga(
        c.long("id"), c.long("source"), c.string("url"), c.string("title"), c.stringOrNull("author"), c.stringOrNull("artist"),
        c.stringOrNull("description"), c.stringOrNull("genre"), c.int("status"), c.stringOrNull("thumbnail_url"),
        c.int("favorite") == 1, c.int("initialized") == 1, c.long("date_added"), c.long("last_update"), c.stringOrNull("memo"),
    )

    private fun chapter(c: Cursor) = Chapter(
        c.long("id"), c.long("manga_id"), c.string("url"), c.string("name"), c.stringOrNull("scanlator"),
        c.getFloat(c.getColumnIndexOrThrow("number")), c.long("date_upload"), c.int("source_order"), c.int("read") == 1,
        c.int("last_page"), c.int("page_count"), c.long("last_read"), c.stringOrNull("memo"),
    )

    private fun sourceEval(c: Cursor) = SourceEval(
        c.long("manga_id"), c.long("source_id"), c.stringOrNull("pkg"), c.string("url"), c.string("title"), c.string("source_name"),
        c.stringOrNull("lang"), c.int("score"), c.int("coverage"), c.int("freshness"), c.int("page_test"), c.int("language"),
        c.int("latency"), c.int("chapter_count"), c.floatOrNull("last_chapter"), c.longOrNull("last_update"), c.int("page_test_ok") == 1,
        c.stringOrNull("page_test_error"), c.longOrNull("latency_ms")?.toInt(), c.int("installed_by_hunt") == 1, c.long("evaluated_at"),
    )

    companion object {
        private val NUMBER = Regex("""(?i)(?:cap[ií]tulo|cap\.?|chapter|ch\.?|ep(?:is[oó]dio)?\.?|#)\s*(\d+(?:[.,]\d+)?)""")
        private val ANY_NUMBER = Regex("""(\d+(?:[.,]\d+)?)""")

        fun parseNumber(name: String): Float {
            val m = NUMBER.find(name) ?: ANY_NUMBER.find(name) ?: return -1f
            return m.groupValues[1].replace(',', '.').toFloatOrNull() ?: -1f
        }
    }
}

private inline fun <T> Cursor.list(map: (Cursor) -> T): List<T> {
    val out = ArrayList<T>(count.coerceAtLeast(0))
    while (moveToNext()) out += map(this)
    return out
}

private fun Cursor.long(col: String) = getLong(getColumnIndexOrThrow(col))
private fun Cursor.int(col: String) = getInt(getColumnIndexOrThrow(col))
private fun Cursor.string(col: String) = getString(getColumnIndexOrThrow(col)) ?: ""
private fun Cursor.stringOrNull(col: String): String? = getColumnIndexOrThrow(col).let { if (isNull(it)) null else getString(it) }
private fun Cursor.longOrNull(col: String): Long? = getColumnIndexOrThrow(col).let { if (isNull(it)) null else getLong(it) }
private fun Cursor.floatOrNull(col: String): Float? = getColumnIndexOrThrow(col).let { if (isNull(it)) null else getFloat(it) }

private fun memoOrNull(block: () -> JsonObject): String? = runCatching(block).getOrNull()?.takeIf { it.isNotEmpty() }?.toString()

private fun SManga.memoString(): String? = memoOrNull { memo }

private fun SChapter.memoString(): String? = memoOrNull { memo }

private fun String?.toMemo(): JsonObject? = this?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() }
