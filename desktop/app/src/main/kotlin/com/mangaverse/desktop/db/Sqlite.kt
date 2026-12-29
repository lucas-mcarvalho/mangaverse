package com.mangaverse.desktop.db

import android.content.ContentValues
import android.content.Context
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.SQLException

/*
 * O mesmo pedaço da API de banco do Android que o MangaVerse usa, sobre o SQLite de verdade (sqlite-jdbc).
 * Assim o Db.kt do celular serve aos dois apps sem mudança, e o arquivo do banco tem o mesmo formato.
 */

/**
 * Uma conexão só. No Android, enquanto uma transação está aberta as outras threads esperam; aqui a trava faz o mesmo
 * (é reentrante: dentro da transação, a própria thread continua usando o banco).
 */
class SQLiteDatabase internal constructor(private val db: Connection) {
    private val lock = java.util.concurrent.locks.ReentrantLock()
    private var successful = false

    private inline fun <T> locked(block: () -> T): T { lock.lock(); try { return block() } finally { lock.unlock() } }

    private fun PreparedStatement.bind(args: List<Any?>) = args.forEachIndexed { i, v ->
        when (v) {
            null -> setNull(i + 1, java.sql.Types.NULL)
            is Boolean -> setInt(i + 1, if (v) 1 else 0)
            is Float -> setDouble(i + 1, v.toDouble())
            is ByteArray -> setBytes(i + 1, v)
            else -> setObject(i + 1, v)
        }
    }

    fun execSQL(sql: String) { locked { db.createStatement().use { it.execute(sql) } } }
    fun execSQL(sql: String, args: Array<Any>) { locked { db.prepareStatement(sql).use { it.bind(args.toList()); it.execute() } } }

    fun rawQuery(sql: String, args: Array<String>?): Cursor = locked {
        db.prepareStatement(sql).use { st ->
            // o Android liga os argumentos como texto; aqui os números vão como número, senão "SELECT ?" compararia tipos diferentes
            st.bind(args.orEmpty().map { a -> a.toLongOrNull()?.takeIf { it.toString() == a } ?: a })
            st.executeQuery().use { rs ->
                val n = rs.metaData.columnCount
                val names = (1..n).map { rs.metaData.getColumnLabel(it) }
                val rows = ArrayList<Array<Any?>>()
                while (rs.next()) rows += Array(n) { rs.getObject(it + 1) }
                Cursor(names, rows)
            }
        }
    }

    private fun values(v: ContentValues): Pair<List<String>, List<Any?>> = v.keySet().toList().let { k -> k to k.map { v.get(it) } }

    fun insertWithOnConflict(table: String, hack: String?, v: ContentValues, conflict: Int): Long = locked {
        val (cols, args) = values(v)
        val mode = when (conflict) { CONFLICT_REPLACE -> "OR REPLACE "; CONFLICT_IGNORE -> "OR IGNORE "; else -> "" }
        val sql = if (cols.isEmpty()) "INSERT ${mode}INTO $table DEFAULT VALUES"
        else "INSERT ${mode}INTO $table(${cols.joinToString(",")}) VALUES(${cols.joinToString(",") { "?" }})"
        val changed = db.prepareStatement(sql).use { it.bind(args); it.executeUpdate() }
        if (changed == 0) -1L else db.createStatement().use { s -> s.executeQuery("SELECT last_insert_rowid()").use { it.next(); it.getLong(1) } }
    }

    fun insertOrThrow(table: String, hack: String?, v: ContentValues): Long = insertWithOnConflict(table, hack, v, 0)
    fun insert(table: String, hack: String?, v: ContentValues): Long = try { insertOrThrow(table, hack, v) } catch (e: SQLException) { -1L }

    fun update(table: String, v: ContentValues, where: String?, args: Array<String>?): Int = locked {
        val (cols, set) = values(v)
        if (cols.isEmpty()) return@locked 0
        db.prepareStatement("UPDATE $table SET ${cols.joinToString(",") { "$it=?" }}" + (where?.let { " WHERE $it" } ?: ""))
            .use { it.bind(set + number(args)); it.executeUpdate() }
    }

    fun delete(table: String, where: String?, args: Array<String>?): Int = locked {
        db.prepareStatement("DELETE FROM $table" + (where?.let { " WHERE $it" } ?: "")).use { it.bind(number(args)); it.executeUpdate() }
    }

    private fun number(args: Array<String>?): List<Any> = args.orEmpty().map { a -> a.toLongOrNull()?.takeIf { it.toString() == a } ?: a }

    fun beginTransaction() {
        lock.lock()
        check(lock.holdCount == 1) { "transação dentro de transação" }
        successful = false
        db.autoCommit = false
    }

    fun setTransactionSuccessful() { successful = true }

    fun endTransaction() {
        try {
            if (successful) db.commit() else db.rollback()
        } finally {
            db.autoCommit = true
            lock.unlock()
        }
    }

    fun setForeignKeyConstraintsEnabled(on: Boolean) = execSQL("PRAGMA foreign_keys = ${if (on) "ON" else "OFF"}")

    internal var version: Int
        get() = rawQuery("PRAGMA user_version", null).let { it.moveToFirst(); it.getInt(0) }
        set(v) = execSQL("PRAGMA user_version = $v")

    internal fun close() = locked { db.close() }

    companion object {
        const val CONFLICT_REPLACE = 5
        const val CONFLICT_IGNORE = 4
    }
}

abstract class SQLiteOpenHelper(private val file: File, private val version: Int) {
    constructor(context: Context, name: String, factory: Any?, version: Int) : this(File(context.filesDir, name), version)

    private var db: SQLiteDatabase? = null

    val writableDatabase: SQLiteDatabase
        @Synchronized get() = db ?: open().also { db = it }

    private fun open(): SQLiteDatabase {
        file.parentFile?.mkdirs()
        val d = SQLiteDatabase(DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}"))
        d.execSQL("PRAGMA journal_mode = WAL")
        d.execSQL("PRAGMA busy_timeout = 5000")
        onConfigure(d)
        val old = d.version
        if (old != version) {
            check(old < version) { "O banco é de uma versão mais nova do MangaVerse. Atualize o app." }
            d.beginTransaction()
            try {
                if (old == 0) onCreate(d) else onUpgrade(d, old, version)
                d.version = version
                d.setTransactionSuccessful()
            } finally {
                d.endTransaction()
            }
        }
        return d
    }

    @Synchronized
    fun close() { db?.close(); db = null }

    open fun onConfigure(db: SQLiteDatabase) = Unit
    abstract fun onCreate(db: SQLiteDatabase)
    abstract fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int)
}
