package com.shazlka.qiraat.core

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SQLiteFileTest {
    @Test
    fun failedReopenRestoresThePreviousDatabase() {
        val dir = ApplicationProvider.getApplicationContext<Context>().cacheDir
        val target = File(dir, "sqlite-file-target-${System.nanoTime()}.sqlite")
        val replacement = File(dir, "sqlite-file-replacement-${System.nanoTime()}.sqlite")
        fun create(file: File, value: String) = SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE required(value TEXT NOT NULL)")
            db.execSQL("INSERT INTO required VALUES (?)", arrayOf(value))
        }
        create(target, "previous")
        create(replacement, "replacement")
        var live = SQLiteDatabase.openDatabase(target.path, null, SQLiteDatabase.OPEN_READWRITE)
        var reopenCount = 0
        try {
            val failure = runCatching {
                SQLiteFile.replaceContents(
                    target, replacement.readBytes(), setOf("required"),
                    checkpoint = { SQLiteFile.checkpointTruncate(live) },
                    close = { live.close() },
                    reopen = {
                        reopenCount++
                        if (reopenCount == 1) error("synthetic reopen failure")
                        live = SQLiteDatabase.openDatabase(target.path, null, SQLiteDatabase.OPEN_READWRITE)
                    },
                )
            }.exceptionOrNull()
            assertTrue(failure?.message?.contains("synthetic") == true)
            assertEquals("previous", live.rawQuery("SELECT value FROM required", null).use { it.moveToFirst(); it.getString(0) })
        } finally {
            live.close()
            target.delete()
            replacement.delete()
        }
    }
}
