package com.shazlka.qiraat.mutshabehat

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.shazlka.qiraat.core.SQLiteFile
import java.io.Closeable
import java.io.File
import java.time.Instant
import java.util.UUID

data class MutshabehatMergeSummary(
    val added: Int,
    val updated: Int,
    val skipped: Int,
)

interface MutshabehatStore {
    fun groups(query: String = "", surah: String? = null): List<PersonalGroup>
    fun group(id: String): PersonalGroup?
    fun save(group: PersonalGroup)
    fun delete(id: String)
    fun toggleFavorite(id: String)
    fun exportDatabase(): ByteArray = throw UnsupportedOperationException("Mutshabehat database export is not supported")
    fun exportDatabaseFile(destFile: File): File = throw UnsupportedOperationException("Mutshabehat database export is not supported")
    fun importDatabase(bytes: ByteArray): Unit = throw UnsupportedOperationException("Mutshabehat database import is not supported")
    fun mergeDatabase(sourceFile: File): MutshabehatMergeSummary = throw UnsupportedOperationException("Mutshabehat database merge is not supported")
}

class SQLiteMutshabehatStore private constructor(
    private val databaseFile: File,
    private var db: SQLiteDatabase,
    private val reopenDatabase: (File) -> SQLiteDatabase = { openConfigured(it, create = false) },
) : MutshabehatStore, Closeable {
    companion object {
        private const val ASSET = "data/mutshabehat.sqlite"
        private const val NAME = "mutshabehat.sqlite"
        val REQUIRED_TABLES: Set<String> = setOf("groups", "verses", "parts", "automated_groups")

        fun open(context: Context): SQLiteMutshabehatStore {
            val target = File(context.noBackupFilesDir, NAME)
            if (!target.exists() || target.length() == 0L) {
                val temporary = File(target.parentFile, "$NAME.tmp")
                context.assets.open(ASSET).use { input -> temporary.outputStream().use(input::copyTo) }
                if (!temporary.renameTo(target)) { temporary.copyTo(target, overwrite = true); temporary.delete() }
            }
            return open(target)
        }

        fun open(file: File): SQLiteMutshabehatStore =
            SQLiteMutshabehatStore(file, openConfigured(file, create = true))

        internal fun openForTest(file: File, reopenDatabase: (File) -> SQLiteDatabase): SQLiteMutshabehatStore =
            SQLiteMutshabehatStore(file, openConfigured(file, create = true), reopenDatabase)

        private fun openConfigured(file: File, create: Boolean): SQLiteDatabase {
            val database = if (create) {
                SQLiteDatabase.openOrCreateDatabase(file, null)
            } else {
                SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE)
            }
            try {
                check(database.enableWriteAheadLogging()) { "Could not enable WAL for mutshabehat database" }
                database.execSQL("PRAGMA foreign_keys=ON")
                if (create) {
                    database.execSQL("CREATE TABLE IF NOT EXISTS groups(id TEXT PRIMARY KEY,title TEXT NOT NULL,color TEXT,status TEXT,favorite INTEGER DEFAULT 0,completed INTEGER DEFAULT 0,note TEXT,unote TEXT,created_at TEXT,updated_at TEXT)")
                    database.execSQL("CREATE TABLE IF NOT EXISTS verses(id TEXT PRIMARY KEY,group_id TEXT NOT NULL,surah TEXT,ayah INTEGER,label TEXT,sort_order INTEGER DEFAULT 0,FOREIGN KEY(group_id) REFERENCES groups(id) ON DELETE CASCADE)")
                    database.execSQL("CREATE TABLE IF NOT EXISTS parts(id TEXT PRIMARY KEY,verse_id TEXT NOT NULL,type TEXT NOT NULL,text TEXT NOT NULL,sort_order INTEGER DEFAULT 0,FOREIGN KEY(verse_id) REFERENCES verses(id) ON DELETE CASCADE)")
                    database.execSQL("CREATE TABLE IF NOT EXISTS automated_groups(id INTEGER PRIMARY KEY,legacy_id TEXT,title TEXT NOT NULL,color TEXT,surahs TEXT,payload TEXT NOT NULL,copied INTEGER DEFAULT 0)")
                }
                database.execSQL("CREATE TABLE IF NOT EXISTS group_deletions(group_id TEXT PRIMARY KEY, deleted_at TEXT NOT NULL)")
                database.execSQL("CREATE INDEX IF NOT EXISTS idx_verses_group ON verses(group_id)")
                database.execSQL("CREATE INDEX IF NOT EXISTS idx_parts_verse ON parts(verse_id)")
                return database
            } catch (failure: Throwable) {
                runCatching { database.close() }
                throw failure
            }
        }

        internal fun escapeLike(value: String) = value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
    }

    @Synchronized override fun groups(query: String, surah: String?): List<PersonalGroup> {
        val where = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (!surah.isNullOrBlank()) { where += "id IN (SELECT group_id FROM verses WHERE surah=?)"; args += surah }
        if (query.isNotBlank()) {
            where += "(title LIKE ? ESCAPE '\\' OR id IN (SELECT v.group_id FROM verses v JOIN parts p ON p.verse_id=v.id WHERE p.text LIKE ? ESCAPE '\\'))"
            val pattern = "%${escapeLike(query)}%"; args += pattern; args += pattern
        }
        val sql = "SELECT id,title,color,status,favorite,completed,note,unote,created_at,updated_at FROM groups" +
            (if (where.isEmpty()) "" else " WHERE ${where.joinToString(" AND ")}") + " ORDER BY favorite DESC,title ASC"
        return attach(readGroups(sql, args.toTypedArray()))
    }

    @Synchronized override fun group(id: String): PersonalGroup? = attach(readGroups(
        "SELECT id,title,color,status,favorite,completed,note,unote,created_at,updated_at FROM groups WHERE id=? LIMIT 1", arrayOf(id),
    )).firstOrNull()

    private fun readGroups(sql: String, args: Array<String>) = readGroupsFrom(db, sql, args)

    private fun readGroupsFrom(source: SQLiteDatabase, sql: String, args: Array<String>) = source.rawQuery(sql, args).use { cursor -> buildList {
        while (cursor.moveToNext()) add(PersonalGroup(
            id = cursor.getString(0), title = cursor.getString(1), color = cursor.getString(2) ?: "#55b94f",
            status = cursor.getString(3) ?: "draft", favorite = cursor.getInt(4) != 0, completed = cursor.getInt(5) != 0,
            note = cursor.getString(6), unote = cursor.getString(7), createdAt = cursor.getString(8), updatedAt = cursor.getString(9),
        ))
    } }

    private fun attach(groups: List<PersonalGroup>): List<PersonalGroup> = attachFrom(db, groups)

    private fun attachFrom(source: SQLiteDatabase, groups: List<PersonalGroup>): List<PersonalGroup> = groups.map { group ->
        val verses = source.rawQuery("SELECT id,surah,ayah,label,sort_order FROM verses WHERE group_id=? ORDER BY sort_order", arrayOf(group.id)).use { cursor -> buildList {
            while (cursor.moveToNext()) {
                val verseId = cursor.getString(0)
                val parts = source.rawQuery("SELECT id,type,text,sort_order FROM parts WHERE verse_id=? ORDER BY sort_order", arrayOf(verseId)).use { pc -> buildList {
                    while (pc.moveToNext()) add(PersonalPart(pc.getString(0), pc.getString(1) ?: "normal", pc.getString(2) ?: "", pc.getInt(3)))
                } }
                add(PersonalVerse(verseId, group.id, cursor.getString(1) ?: "", cursor.getInt(2), cursor.getString(3), cursor.getInt(4), parts))
            }
        } }
        group.copy(verses = verses)
    }

    @Synchronized override fun save(group: PersonalGroup) {
        transaction {
            val now = Instant.now().toString()
            db.delete("group_deletions", "group_id=?", arrayOf(group.id))
            val values = ContentValues().apply {
                put("id", group.id); put("title", group.title); put("color", group.color); put("status", group.status)
                put("favorite", if (group.favorite) 1 else 0); put("completed", if (group.completed) 1 else 0)
                put("note", group.note); put("unote", group.unote); put("created_at", group.createdAt ?: now); put("updated_at", now)
            }
            // Rows are updated in place (never REPLACE, never delete-and-reinsert) so columns this app version
            // does not know about survive on groups, verses and parts. Only rows removed by the editor are deleted.
            upsert("groups", values, group.id, "id=?", arrayOf(group.id))
            // A repeated id would make the second row silently overwrite the first one: refuse the whole save.
            require(group.verses.map { it.id }.toSet().size == group.verses.size) { "duplicate verse id" }
            val partIds = group.verses.flatMap { verse -> verse.parts.map { it.id } }
            require(partIds.toSet().size == partIds.size) { "duplicate part id" }
            val oldVerseIds = ids("SELECT id FROM verses WHERE group_id=?", group.id)
            val oldPartIds = ids("SELECT p.id FROM parts p JOIN verses v ON v.id=p.verse_id WHERE v.group_id=?", group.id)
            (oldPartIds - partIds.toSet()).forEach { db.delete("parts", "id=?", arrayOf(it)) }
            group.verses.forEachIndexed { vi, verse ->
                val verseValues = ContentValues().apply {
                    put("id", verse.id); put("group_id", group.id); put("surah", verse.surah); put("ayah", verse.ayah); put("label", verse.label); put("sort_order", vi)
                }
                // An id owned by another group is not updated here, so the insert fails and nothing is changed.
                upsert("verses", verseValues, verse.id, "id=? AND group_id=?", arrayOf(verse.id, group.id), verse.id in oldVerseIds)
                verse.parts.forEachIndexed { pi, part ->
                    val partValues = ContentValues().apply {
                        put("id", part.id); put("verse_id", verse.id); put("type", part.type); put("text", part.text); put("sort_order", pi)
                    }
                    upsert("parts", partValues, part.id, "id=?", arrayOf(part.id), part.id in oldPartIds)
                }
            }
            (oldVerseIds - group.verses.map { it.id }.toSet()).forEach { db.delete("verses", "id=?", arrayOf(it)) }
        }
    }

    private fun ids(sql: String, groupId: String): Set<String> = db.rawQuery(sql, arrayOf(groupId)).use { cursor ->
        buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }
    }

    private fun upsert(table: String, values: ContentValues, id: String, where: String, args: Array<String>, exists: Boolean = true) {
        if (!exists || db.update(table, values, where, args) == 0) db.insertOrThrow(table, null, values)
    }

    @Synchronized override fun delete(id: String) {
        transaction {
            deleteChildren(id); db.delete("groups", "id=?", arrayOf(id))
            db.insertWithOnConflict("group_deletions", null, ContentValues().apply { put("group_id", id); put("deleted_at", Instant.now().toString()) }, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    @Synchronized override fun toggleFavorite(id: String) {
        db.execSQL("UPDATE groups SET favorite=CASE favorite WHEN 1 THEN 0 ELSE 1 END,updated_at=? WHERE id=?", arrayOf(Instant.now().toString(), id))
    }

    @Synchronized override fun exportDatabase(): ByteArray {
        val temp = File.createTempFile("qiraat-mutshabehat-export-", ".sqlite", databaseFile.parentFile)
        return try {
            exportDatabaseFile(temp).readBytes()
        } finally {
            temp.delete()
            File(temp.path + "-wal").delete()
            File(temp.path + "-shm").delete()
        }
    }

    @Synchronized override fun exportDatabaseFile(destFile: File): File {
        destFile.parentFile?.mkdirs()
        File(destFile.path + "-wal").delete()
        File(destFile.path + "-shm").delete()
        val vacuumFile = File(destFile.parentFile ?: databaseFile.parentFile, ".${destFile.name}.vacuum-${UUID.randomUUID()}")
        val escaped = vacuumFile.absolutePath.replace("'", "''")
        val vacuumed = runCatching {
            if (vacuumFile.exists()) vacuumFile.delete()
            db.execSQL("VACUUM INTO '$escaped'")
            vacuumFile.isFile && vacuumFile.length() > 0L
        }.getOrDefault(false)
        if (vacuumed) {
            try {
                vacuumFile.copyTo(destFile, overwrite = true)
            } finally {
                vacuumFile.delete()
            }
            return destFile
        }
        vacuumFile.delete()

        val checkpoint = db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE);", null).use { cursor ->
            check(cursor.moveToFirst()) { "wal_checkpoint returned no result" }
            Triple(cursor.getInt(0), cursor.getInt(1), cursor.getInt(2))
        }
        if (checkpoint.first == 0 && checkpoint.second == checkpoint.third) {
            databaseFile.copyTo(destFile, overwrite = true)
            return destFile
        }

        // A busy reader can prevent checkpointing. Copy main file + WAL together under a transaction,
        // then checkpoint the copy so callers receive one self-contained SQLite file.
        db.beginTransaction()
        try {
            databaseFile.copyTo(destFile, overwrite = true)
            val sourceWal = File(databaseFile.path + "-wal")
            if (sourceWal.isFile) sourceWal.copyTo(File(destFile.path + "-wal"), overwrite = true)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        SQLiteDatabase.openDatabase(destFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { copy ->
            SQLiteFile.checkpointTruncate(copy)
        }
        File(destFile.path + "-wal").delete()
        File(destFile.path + "-shm").delete()
        return destFile
    }

    /**
     * Replaces the whole Mutshabehat database after validating with [SQLiteFile.validate].
     * On any failure, the previous database is restored untouched.
     */
    @Synchronized override fun importDatabase(bytes: ByteArray) {
        SQLiteFile.replaceContents(
            target = databaseFile,
            bytes = bytes,
            requiredTables = REQUIRED_TABLES,
            checkpoint = { SQLiteFile.checkpointTruncate(db) },
            close = { db.close() },
            reopen = { db = reopenDatabase(databaseFile) },
        )
    }

    /**
     * Folds another Mutshabehat database into this one without deleting any existing personal group,
     * matching iOS `MutshabehatDatabase.mergeDatabase(from:)`.
     * Validates [sourceFile] with [SQLiteFile.validate] before touching anything; any failure rolls back completely.
     */
    @Synchronized override fun mergeDatabase(sourceFile: File): MutshabehatMergeSummary {
        require(!sourceFile.path.contains('\u0000')) { "Invalid database path" }
        SQLiteFile.validate(sourceFile, REQUIRED_TABLES)
        return SQLiteDatabase.openDatabase(sourceFile.path, null, SQLiteDatabase.OPEN_READONLY).use { source ->
            mergeFromValidated(source)
        }
    }

    private fun mergeFromValidated(source: SQLiteDatabase): MutshabehatMergeSummary = transaction {
        db.execSQL("CREATE TABLE IF NOT EXISTS group_deletions(group_id TEXT PRIMARY KEY, deleted_at TEXT NOT NULL)")
        if (hasTable(source, "group_deletions")) {
            source.rawQuery("SELECT group_id, COALESCE(deleted_at, '') FROM group_deletions", null).use { cursor ->
                while (cursor.moveToNext()) {
                    val groupId = cursor.getString(0) ?: continue
                    val deletedAt = cursor.getString(1) ?: ""
                    db.insertWithOnConflict(
                        "group_deletions",
                        null,
                        ContentValues().apply {
                            put("group_id", groupId)
                            put("deleted_at", deletedAt)
                        },
                        SQLiteDatabase.CONFLICT_IGNORE,
                    )
                }
            }
        }

        val deletedIds = db.rawQuery("SELECT group_id FROM group_deletions", null).use { cursor ->
            buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }
        val localUpdatedAt = db.rawQuery("SELECT id, updated_at FROM groups", null).use { cursor ->
            buildMap {
                while (cursor.moveToNext()) {
                    put(cursor.getString(0), if (cursor.isNull(1)) null else cursor.getString(1))
                }
            }
        }
        val sourceGroups = attachFrom(
            source,
            readGroupsFrom(
                source,
                "SELECT id,title,color,status,favorite,completed,note,unote,created_at,updated_at FROM groups",
                emptyArray(),
            ),
        )

        var added = 0
        var updated = 0
        var skipped = 0
        for (incoming in sourceGroups) {
            if (incoming.id in deletedIds) {
                skipped++
                continue
            }
            val existsLocally = incoming.id in localUpdatedAt
            if (existsLocally && !isNewerTimestamp(incoming.updatedAt, localUpdatedAt[incoming.id])) {
                skipped++
                continue
            }
            val groupValues = ContentValues().apply {
                put("id", incoming.id)
                put("title", incoming.title)
                put("color", incoming.color)
                put("status", incoming.status)
                put("favorite", if (incoming.favorite) 1 else 0)
                put("completed", if (incoming.completed) 1 else 0)
                put("note", incoming.note)
                put("unote", incoming.unote)
                put("created_at", incoming.createdAt)
                put("updated_at", incoming.updatedAt)
            }
            if (existsLocally) {
                deleteChildren(incoming.id)
                db.update("groups", groupValues, "id=?", arrayOf(incoming.id))
                updated++
            } else {
                db.insertOrThrow("groups", null, groupValues)
                added++
            }
            for (verse in incoming.verses) {
                val verseValues = ContentValues().apply {
                    put("id", verse.id)
                    put("group_id", incoming.id)
                    put("surah", verse.surah)
                    put("ayah", verse.ayah)
                    put("label", verse.label)
                    put("sort_order", verse.sortOrder)
                }
                db.insertOrThrow("verses", null, verseValues)
                for (part in verse.parts) {
                    val partValues = ContentValues().apply {
                        put("id", part.id)
                        put("verse_id", verse.id)
                        put("type", part.type)
                        put("text", part.text)
                        put("sort_order", part.sortOrder)
                    }
                    db.insertOrThrow("parts", null, partValues)
                }
            }
        }

        if (hasTable(source, "automated_groups")) {
            val localCopied = db.rawQuery("SELECT id, COALESCE(copied, 0) FROM automated_groups", null).use { cursor ->
                buildMap { while (cursor.moveToNext()) put(cursor.getInt(0), cursor.getInt(1)) }
            }
            source.rawQuery("SELECT id, legacy_id, title, color, surahs, payload, COALESCE(copied, 0) FROM automated_groups", null).use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getInt(0)
                    val copied = maxOf(cursor.getInt(6), localCopied[id] ?: 0)
                    val values = ContentValues().apply {
                        put("id", id)
                        put("legacy_id", cursor.getString(1))
                        put("title", cursor.getString(2))
                        put("color", cursor.getString(3))
                        put("surahs", cursor.getString(4))
                        put("payload", cursor.getString(5))
                        put("copied", copied)
                    }
                    db.insertWithOnConflict("automated_groups", null, values, SQLiteDatabase.CONFLICT_REPLACE)
                }
            }
        }

        MutshabehatMergeSummary(added = added, updated = updated, skipped = skipped)
    }

    private fun hasTable(source: SQLiteDatabase, name: String): Boolean =
        source.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name=? LIMIT 1", arrayOf(name))
            .use { it.moveToFirst() }

    private fun isNewerTimestamp(candidate: String?, existing: String?): Boolean =
        db.rawQuery(
            "SELECT CASE WHEN COALESCE(julianday(?), 0) > COALESCE(julianday(?), 0) THEN 1 ELSE 0 END",
            arrayOf(candidate ?: "", existing ?: ""),
        ).use { it.moveToFirst() && it.getInt(0) != 0 }

    private fun deleteChildren(id: String) {
        db.execSQL("DELETE FROM parts WHERE verse_id IN (SELECT id FROM verses WHERE group_id=?)", arrayOf(id))
        db.delete("verses", "group_id=?", arrayOf(id))
    }

    private inline fun <T> transaction(body: () -> T): T {
        db.beginTransaction()
        try {
            val result = body()
            db.setTransactionSuccessful()
            return result
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized override fun close() = db.close()
}
