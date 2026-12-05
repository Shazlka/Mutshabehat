package com.shazlka.qiraat.memorization

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.core.MushafDatabase
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.Instant
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class MemorizationStoreTest {
    private lateinit var memoDbFile: File
    private lateinit var mushafDbFile: File
    private lateinit var memoDb: SQLiteMemorizationDatabase
    private lateinit var mushafDb: MushafDatabase
    private lateinit var index: QuranIndex
    private lateinit var store: MemorizationStore
    private var clock = Instant.ofEpochMilli(1_790_000_000_000L)

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        memoDbFile = File(context.cacheDir, "test-memo-store-${System.nanoTime()}.sqlite")
        memoDb = SQLiteMemorizationDatabase.open(memoDbFile)

        mushafDbFile = File(context.cacheDir, "test-mushaf-store-${System.nanoTime()}.sqlite")
        context.assets.open("data/mushaf.sqlite").use { input ->
            mushafDbFile.outputStream().use(input::copyTo)
        }
        mushafDb = MushafDatabase.open(mushafDbFile)
        index = QuranIndex.load(mushafDb)
        store = MemorizationStore(memoDb, index, clock = { clock })
    }

    @After
    fun tearDown() {
        memoDb.close()
        mushafDb.close()
        memoDbFile.delete()
        mushafDbFile.delete()
    }

    @Test
    fun testApplyPlanUpdatesRecordsAndSnapshots() {
        val selection = MemorizationSelection.AyahRange(surah = 1, from = 1, to = 7)
        val plan = MemorizationPlanner.planUpdate(
            selection = selection,
            label = "حفظ الفاتحة",
            status = MemorizationStatus.MASTERED,
            learning = false,
            records = store.allRecords,
            index = index,
            now = clock,
        )

        val result = store.apply(plan)
        assertNotNull(result.batch)

        // All 7 ayat in Al-Fatiha should now be MASTERED
        for (ayah in 1..7) {
            val record = store.record(AyahKey(1, ayah))
            assertNotNull(record)
            assertEquals(MemorizationStatus.MASTERED, record?.status)
        }

        val snapshot = store.snapshot
        assertTrue(snapshot.canReciteCount >= 7)
        assertTrue(snapshot.strictPercent > 0.0)
    }

    @Test
    fun testUndoBatchRestoresPreviousState() {
        val key = AyahKey(1, 1)
        val plan = MemorizationPlanner.planUpdate(
            selection = MemorizationSelection.AyahRange(1, 1, 1),
            label = "تحديث",
            status = MemorizationStatus.MEMORIZED_WITH_ERRORS,
            records = store.allRecords,
            index = index,
            now = clock,
        )
        val result = store.apply(plan)

        assertEquals(MemorizationStatus.MEMORIZED_WITH_ERRORS, store.record(key)?.status)

        // Undo the batch
        store.undo(result.batch.id, force = false)
        assertNull(store.record(key))
    }

    @Test
    fun testUndoConflictDetectionWhenSubsequentBatchTouchedSameAyah() {
        val key = AyahKey(1, 1)
        // Batch 1: status = MEMORIZED_WITH_ERRORS
        val r1 = store.apply(
            MemorizationPlanner.planUpdate(
                selection = MemorizationSelection.AyahRange(1, 1, 1),
                label = "batch1",
                status = MemorizationStatus.MEMORIZED_WITH_ERRORS,
                records = store.allRecords,
                index = index,
                now = clock,
            ),
        )

        // Batch 2: status = MASTERED
        clock = clock.plusSeconds(10)
        val r2 = store.apply(
            MemorizationPlanner.planUpdate(
                selection = MemorizationSelection.AyahRange(1, 1, 1),
                label = "batch2",
                status = MemorizationStatus.MASTERED,
                records = store.allRecords,
                index = index,
                now = clock,
            ),
        )

        // Attempting to undo b1 without force should throw HasNewerChanges
        try {
            store.undo(r1.batch.id, force = false)
            fail("Expected HasNewerChanges exception")
        } catch (e: MemorizationException.HasNewerChanges) {
            assertEquals(1, e.conflicts.size)
            assertEquals(r2.batch.id, e.conflicts.first().id)
        }

        // Undoing b1 with force succeeds
        store.undo(r1.batch.id, force = true)
        // Batch 1 is undone
        val b1 = store.database.batch(r1.batch.id)
        assertNotNull(b1?.undoneAt)
    }

    @Test
    fun testUndoToastStateDurationAndMilestoneHaptic() {
        assertEquals(8_000L, memoToastDurationMs(assistive = false))
        assertEquals(60_000L, memoToastDurationMs(assistive = true))

        val updateResult = store.update(
            selection = MemorizationSelection.Surah(1),
            label = "سورة الفاتحة",
            status = MemorizationStatus.MASTERED,
        )
        val updateToast = MemoToastState.from(updateResult)
        assertEquals(updateResult.batch.id, updateToast.batchID)
        assertEquals(7, updateToast.changed)
        assertTrue(updateToast.milestones.contains(Milestone.SurahCompleted(1)))
        assertTrue(shouldTriggerMilestoneHaptic(updateToast.milestones))

        clock = clock.plusSeconds(60)
        val reviewResult = store.review(
            selection = MemorizationSelection.Surah(1),
            label = "مراجعة سورة الفاتحة",
            result = ReviewResult.GOOD,
        )
        val reviewToast = MemoToastState.from(reviewResult)
        assertEquals(reviewResult.batch.id, reviewToast.batchID)
        assertEquals(7, reviewToast.changed)
        assertTrue(reviewToast.milestones.isEmpty())
        assertFalse(shouldTriggerMilestoneHaptic(reviewToast.milestones))

        store.undo(reviewToast.batchID)
        assertEquals(0, store.record(AyahKey(1, 1))?.reviewCount)
    }

    @Test
    fun testAddAndDeleteAllFiveGoalKinds() {
        assertEquals(1, clampGoalAmount(0))
        assertEquals(200, clampGoalAmount(500))
        assertEquals(10, clampGoalAmount(10))

        var notifications = 0
        store.onDataChanged = { notifications++ }

        val targetInstant = Instant.parse("2027-06-01T00:00:00.000Z")
        val g1 = store.addGoal(GoalKind.AyatPerDay(10))
        clock = clock.plusSeconds(1)
        val g2 = store.addGoal(GoalKind.PageEquivalentsPerWeek(5.0))
        clock = clock.plusSeconds(1)
        val g3 = store.addGoal(GoalKind.CompleteSurah(78))
        clock = clock.plusSeconds(1)
        val g4 = store.addGoal(GoalKind.CompleteJuz(30))
        clock = clock.plusSeconds(1)
        val g5 = store.addGoal(GoalKind.CompleteQuranBy(targetInstant))

        assertEquals(5, notifications)
        assertEquals(listOf(g1.id, g2.id, g3.id, g4.id, g5.id), store.goals.map { it.id })
        assertEquals(5, memoDb.goalRows().size)

        // Verify persisted JSON survives reopen and matches iOS GoalKind values.
        val reopened = SQLiteMemorizationDatabase.open(memoDbFile)
        try {
            val reloaded = MemorizationStore(reopened, index, clock = { clock })
            assertEquals(
                listOf(
                    GoalKind.AyatPerDay(10),
                    GoalKind.PageEquivalentsPerWeek(5.0),
                    GoalKind.CompleteSurah(78),
                    GoalKind.CompleteJuz(30),
                    GoalKind.CompleteQuranBy(targetInstant),
                ),
                reloaded.goals.map { it.kind },
            )
            reloaded.deleteGoal(g3.id)
            assertEquals(4, reloaded.goals.size)
            assertFalse(reloaded.goals.any { it.id == g3.id })
        } finally {
            reopened.close()
        }

        store.reloadFromDatabase()
        assertEquals(4, store.goals.size)
        assertFalse(store.goals.any { it.id == g3.id })
    }

    @Test
    fun testFreshAndLegacyDatabaseRecordsSchemaVersionOne() {
        assertEquals(1, memoDb.schemaVersion)
        assertEquals("1", memoDb.meta("schema_version"))
        assertNull(memoDb.failedMigration)
        assertNull(store.storageProblem)

        // Simulate a legacy Android DB that has tables and data but no schema_version row.
        val context = ApplicationProvider.getApplicationContext<Context>()
        val legacyFile = File(context.cacheDir, "test-memo-legacy-${System.nanoTime()}.sqlite")
        try {
            val first = SQLiteMemorizationDatabase.open(legacyFile)
            val firstStore = MemorizationStore(first, index, clock = { clock })
            firstStore.update(MemorizationSelection.AyahRange(1, 1, 1), "legacy", MemorizationStatus.MASTERED)
            first.close()

            SQLiteDatabase.openDatabase(legacyFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
                raw.execSQL("DELETE FROM memorization_meta WHERE key = 'schema_version';")
            }

            val migrated = SQLiteMemorizationDatabase.open(legacyFile)
            try {
                assertEquals(1, migrated.schemaVersion)
                assertEquals("1", migrated.meta("schema_version"))
                assertNull(migrated.failedMigration)
                assertEquals(MemorizationStatus.MASTERED, migrated.loadRecords()[AyahKey(1, 1)]?.status)
            } finally {
                migrated.close()
            }
        } finally {
            legacyFile.delete()
        }
    }

    @Test
    fun testCorruptDatabaseBlocksWritesWithoutDeletingFile() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val corruptFile = File(context.cacheDir, "test-memo-corrupt-${System.nanoTime()}.sqlite")
        val garbage = "corrupt non-sqlite bytes".toByteArray(Charsets.UTF_8)
        corruptFile.writeBytes(garbage)
        try {
            val corruptDb = SQLiteMemorizationDatabase.open(corruptFile)
            try {
                assertNotNull(corruptDb.failedMigration)
                val corruptStore = MemorizationStore(corruptDb, index, clock = { clock })
                assertNotNull(corruptStore.storageProblem)
                assertTrue(corruptStore.allRecords.isEmpty())

                // Original file must never be deleted or recreated.
                assertTrue(corruptFile.exists())
                assertArrayEquals(garbage, corruptFile.readBytes())

                val plan = corruptStore.plan(MemorizationSelection.AyahRange(1, 1, 1), "test", MemorizationStatus.MASTERED)
                try {
                    corruptStore.apply(plan)
                    fail("Expected MemorizationException.WriteFailed")
                } catch (_: MemorizationException.WriteFailed) {
                    // Expected
                }
                try {
                    corruptStore.addGoal(GoalKind.AyatPerDay(5))
                    fail("Expected MemorizationException.WriteFailed")
                } catch (_: MemorizationException.WriteFailed) {
                    // Expected
                }
                corruptDb.setMeta("test", "value")
                corruptDb.deleteGoal(UUID.randomUUID())
                assertArrayEquals(garbage, corruptFile.readBytes())
            } finally {
                corruptDb.close()
            }
        } finally {
            corruptFile.delete()
        }

        // Passing an unopenable path (a directory) also surfaces storageProblem and blocks writes.
        val dir = File(context.cacheDir, "test-memo-dir-${System.nanoTime()}").apply { mkdirs() }
        try {
            val unopenable = SQLiteMemorizationDatabase.open(dir)
            try {
                assertNotNull(unopenable.failedMigration)
                assertNotNull(MemorizationStore(unopenable, index, clock = { clock }).storageProblem)
                try {
                    unopenable.saveGoal(GoalDefinition(UUID.randomUUID(), GoalKind.AyatPerDay(3), clock))
                    fail("Expected MemorizationException.WriteFailed")
                } catch (_: MemorizationException.WriteFailed) {
                    // Expected
                }
            } finally {
                unopenable.close()
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun testNewerSchemaVersionAndFailedMigrationBlockWrites() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.cacheDir, "test-memo-newer-${System.nanoTime()}.sqlite")
        try {
            val initial = SQLiteMemorizationDatabase.open(file)
            MemorizationStore(initial, index, clock = { clock })
                .update(MemorizationSelection.AyahRange(1, 1, 1), "v1", MemorizationStatus.MASTERED)
            initial.close()

            // Failing v2 migration rolls back and blocks writes.
            val failingV2 = MemorizationMigration(version = 2) { db ->
                db.execSQL("DELETE FROM memorization_ayahs;")
                throw IllegalStateException("boom")
            }
            val failedDb = SQLiteMemorizationDatabase.open(file, SQLiteMemorizationDatabase.DEFAULT_MIGRATIONS + failingV2)
            try {
                assertNotNull(failedDb.failedMigration)
                assertEquals(1, failedDb.schemaVersion)
                assertEquals(MemorizationStatus.MASTERED, failedDb.loadRecords()[AyahKey(1, 1)]?.status)
                try {
                    failedDb.saveGoal(GoalDefinition(UUID.randomUUID(), GoalKind.AyatPerDay(5), clock))
                    fail("Expected MemorizationException.WriteFailed")
                } catch (_: MemorizationException.WriteFailed) {
                    // Expected
                }
            } finally {
                failedDb.close()
            }

            // Newer schema_version (99) blocks writes and surfaces storageProblem without altering the file.
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
                raw.execSQL("UPDATE memorization_meta SET value = '99' WHERE key = 'schema_version';")
            }
            val newerDb = SQLiteMemorizationDatabase.open(file)
            try {
                assertNotNull(newerDb.failedMigration)
                assertEquals(99, newerDb.schemaVersion)
                val newerStore = MemorizationStore(newerDb, index, clock = { clock })
                assertNotNull(newerStore.storageProblem)
                try {
                    newerStore.update(MemorizationSelection.AyahRange(1, 2, 2), "blocked", MemorizationStatus.MASTERED)
                    fail("Expected MemorizationException.WriteFailed")
                } catch (_: MemorizationException.WriteFailed) {
                    // Expected
                }
                newerDb.setMeta("schema_version", "1")
                assertEquals("99", newerDb.meta("schema_version"))
                assertEquals(MemorizationStatus.MASTERED, newerDb.loadRecords()[AyahKey(1, 1)]?.status)
            } finally {
                newerDb.close()
            }
        } finally {
            file.delete()
        }
    }
}
