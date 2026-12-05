package com.shazlka.qiraat.mutshabehat

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.shazlka.qiraat.core.SQLiteFile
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

    @Test fun exportDatabaseProducesValidSelfContainedCopyIncludingWalWrites() = withStore { open ->
        val exportedFile = File(databaseFile.parentFile, "mut-export-${System.nanoTime()}.sqlite")
        try {
            open { store ->
                store.save(
                    PersonalGroup(
                        id = "exported",
                        title = "مجموعة مصدرة",
                        verses = listOf(
                            PersonalVerse(
                                id = "ev1",
                                surah = "البقرة",
                                ayah = 255,
                                parts = listOf(PersonalPart(id = "ep1", type = "shared", text = "اللَّهُ لَا إِلَٰهَ إِلَّا هُوَ")),
                            ),
                        ),
                    ),
                )
                val bytes = store.exportDatabase()
                exportedFile.writeBytes(bytes)
            }
            SQLiteFile.validate(exportedFile, SQLiteMutshabehatStore.REQUIRED_TABLES)
            SQLiteMutshabehatStore.open(exportedFile).use { copy ->
                val loaded = copy.group("exported")
                assertNotNull(loaded)
                assertEquals("مجموعة مصدرة", loaded!!.title)
                assertEquals(255, loaded.verses.single().ayah)
                assertEquals("shared", loaded.verses.single().parts.single().type)
            }
        } finally {
            exportedFile.delete()
            File(exportedFile.path + "-wal").delete()
            File(exportedFile.path + "-shm").delete()
        }
    }

    @Test fun importDatabaseReplacesWhenValidAndRejectsInvalidWithoutTouchingExistingData() = withStore { open ->
        val sourceFile = File(databaseFile.parentFile, "mut-import-src-${System.nanoTime()}.sqlite")
        val incompleteFile = File(databaseFile.parentFile, "mut-incomplete-${System.nanoTime()}.sqlite")
        try {
            val replacementBytes = SQLiteMutshabehatStore.open(sourceFile).use { source ->
                source.save(PersonalGroup(id = "new-group", title = "جديدة"))
                source.exportDatabase()
            }
            SQLiteDatabase.openOrCreateDatabase(incompleteFile, null).use { db ->
                db.execSQL("CREATE TABLE groups(id TEXT PRIMARY KEY, title TEXT NOT NULL)")
            }
            val incompleteBytes = incompleteFile.readBytes()

            open { store ->
                store.save(PersonalGroup(id = "keep", title = "أصلية"))

                assertTrue(runCatching { store.importDatabase("not-a-sqlite-file".toByteArray()) }.isFailure)
                assertEquals("أصلية", store.group("keep")?.title)

                assertTrue(runCatching { store.importDatabase(incompleteBytes) }.isFailure)
                assertEquals("أصلية", store.group("keep")?.title)

                store.importDatabase(replacementBytes)
                assertNull(store.group("keep"))
                assertEquals("جديدة", store.group("new-group")?.title)
            }
        } finally {
            sourceFile.delete()
            File(sourceFile.path + "-wal").delete()
            File(sourceFile.path + "-shm").delete()
            incompleteFile.delete()
        }
    }

    @Test fun importDatabaseRestoresPreviousDatabaseWhenReopenFails() {
        val dir = ApplicationProvider.getApplicationContext<Context>().cacheDir
        val target = File(dir, "mut-rollback-target-${System.nanoTime()}.sqlite")
        val sourceFile = File(dir, "mut-rollback-src-${System.nanoTime()}.sqlite")
        try {
            val replacementBytes = SQLiteMutshabehatStore.open(sourceFile).use { source ->
                source.save(PersonalGroup(id = "replacement", title = "بديلة"))
                source.exportDatabase()
            }
            var reopenCalls = 0
            SQLiteMutshabehatStore.openForTest(target) { file ->
                reopenCalls++
                if (reopenCalls == 1) error("synthetic reopen failure")
                SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).also {
                    check(it.enableWriteAheadLogging())
                    it.execSQL("PRAGMA foreign_keys=ON")
                }
            }.use { store ->
                store.save(PersonalGroup(id = "previous", title = "سابقة"))
                val failure = runCatching { store.importDatabase(replacementBytes) }.exceptionOrNull()
                assertNotNull(failure)
                assertEquals(2, reopenCalls)
                assertEquals("سابقة", store.group("previous")?.title)
                assertNull(store.group("replacement"))
            }
        } finally {
            target.delete()
            File(target.path + "-wal").delete()
            File(target.path + "-shm").delete()
            sourceFile.delete()
            File(sourceFile.path + "-wal").delete()
            File(sourceFile.path + "-shm").delete()
        }
    }

    @Test fun mergeDatabaseNeverDeletesLocalGroupsUpdatesOnlyNewerAndRespectsDeletions() = withStore { open ->
        val sourceFile = File(databaseFile.parentFile, "mut-merge-src-${System.nanoTime()}.sqlite")
        try {
            open { local ->
                local.save(PersonalGroup(id = "local-only", title = "محلية فقط"))
                local.save(PersonalGroup(id = "local-newer", title = "نسخة محلية أحدث"))
                local.save(PersonalGroup(id = "source-newer", title = "نسخة قديمة"))
                local.save(PersonalGroup(id = "deleted-locally", title = "ستحذف محلياً"))
                local.delete("deleted-locally")
                local.save(PersonalGroup(id = "deleted-at-source", title = "تبقى محلياً"))
            }
            sql(
                "UPDATE groups SET updated_at='2026-06-05T00:00:00Z' WHERE id='local-newer'",
                "UPDATE groups SET updated_at='2026-06-01T00:00:00Z' WHERE id='source-newer'",
            )

            SQLiteMutshabehatStore.open(sourceFile).use { source ->
                source.save(
                    PersonalGroup(
                        id = "source-only",
                        title = "من المصدر",
                        verses = listOf(PersonalVerse(id = "sv1", surah = "الفاتحة", ayah = 1, parts = listOf(PersonalPart(id = "sp1", type = "shared", text = "الحمد")))),
                    ),
                )
                source.save(PersonalGroup(id = "local-newer", title = "نسخة مصدر أقدم"))
                source.save(
                    PersonalGroup(
                        id = "source-newer",
                        title = "نسخة مصدر أحدث",
                        verses = listOf(PersonalVerse(id = "sv2", surah = "البقرة", ayah = 2, parts = listOf(PersonalPart(id = "sp2", type = "diff", text = "ذلك")))),
                    ),
                )
                source.save(PersonalGroup(id = "deleted-locally", title = "لا يجب استعادتها"))
                source.save(PersonalGroup(id = "deleted-at-source", title = "محذوفة في المصدر"))
                source.delete("deleted-at-source")
            }
            SQLiteDatabase.openDatabase(sourceFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                db.execSQL("UPDATE groups SET updated_at='2026-06-01T00:00:00Z' WHERE id='local-newer'")
                db.execSQL("UPDATE groups SET updated_at='2026-06-10T00:00:00Z' WHERE id='source-newer'")
                SQLiteFile.checkpointTruncate(db)
            }

            open { local ->
                val summary = local.mergeDatabase(sourceFile)
                assertEquals(MutshabehatMergeSummary(added = 1, updated = 1, skipped = 2), summary)
                assertEquals("محلية فقط", local.group("local-only")?.title)
                assertEquals("نسخة محلية أحدث", local.group("local-newer")?.title)
                assertEquals("نسخة مصدر أحدث", local.group("source-newer")?.title)
                assertEquals("sv2", local.group("source-newer")?.verses?.single()?.id)
                assertEquals("من المصدر", local.group("source-only")?.title)
                assertNull(local.group("deleted-locally"))
                // A group deleted at the source is never deleted locally on merge.
                assertEquals("تبقى محلياً", local.group("deleted-at-source")?.title)
            }
            // Source deletion marker is still carried over for future merges.
            assertEquals("1", scalar("SELECT COUNT(*) FROM group_deletions WHERE group_id='deleted-at-source'"))
        } finally {
            sourceFile.delete()
            File(sourceFile.path + "-wal").delete()
            File(sourceFile.path + "-shm").delete()
        }
    }

    @Test fun mergeDatabaseRejectsInvalidFileAndRollsBackOnConflict() = withStore { open ->
        val badFile = File(databaseFile.parentFile, "mut-bad-${System.nanoTime()}.sqlite")
        val conflictFile = File(databaseFile.parentFile, "mut-conflict-${System.nanoTime()}.sqlite")
        try {
            badFile.writeBytes("not a sqlite database".toByteArray())
            open { local ->
                local.save(
                    PersonalGroup(
                        id = "existing",
                        title = "موجودة",
                        verses = listOf(PersonalVerse(id = "shared-verse-id", surah = "البقرة", ayah = 1)),
                    ),
                )
                assertTrue(runCatching { local.mergeDatabase(badFile) }.isFailure)
                assertEquals(listOf("existing"), local.groups().map(PersonalGroup::id))
            }

            SQLiteMutshabehatStore.open(conflictFile).use { source ->
                source.save(PersonalGroup(id = "ok-before-conflict", title = "ستتراجع"))
                source.save(
                    PersonalGroup(
                        id = "conflicting-group",
                        title = "متعارضة",
                        verses = listOf(PersonalVerse(id = "shared-verse-id", surah = "البقرة", ayah = 2)),
                    ),
                )
            }
            SQLiteDatabase.openDatabase(conflictFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                SQLiteFile.checkpointTruncate(db)
            }

            open { local ->
                assertTrue(runCatching { local.mergeDatabase(conflictFile) }.isFailure)
                assertEquals(listOf("existing"), local.groups().map(PersonalGroup::id))
                assertNull(local.group("ok-before-conflict"))
            }
        } finally {
            badFile.delete()
            conflictFile.delete()
            File(conflictFile.path + "-wal").delete()
            File(conflictFile.path + "-shm").delete()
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
