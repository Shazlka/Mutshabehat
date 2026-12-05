package com.shazlka.qiraat.memorization

import android.database.sqlite.SQLiteDatabase
import java.io.File
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MemorizationReadFailureTest {
    @Test
    fun `a failed read on a healthy database is not reported as empty progress`() {
        val file = File.createTempFile("memo-read", ".sqlite").apply { delete() }
        SQLiteMemorizationDatabase.open(file).use { database ->
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use {
                it.execSQL("DROP TABLE memorization_ayahs;")
            }
            assertThrows(Exception::class.java) { database.loadRecords() }
        }
    }
}
