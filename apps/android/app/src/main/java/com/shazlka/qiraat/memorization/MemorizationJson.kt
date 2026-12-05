package com.shazlka.qiraat.memorization

import org.json.JSONObject
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** The JSON shape iOS stores in the history columns and writes in a backup file (`BackupCoding`). */
object MemorizationJson {
    // iOS rejects a date without milliseconds, and Instant.toString() drops them on a whole second.
    private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

    fun date(instant: Instant): String = dateFormat.format(instant)

    fun parseDate(text: String): Instant? = runCatching { Instant.parse(text) }.getOrNull()

    fun record(record: AyahMemorizationRecord): JSONObject = JSONObject().apply {
        put("surah", record.surah)
        put("ayah", record.ayah)
        put("status", record.status.rawValue)
        put("reviewStrength", record.reviewStrength.rawValue)
        put("isCurrentlyLearning", record.isCurrentlyLearning)
        put("firstMemorizedAt", record.firstMemorizedAt?.let(::date))
        put("lastStatusChangedAt", record.lastStatusChangedAt?.let(::date))
        put("lastReviewedAt", record.lastReviewedAt?.let(::date))
        put("nextReviewAt", record.nextReviewAt?.let(::date))
        put("reviewCount", record.reviewCount)
        put("successfulReviewCount", record.successfulReviewCount)
        put("consecutiveSuccessfulReviews", record.consecutiveSuccessfulReviews)
        put("errorCount", record.errorCount)
        put("updatedAt", date(record.updatedAt))
    }

    /** Null unless the object is a whole record: Android used to store only surah, ayah and status. */
    fun parseRecord(json: JSONObject): AyahMemorizationRecord? = runCatching {
        fun optionalDate(name: String) = if (json.isNull(name)) null else parseDate(json.getString(name))
        AyahMemorizationRecord(
            surah = json.getInt("surah"),
            ayah = json.getInt("ayah"),
            status = MemorizationStatus.from(json.getInt("status")),
            reviewStrength = ReviewStrength.from(json.getInt("reviewStrength")),
            isCurrentlyLearning = json.optBoolean("isCurrentlyLearning", false),
            firstMemorizedAt = optionalDate("firstMemorizedAt"),
            lastStatusChangedAt = optionalDate("lastStatusChangedAt"),
            lastReviewedAt = optionalDate("lastReviewedAt"),
            nextReviewAt = optionalDate("nextReviewAt"),
            reviewCount = json.optInt("reviewCount", 0),
            successfulReviewCount = json.optInt("successfulReviewCount", 0),
            consecutiveSuccessfulReviews = json.optInt("consecutiveSuccessfulReviews", 0),
            errorCount = json.optInt("errorCount", 0),
            updatedAt = requireNotNull(parseDate(json.getString("updatedAt"))),
        )
    }.getOrNull()

    fun parseRecord(text: String?): AyahMemorizationRecord? =
        text?.let { runCatching { JSONObject(it) }.getOrNull() }?.let { parseRecord(it) }
}
