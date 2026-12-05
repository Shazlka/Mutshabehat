package com.shazlka.qiraat.mutshabehat

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class MutshabehatStoreTest {
    @Test fun opensInWalModeAndPersistsRowsAfterClose() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.cacheDir, "mut-wal-${System.nanoTime()}.sqlite")
        SQLiteMutshabehatStore.open(file).use {
            it.save(PersonalGroup(id = "wal", title = "محفوظ"))
            assertTrue(File(file.path + "-wal").exists())
        }

        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            assertEquals("محفوظ", db.rawQuery("SELECT title FROM groups WHERE id='wal'", null).use { it.moveToFirst(); it.getString(0) })
        }
        file.delete()
    }

    @Test fun transactionalCRUDAndLiteralSearch() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.cacheDir, "mut-${System.nanoTime()}.sqlite")
        val store = SQLiteMutshabehatStore.open(file)
        val group = PersonalGroup(title = "100% نور", verses = listOf(PersonalVerse(surah = "الكهف", ayah = 1, parts = listOf(PersonalPart(text = "الحمد لله")))))
        store.save(group)
        assertEquals("100% نور", store.group(group.id)?.title)
        assertEquals(1, store.groups("%").size)
        assertTrue(store.groups("_").isEmpty())
        store.toggleFavorite(group.id)
        assertTrue(store.group(group.id)!!.favorite)
        store.delete(group.id)
        assertNull(store.group(group.id))
        store.close(); file.delete()
    }

    @Test fun savePreservesColumnsUnknownToThisAppVersion() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.cacheDir, "mut-future-${System.nanoTime()}.sqlite")
        val store = SQLiteMutshabehatStore.open(file)
        val group = PersonalGroup(id = "future", title = "قبل")
        store.save(group)
        store.close()

        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("ALTER TABLE groups ADD COLUMN future_value TEXT")
            db.execSQL("UPDATE groups SET future_value='keep-me' WHERE id='future'")
        }

        val reopened = SQLiteMutshabehatStore.open(file)
        reopened.save(reopened.group("future")!!.copy(title = "بعد"))
        reopened.close()

        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT title,future_value FROM groups WHERE id='future'", null).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("بعد", cursor.getString(0))
                assertEquals("keep-me", cursor.getString(1))
            }
        }
        file.delete()
    }

    @Test fun editorSaveOfAStoredGroupKeepsEveryFieldRowAndUnknownColumn() = withStore { open ->
        val first = PersonalVerse(id = "v1", surah = "البقرة", ayah = 1, label = "وسم", parts = listOf(PersonalPart("p1", "diff2", "أ"), PersonalPart("p2", "mystery", "ب", 1)))
        val blank = PersonalVerse(id = "v2", surah = "", ayah = 7, sortOrder = 1)
        val stored = PersonalGroup(id = "g", title = "ع", color = "#123456", status = "locked", favorite = true, completed = true,
            note = "n", unote = "u", createdAt = "2026-01-01T00:00:00Z", verses = listOf(first, blank))
        open { it.save(stored) }
        sql("ALTER TABLE groups ADD COLUMN x TEXT", "ALTER TABLE verses ADD COLUMN x TEXT", "ALTER TABLE parts ADD COLUMN x TEXT",
            "UPDATE groups SET x='g'", "UPDATE verses SET x=id", "UPDATE parts SET x=id")
        open { store ->
            val loaded = store.group("g")!!
            store.save(mergeGroupEdits(loaded, loaded.id, loaded.title, loaded.color, loaded.status, loaded.favorite,
                loaded.completed, loaded.note, loaded.unote, loaded.verses.swapped(0, 1)))
            store.toggleFavorite("g")
            val after = store.group("g")!!
            assertEquals(listOf("v2", "v1"), after.verses.map { it.id })
            assertEquals(loaded.verses.first { it.id == "v1" }.parts, after.verses[1].parts)
            assertEquals(loaded.copy(favorite = false, verses = emptyList(), updatedAt = null), after.copy(verses = emptyList(), updatedAt = null))
            assertEquals("وسم", after.verses[1].label)
        }
        assertEquals("g", scalar("SELECT x FROM groups"))
        assertEquals("v1,v2", scalar("SELECT group_concat(x) FROM (SELECT x FROM verses ORDER BY id)"))
        assertEquals("p1,p2", scalar("SELECT group_concat(x) FROM (SELECT x FROM parts ORDER BY id)"))
    }

    @Test fun saveRemovesOnlyDeletedRowsAndLeavesOtherGroupsAlone() = withStore { open ->
        val other = PersonalGroup(id = "other", title = "o", verses = listOf(PersonalVerse(id = "ov", parts = listOf(PersonalPart("op", text = "x")))))
        val group = PersonalGroup(id = "g", title = "g", verses = listOf(
            PersonalVerse(id = "v1", parts = listOf(PersonalPart("p1", text = "a"))),
            PersonalVerse(id = "v2", parts = listOf(PersonalPart("p2", text = "b"))),
        ))
        open { store ->
            store.save(other); store.save(group)
            store.save(group.copy(verses = listOf(group.verses[1])))
            assertEquals(listOf("v2"), store.group("g")!!.verses.map { it.id })
            assertEquals(listOf("op"), store.group("other")!!.verses.single().parts.map { it.id })
        }
        assertEquals("op,p2", scalar("SELECT group_concat(id) FROM (SELECT id FROM parts ORDER BY id)"))
    }

    @Test fun rejectedSaveChangesNothing() = withStore { open ->
        val other = PersonalGroup(id = "other", title = "o", verses = listOf(PersonalVerse(id = "ov")))
        val group = PersonalGroup(id = "g", title = "g", verses = listOf(PersonalVerse(id = "v", parts = listOf(PersonalPart("p", text = "a")))))
        open { store ->
            store.save(other); store.save(group)
            val duplicated = group.copy(title = "changed", verses = group.verses + group.verses)
            assertTrue(runCatching { store.save(duplicated) }.isFailure)
            val stolen = group.copy(title = "changed", verses = listOf(PersonalVerse(id = "ov")))
            assertTrue(runCatching { store.save(stolen) }.isFailure)
            assertEquals("g", store.group("g")!!.title)
            assertEquals(listOf("p"), store.group("g")!!.verses.single().parts.map { it.id })
            assertEquals(listOf("ov"), store.group("other")!!.verses.map { it.id })
        }
    }

    private lateinit var databaseFile: File

    private fun withStore(body: (((SQLiteMutshabehatStore) -> Unit) -> Unit) -> Unit) {
        databaseFile = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "mut-save-${System.nanoTime()}.sqlite")
        try {
            body { action -> SQLiteMutshabehatStore.open(databaseFile).use(action) }
        } finally {
            databaseFile.delete()
        }
    }

    private fun sql(vararg statements: String) =
        SQLiteDatabase.openDatabase(databaseFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { db -> statements.forEach(db::execSQL) }

    private fun scalar(query: String): String? = SQLiteDatabase.openDatabase(databaseFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
        db.rawQuery(query, null).use { if (it.moveToFirst()) it.getString(0) else null }
    }
}
