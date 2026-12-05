package com.shazlka.qiraat.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.core.MushafDatabase
import com.shazlka.qiraat.memorization.*
import com.shazlka.qiraat.mutshabehat.SQLiteMutshabehatStore
import com.shazlka.qiraat.reading.QuranReadingDatabase
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.Instant
import java.util.UUID

/** Undo must give back the whole old row, and a backup file must carry everything iOS puts in it. */
@RunWith(RobolectricTestRunner::class)
class MemorizationDataFidelityTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val t0 = Instant.ofEpochMilli(1_790_000_000_000L) // whole second on purpose
    private val files = mutableListOf<File>()
    private lateinit var mushafDb: MushafDatabase
    private lateinit var readingDb: QuranReadingDatabase
    private lateinit var mutDb: SQLiteMutshabehatStore
    private lateinit var index: QuranIndex
    private lateinit var device: Device

    private class Device(val file: File, val db: SQLiteMemorizationDatabase, val store: MemorizationStore, val service: BackupService)

    private fun file(name: String) = File(context.cacheDir, "fidelity-$name-${System.nanoTime()}.sqlite").also(files::add)

    private fun newDevice(): Device {
        val file = file("memo")
        val db = SQLiteMemorizationDatabase.open(file)
        val store = MemorizationStore(db, index, clock = { t0.plusSeconds(100) })
        return Device(file, db, store, BackupService(store, readingDb, mutDb))
    }

    @Before
    fun setUp() {
        val mushaf = file("mushaf")
        context.assets.open("data/mushaf.sqlite").use { input -> mushaf.outputStream().use(input::copyTo) }
        mushafDb = MushafDatabase.open(mushaf)
        index = QuranIndex.load(mushafDb)
        readingDb = QuranReadingDatabase.open(file("reading"))
        mutDb = SQLiteMutshabehatStore.open(file("mut"))
        device = newDevice()
    }

    @After
    fun tearDown() {
        device.db.close(); readingDb.close(); mutDb.close(); mushafDb.close()
        files.forEach { it.delete() }
    }

    private val key = AyahKey(1, 1)

    private val rich = AyahMemorizationRecord(
        surah = 1, ayah = 1,
        status = MemorizationStatus.MEMORIZED_WITH_ERRORS, reviewStrength = ReviewStrength.GOOD,
        isCurrentlyLearning = true,
        firstMemorizedAt = t0.minusSeconds(900), lastStatusChangedAt = t0.minusSeconds(800),
        lastReviewedAt = t0.minusSeconds(700), nextReviewAt = t0.plusSeconds(86_400),
        reviewCount = 7, successfulReviewCount = 5, consecutiveSuccessfulReviews = 3, errorCount = 2,
        updatedAt = t0,
    )

    private fun plan(before: AyahMemorizationRecord?, after: AyahMemorizationRecord) = BatchPlan(
        BatchKind.UPDATE, "x", "{}", 1, listOf(AyahChange(after.key, before, after)), false, 0,
    )

    private fun changeRichRow(target: Device): BatchRecord {
        target.db.apply(plan(null, rich), t0)
        val changed = rich.copy(
            status = MemorizationStatus.MASTERED, reviewStrength = ReviewStrength.STRONG, isCurrentlyLearning = false,
            nextReviewAt = null, reviewCount = 8, updatedAt = t0.plusSeconds(10),
        )
        return target.db.apply(plan(rich, changed), t0.plusSeconds(10)).also { target.store.reloadFromDatabase() }
    }

    private fun raw(sql: String, vararg args: Any) {
        SQLiteDatabase.openDatabase(device.file.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.execSQL(sql, args) }
    }

    private val goalJson =
        """{"createdAt":"2026-09-01T08:00:00.000Z","id":"6F9619FF-8B86-D011-B42D-00C04FC964FF","kind":{"completeJuz":{"_0":30}}}"""

    private fun seedGoalAndPosition() {
        raw("INSERT INTO memorization_goals (id, json) VALUES (?, ?)", "6F9619FF-8B86-D011-B42D-00C04FC964FF", goalJson)
        device.store.currentPosition = AyahKey(2, 1) to AyahKey(2, 5)
    }

    @Test
    fun undoRestoresEveryFieldOfTheOldRow() {
        val batch = changeRichRow(device)
        device.store.undo(batch.id)
        assertEquals(rich, device.db.loadRecords()[key])
    }

    @Test
    fun undoOfAnOldShortHistoryEntryKeepsTheOtherFields() {
        val batch = changeRichRow(device)
        val short = """{"ayah":1,"status":2,"surah":1}"""
        raw("UPDATE memorization_events SET before_json = ? WHERE batch_id = ?", short, batch.id.toString())
        device.store.undo(batch.id)
        val restored = device.db.loadRecords().getValue(key)
        assertEquals(MemorizationStatus.MEMORIZED_WITH_ERRORS, restored.status)
        assertEquals(ReviewStrength.GOOD, restored.reviewStrength)
        assertEquals(8, restored.reviewCount)
        assertEquals(rich.firstMemorizedAt, restored.firstMemorizedAt)
        assertEquals(2, restored.errorCount)
    }

    @Test
    fun historyIsStoredInTheShapeIosDecodes() {
        val batch = changeRichRow(device)
        val stored = SQLiteDatabase.openDatabase(device.file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT before_json FROM memorization_events WHERE batch_id = ?", arrayOf(batch.id.toString())).use {
                it.moveToFirst(); JSONObject(it.getString(0))
            }
        }
        assertEquals(2, stored.getInt("reviewStrength"))
        assertTrue(stored.getBoolean("isCurrentlyLearning"))
        assertEquals(7, stored.getInt("reviewCount"))
        // iOS rejects a date without milliseconds.
        assertTrue(stored.getString("updatedAt"), stored.getString("updatedAt").endsWith(".000Z"))
    }

    @Test
    fun exportCarriesGoalsCurrentPositionAndFullHistory() {
        changeRichRow(device)
        seedGoalAndPosition()
        val root = JSONObject(device.service.exportMemorizationToJson())
        val goal = root.getJSONArray("goals").getJSONObject(0)
        assertEquals(30, goal.getJSONObject("kind").getJSONObject("completeJuz").getInt("_0"))
        assertEquals("2026-09-01T08:00:00.000Z", goal.getString("createdAt"))
        assertEquals("2:1", root.getJSONObject("meta").getString("current_from"))
        assertEquals("2:5", root.getJSONObject("meta").getString("current_to"))
        val events = root.getJSONArray("events")
        for (i in 0 until events.length()) assertTrue(events.getJSONObject(i).has("after"))
        assertTrue(root.getString("exportedAt").matches(Regex(""".*T\d\d:\d\d:\d\d\.\d{3}Z""")))
    }

    @Test
    fun importRestoresGoalsAndCurrentPosition() {
        changeRichRow(device)
        seedGoalAndPosition()
        val json = device.service.exportMemorizationToJson()
        for (mode in MemorizationRestoreMode.entries) {
            val other = newDevice()
            val ownDeviceID = other.db.deviceID
            other.service.importMemorizationJson(json, mode)
            assertEquals(mode.name, listOf(UUID.fromString("6F9619FF-8B86-D011-B42D-00C04FC964FF")), other.store.goals.map { it.id })
            assertEquals(mode.name, AyahKey(2, 1) to AyahKey(2, 5), other.store.currentPosition)
            assertEquals(ownDeviceID, other.db.deviceID)
            other.db.close()
        }
    }

    @Test
    fun undoingAnImportGivesBackTheRowThatWasThere() {
        changeRichRow(device)
        val json = device.service.exportMemorizationToJson()
        val other = newDevice()
        val mine = rich.copy(status = MemorizationStatus.NEEDS_MUSHAF, updatedAt = t0.minusSeconds(5))
        other.store.apply(plan(null, mine))
        other.service.importMemorizationJson(json, MemorizationRestoreMode.REPLACE)
        val importBatch = other.db.batches().first { it.kind == BatchKind.IMPORT }
        other.store.undo(importBatch.id, force = true)
        assertEquals(mine, other.db.loadRecords()[key])
        other.db.close()
    }

    @Test
    fun anOldAndroidBackupFileStillImports() {
        val old = """{"formatVersion":1,"exportedAt":"2026-09-01T08:00:00Z","deviceID":"d",
            "records":[{"surah":1,"ayah":1,"status":1,"reviewStrength":5,"updatedAt":"2026-09-01T08:00:00Z"}],
            "batches":[],"events":[{"batchID":"6F9619FF-8B86-D011-B42D-00C04FC964FF","surah":1,"ayah":1,"at":"2026-09-01T08:00:00Z"}],
            "meta":{},"goals":[]}"""
        device.service.importMemorizationJson(old, MemorizationRestoreMode.MERGE)
        assertEquals(MemorizationStatus.MASTERED, device.store.status(key))
    }
}
