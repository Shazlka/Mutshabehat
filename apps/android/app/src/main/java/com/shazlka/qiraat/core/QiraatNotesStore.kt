package com.shazlka.qiraat.core

import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.time.Instant
import java.util.Locale
import java.util.UUID

data class QiraatNote(
    val id: String,
    val surah: Int,
    val ayah: Int,
    val token: Int,
    val page: Int,
    val favorite: Boolean,
    val note: String,
    val createdAt: Instant,
    val updatedAt: Instant,
)

/** The small user-data boundary used by the Qiraat word card and backup service. */
interface QiraatNotes : Closeable {
    val databaseFile: File
    suspend fun note(surah: Int, ayah: Int, token: Int): QiraatNote?
    suspend fun setFavorite(favorite: Boolean, page: Int, surah: Int, ayah: Int, token: Int): QiraatNote?
    suspend fun setNote(text: String, page: Int, surah: Int, ayah: Int, token: Int): QiraatNote?
    suspend fun delete(id: String)
    suspend fun exportDatabase(): ByteArray
    suspend fun importDatabase(data: ByteArray)
}

/**
 * Personal Qiraat annotations only. Opening and every SQLite operation happen on Dispatchers.IO.
 * A failed open/read blocks writes for this instance; the no-op corruption handler ensures Android
 * never deletes or recreates the person's file while trying to recover from corruption.
 */
