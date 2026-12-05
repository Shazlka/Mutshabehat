package com.shazlka.qiraat.core

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class QiraatNotesStoreTest {
    private lateinit var file: File
    private var store: QiraatNotesStore? = null

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        file = File(context.cacheDir, "qiraat-notes-${System.nanoTime()}.sqlite")
        store = QiraatNotesStore.at(file)
    }

    @After
    fun tearDown() {
        store?.close()
        file.delete()
        File(file.path + "-wal").delete()
        File(file.path + "-shm").delete()
    }

    @Test
    fun saveAndReopenUsesIosCompatibleIdentityAndValues() = runBlocking {
        val saved = store!!.setNote("ملاحظة", page = 2, surah = 2, ayah = 3, token = 7)!!
        assertTrue(saved.id.matches(Regex("[0-9A-F]{8}-[0-9A-F]{4}-4[0-9A-F]{3}-[89AB][0-9A-F]{3}-[0-9A-F]{12}")))
        store!!.close()

        store = QiraatNotesStore.at(file)
        assertEquals(saved, store!!.note(2, 3, 7))
    }

    @Test
    fun favoriteTogglesWithoutChangingThePersonalNote() = runBlocking {
        store!!.setNote("ثابتة", page = 1, surah = 1, ayah = 1, token = 1)
        assertTrue(store!!.setFavorite(true, 1, 1, 1, 1)!!.favorite)

        val toggledOff = store!!.setFavorite(false, 1, 1, 1, 1)!!
        assertFalse(toggledOff.favorite)
        assertEquals("ثابتة", toggledOff.note)
    }

    @Test
    fun clearingNoteDeletesOnlyTheNoteWhileFavoriteRemains() = runBlocking {
        store!!.setFavorite(true, page = 604, surah = 114, ayah = 6, token = 3)
        store!!.setNote("سأحذفها", page = 604, surah = 114, ayah = 6, token = 3)

        val remaining = store!!.setNote("", page = 604, surah = 114, ayah = 6, token = 3)!!
        assertTrue(remaining.favorite)
        assertEquals("", remaining.note)
    }

    @Test
    fun corruptFileIsPreservedAndAllWritesStayBlocked() = runBlocking {
        store!!.close()
        val corrupt = "not a sqlite database\u0000personal bytes".toByteArray()
        file.writeBytes(corrupt)
        store = QiraatNotesStore.at(file)

        assertThrows(QiraatNotesException::class.java) {
            runBlocking { store!!.note(1, 1, 1) }
        }
        assertArrayEquals(corrupt, file.readBytes())
        assertThrows(QiraatNotesException::class.java) {
            runBlocking { store!!.setFavorite(true, 1, 1, 1, 1) }
        }
        assertArrayEquals(corrupt, file.readBytes())
    }

    @Test
    fun oneUnreadableRowDoesNotHideTheOtherNotesAndItsWordCanBeSavedAgain() = runBlocking {
        store!!.setNote("سليمة", page = 1, surah = 1, ayah = 1, token = 1)
        store!!.close()
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS).use {
            it.execSQL("INSERT INTO qiraat_notes VALUES ('not-a-uuid', 1, 1, 2, 1, 1, 'x', 1, 1)")
        }
        store = QiraatNotesStore.at(file)

        assertEquals("سليمة", store!!.note(1, 1, 1)!!.note)
        assertNull(store!!.note(1, 1, 2))
        assertEquals("جديدة", store!!.setNote("جديدة", 1, 1, 1, 2)!!.note)
    }

    @Test
    fun importMergesNewerRowsAndKeepsLocalOnes() = runBlocking {
        val other = File(file.parentFile, "other-${System.nanoTime()}.sqlite")
        val source = QiraatNotesStore.at(other)
        source.setNote("قديمة", page = 1, surah = 1, ayah = 1, token = 1)
        source.setNote("من الملف", page = 1, surah = 1, ayah = 1, token = 2)
        val bytes = source.exportDatabase()
        source.close()
        Thread.sleep(5)
        store!!.setNote("أحدث", page = 1, surah = 1, ayah = 1, token = 1)
        store!!.setNote("محلية", page = 1, surah = 1, ayah = 1, token = 3)

        store!!.importDatabase(bytes)

        assertEquals("أحدث", store!!.note(1, 1, 1)!!.note)
        assertEquals("من الملف", store!!.note(1, 1, 2)!!.note)
        assertEquals("محلية", store!!.note(1, 1, 3)!!.note)
        assertThrows(QiraatNotesException::class.java) { runBlocking { store!!.importDatabase(ByteArray(64) { 1 }) } }
        assertEquals("محلية", store!!.note(1, 1, 3)!!.note)
        other.delete()
        Unit
    }
}
