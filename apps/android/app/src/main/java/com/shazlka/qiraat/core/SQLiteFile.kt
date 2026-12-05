package com.shazlka.qiraat.core

import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** Validates and replaces a live SQLite file without risking the previous database. */
object SQLiteFile {
    private val magic = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    fun validate(file: File, requiredTables: Set<String>) {
        require(file.isFile && file.length() >= 100L) { "Not a SQLite database" }
        require(file.inputStream().use { input ->
            val header = ByteArray(magic.size)
            input.read(header) == magic.size && header.contentEquals(magic)
        }) {
            "Not a SQLite database"
        }
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { candidate ->
            val tables = candidate.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { cursor ->
                buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }
            }
            require(tables.containsAll(requiredTables)) { "Missing required tables: ${(requiredTables - tables).sorted()}" }
            val integrity = candidate.rawQuery("PRAGMA quick_check", null).use { cursor ->
                cursor.moveToFirst() && cursor.getString(0) == "ok" && !cursor.moveToNext()
            }
            require(integrity) { "SQLite integrity check failed" }
            val foreignKeyViolation = candidate.rawQuery("PRAGMA foreign_key_check", null).use { it.moveToFirst() }
            require(!foreignKeyViolation) { "SQLite foreign key check failed" }
        }
    }

    fun checkpointTruncate(database: SQLiteDatabase) {
        val result = database.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { cursor ->
            check(cursor.moveToFirst()) { "wal_checkpoint returned no result" }
            Triple(cursor.getInt(0), cursor.getInt(1), cursor.getInt(2))
        }
        check(result.first == 0 && result.second == result.third) { "wal_checkpoint was busy" }
    }

    fun replaceContents(
        target: File,
        bytes: ByteArray,
        requiredTables: Set<String>,
        checkpoint: () -> Unit,
        close: () -> Unit,
        reopen: () -> Unit,
    ) {
        val parent = requireNotNull(target.parentFile)
        val staged = File(parent, ".${target.name}.staged-${UUID.randomUUID()}")
        val previous = File(parent, ".${target.name}.previous-${UUID.randomUUID()}")
        var keepPrevious = false
        try {
            staged.writeBytes(bytes)
            validate(staged, requiredTables)
            checkpoint()
            target.copyTo(previous, overwrite = true)
            close()
            try {
                removeSidecars(target)
                Files.move(staged.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                reopen()
            } catch (replacementFailure: Throwable) {
                try {
                    removeSidecars(target)
                    Files.move(previous.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                    reopen()
                } catch (recoveryFailure: Throwable) {
                    keepPrevious = previous.exists()
                    replacementFailure.addSuppressed(recoveryFailure)
                }
                throw replacementFailure
            }
        } finally {
            staged.delete()
            if (!keepPrevious) previous.delete()
            removeSidecars(staged)
            if (!keepPrevious) removeSidecars(previous)
        }
    }

    private fun removeSidecars(file: File) {
        for (suffix in listOf("-wal", "-shm")) {
            val sidecar = File(file.path + suffix)
            check(!sidecar.exists() || sidecar.delete()) { "Could not remove ${sidecar.name}" }
        }
    }
}