class QiraatNotesStore private constructor(
    override val databaseFile: File,
) : QiraatNotes {
    private val mutex = Mutex()
    private var database: SQLiteDatabase? = null
    private var notes: List<QiraatNote>? = null
    private var failure: QiraatNotesException? = null

    constructor(context: Context) : this(File(context.filesDir, DATABASE_NAME))

    companion object {
        const val DATABASE_NAME = "mushaf_qiraat_notes.sqlite"
        const val BACKUP_NAME = "qiraat-notes.sqlite"
        private const val SCHEMA_VERSION = 1
        private val preserveCorruptFile = DatabaseErrorHandler { _ -> }

        fun at(file: File): QiraatNotesStore = QiraatNotesStore(file)
    }

    override suspend fun note(surah: Int, ayah: Int, token: Int): QiraatNote? = ioLocked {
        ensureLoaded().firstOrNull { it.surah == surah && it.ayah == ayah && it.token == token }
    }

    override suspend fun setFavorite(
        favorite: Boolean,
        page: Int,
        surah: Int,
        ayah: Int,
        token: Int,
    ): QiraatNote? = ioLocked {
        val old = findLoaded(surah, ayah, token)
        save(page, surah, ayah, token, favorite, old?.note.orEmpty())
    }

    override suspend fun setNote(
        text: String,
        page: Int,
        surah: Int,
        ayah: Int,
        token: Int,
    ): QiraatNote? = ioLocked {
        val old = findLoaded(surah, ayah, token)
        save(page, surah, ayah, token, old?.favorite == true, text)
    }

    override suspend fun delete(id: String) = ioLocked {
        val db = requireDatabase()
        checkedWrite { db.delete("qiraat_notes", "id = ?", arrayOf(id)) }
        reload()
        Unit
    }

    override suspend fun exportDatabase(): ByteArray = ioLocked {
        val db = requireDatabase()
        checkedRead { db.rawQuery("PRAGMA wal_checkpoint(FULL)", null).use { cursor -> cursor.moveToFirst() } }
        databaseFile.readBytes()
    }

    override suspend fun importDatabase(data: ByteArray) = ioLocked {
        ensureLoaded()
        val temporary = File.createTempFile("qiraat-notes-import-", ".sqlite", databaseFile.parentFile)
        try {
            temporary.writeBytes(data)
            val rows = try {
                val incoming = open(temporary, readOnly = true)
                try {
                    val integrityOK = incoming.rawQuery("PRAGMA quick_check", null).use { cursor ->
                        cursor.moveToFirst() && cursor.getString(0).equals("ok", ignoreCase = true)
                    }
                    if (!integrityOK) throw notesFailure("ملف الملاحظات غير صالح.")
                    if (incoming.version != SCHEMA_VERSION) throw notesFailure("إصدار ملف الملاحظات غير مدعوم.")
                    readAll(incoming)
                } finally {
                    incoming.close()
                }
            } catch (error: Exception) {
                throw error as? QiraatNotesException ?: notesFailure("ملف الملاحظات غير صالح.")
            }
            if (rows.map { Triple(it.surah, it.ayah, it.token) }.toSet().size != rows.size) {
                throw notesFailure("ملف الملاحظات غير صالح.")
            }
            val db = requireDatabase()
            checkedWrite {
                db.beginTransaction()
                try {
                    for (row in rows) {
                        val local = findLoaded(row.surah, row.ayah, row.token)
                        if (local == null || local.updatedAt < row.updatedAt) write(db, row, local != null)
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            }
            reload()
        } finally {
            temporary.delete()
            File(temporary.path + "-wal").delete()
            File(temporary.path + "-shm").delete()
        }
    }

    private suspend fun <T> ioLocked(block: () -> T): T = withContext(Dispatchers.IO) {
        mutex.withLock { block() }
    }

    private fun ensureLoaded(): List<QiraatNote> {
        failure?.let { throw it }
        notes?.let { return it }
        val db = try {
            databaseFile.parentFile?.mkdirs()
            open(databaseFile, readOnly = false)
        } catch (error: Throwable) {
            throw fail(error)
        }
        database = db
        try {
            db.execSQL("PRAGMA foreign_keys = ON")
            db.enableWriteAheadLogging()
            when {
                db.version > SCHEMA_VERSION -> throw notesFailure("إصدار قاعدة الملاحظات أحدث من التطبيق.")
                db.version == 0 -> {
                    db.beginTransaction()
                    try {
                        db.execSQL(
                            """
                            CREATE TABLE qiraat_notes (
                                id TEXT PRIMARY KEY NOT NULL,
                                surah INTEGER NOT NULL CHECK(surah BETWEEN 1 AND 114),
                                ayah INTEGER NOT NULL CHECK(ayah BETWEEN 1 AND 286),
                                token INTEGER NOT NULL CHECK(token > 0),
                                page INTEGER NOT NULL CHECK(page BETWEEN 1 AND 604),
                                favorite INTEGER NOT NULL CHECK(favorite IN (0, 1)),
                                note TEXT NOT NULL,
                                created_at INTEGER NOT NULL,
                                updated_at INTEGER NOT NULL,
                                UNIQUE(surah, ayah, token)
                            )
                            """.trimIndent()
                        )
                        db.version = SCHEMA_VERSION
                        db.setTransactionSuccessful()
                    } finally {
                        db.endTransaction()
                    }
                }
            }
            return checkedRead { readAll(db, skipInvalid = true) }.also { notes = it }
        } catch (error: Throwable) {
            throw fail(error)
        }
    }

    private fun open(file: File, readOnly: Boolean): SQLiteDatabase {
        val flags = if (readOnly) SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS else
            SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.CREATE_IF_NECESSARY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
        return SQLiteDatabase.openDatabase(file.path, null, flags, preserveCorruptFile)
    }

    private fun findLoaded(surah: Int, ayah: Int, token: Int): QiraatNote? =
        ensureLoaded().firstOrNull { it.surah == surah && it.ayah == ayah && it.token == token }

    private fun save(
        page: Int,
        surah: Int,
        ayah: Int,
        token: Int,
        favorite: Boolean,
        text: String,
    ): QiraatNote? {
        if (page !in 1..604 || surah !in 1..114 || ayah !in 1..286 || token <= 0 || '\u0000' in text) {
            throw notesFailure("موضع الكلمة أو الملاحظة غير صالح.")
        }
        val old = findLoaded(surah, ayah, token)
        if (!favorite && text.trim().isEmpty()) {
            if (old != null) deleteBlocking(old.id)
            return null
        }
        val now = Instant.ofEpochMilli(System.currentTimeMillis())
        val row = QiraatNote(
            id = old?.id ?: UUID.randomUUID().toString().uppercase(Locale.US),
            surah = surah,
            ayah = ayah,
            token = token,
            page = page,
            favorite = favorite,
            note = text,
            createdAt = old?.createdAt ?: now,
            updatedAt = now,
        )
        val db = requireDatabase()
        checkedWrite { write(db, row, old != null) }
        reload()
        return row
    }

    private fun deleteBlocking(id: String) {
        val db = requireDatabase()
        checkedWrite { db.delete("qiraat_notes", "id = ?", arrayOf(id)) }
        reload()
    }

    private fun write(db: SQLiteDatabase, row: QiraatNote, update: Boolean) {
        if (update) {
            db.execSQL(
                "UPDATE qiraat_notes SET page = ?, favorite = ?, note = ?, updated_at = ? WHERE surah = ? AND ayah = ? AND token = ?",
                arrayOf<Any>(row.page, if (row.favorite) 1 else 0, row.note, row.updatedAt.toEpochMilli(),
                    row.surah, row.ayah, row.token),
            )
        } else {
            // As on iOS, an unreadable row left on this word (skipped when loading) is replaced.
            db.delete("qiraat_notes", "surah = ? AND ayah = ? AND token = ?",
                arrayOf("${row.surah}", "${row.ayah}", "${row.token}"))
            db.execSQL(
                "INSERT INTO qiraat_notes (id, surah, ayah, token, page, favorite, note, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                arrayOf(row.id, row.surah, row.ayah, row.token, row.page, if (row.favorite) 1 else 0, row.note,
                    row.createdAt.toEpochMilli(), row.updatedAt.toEpochMilli()),
            )
        }
    }

    private fun reload() {
        val db = requireDatabase()
        notes = checkedRead { readAll(db, skipInvalid = true) }
    }

    private fun readAll(db: SQLiteDatabase, skipInvalid: Boolean = false): List<QiraatNote> = db.rawQuery(
        "SELECT id, surah, ayah, token, page, favorite, note, created_at, updated_at FROM qiraat_notes ORDER BY page, surah, ayah, token",
        null,
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                val row = runCatching {
                val id = cursor.getString(0) ?: throw notesFailure()
                val surah = cursor.getInt(1)
                val ayah = cursor.getInt(2)
                val token = cursor.getInt(3)
                val page = cursor.getInt(4)
                val favorite = cursor.getInt(5)
                val text = cursor.getString(6) ?: throw notesFailure()
                val created = cursor.getLong(7)
                val updated = cursor.getLong(8)
                if (UUID.fromString(id).toString().uppercase(Locale.US) != id.uppercase(Locale.US) ||
                    surah !in 1..114 || ayah !in 1..286 || token <= 0 || page !in 1..604 || favorite !in 0..1 ||
                    '\u0000' in text
                ) throw notesFailure()
                QiraatNote(id, surah, ayah, token, page, favorite == 1, text,
                    Instant.ofEpochMilli(created), Instant.ofEpochMilli(updated))
                }
                row.onSuccess(::add).onFailure { if (!skipInvalid) throw notesFailure() }
            }
        }
    }

    private fun requireDatabase(): SQLiteDatabase {
        ensureLoaded()
        return database ?: throw notesFailure(failure?.message)
    }

    private fun <T> checkedRead(block: () -> T): T = try {
        block()
    } catch (error: Throwable) {
        throw fail(error)
    }

    private fun <T> checkedWrite(block: () -> T): T = try {
        block()
    } catch (error: Throwable) {
        throw error as? QiraatNotesException ?: notesFailure()
    }

    private fun fail(error: Throwable): QiraatNotesException {
        val remembered = error as? QiraatNotesException ?: notesFailure()
        failure = remembered
        notes = null
        runCatching { database?.close() }
        database = null
        return remembered
    }

    override fun close() {
        runCatching { database?.close() }
        database = null
        notes = null
    }
}

class QiraatNotesException(message: String? = null) : Exception(
    message ?: "تعذر قراءة الملاحظات أو حفظها. أعد المحاولة.",
)

private fun notesFailure(message: String? = null) = QiraatNotesException(message)
