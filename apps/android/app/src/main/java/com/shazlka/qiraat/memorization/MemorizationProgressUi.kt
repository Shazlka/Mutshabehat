package com.shazlka.qiraat.memorization

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shazlka.qiraat.reading.ArabicDigits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

@Composable
internal fun MemorizationSuggestionCard(
    suggestion: Suggestion?,
    names: Map<Int, String>,
    openSurah: (Int) -> Unit,
    startReview: (Int) -> Unit,
) {
    fun name(surah: Int) = names[surah] ?: memoNumber(surah)
    MemoCard("المقترح اليوم") {
        when (suggestion) {
            null -> {
                // Android-only hint when there is nothing to suggest.
                Text("ابدأ بحفظ سورة جديدة", fontWeight = FontWeight.Bold)
                Text("اضغط تحديث الحفظ", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            is Suggestion.ContinueLearning -> {
                Text("أكمل سورة ${name(suggestion.surah)}، متبقٍ ${memoNumber(suggestion.remaining)} آيات", fontWeight = FontWeight.Bold)
                OutlinedButton(onClick = { openSurah(suggestion.surah) }) { Text("افتح السورة") }
            }
            is Suggestion.Review -> {
                val days = suggestion.daysSinceReview
                Text(
                    if (days != null) "راجع سورة ${name(suggestion.surah)}، آخر مراجعة منذ ${memoNumber(days)} أيام"
                    else "راجع سورة ${name(suggestion.surah)}، لم تتم مراجعتها بعد",
                    fontWeight = FontWeight.Bold,
                )
                OutlinedButton(onClick = { startReview(suggestion.surah) }) { Text("ابدأ المراجعة") }
            }
        }
    }
}

private val rangeTitles = mapOf(
    ProgressRange.DAYS7 to "٧ أيام",
    ProgressRange.DAYS30 to "٣٠ يوم",
    ProgressRange.MONTHS3 to "٣ أشهر",
    ProgressRange.MONTHS6 to "٦ أشهر",
    ProgressRange.YEAR to "سنة",
    ProgressRange.ALL to "الكل",
)

@Composable
internal fun MemorizationProgressCard(store: MemorizationStore) {
    val version = store.version
    var range by remember { mutableStateOf(ProgressRange.DAYS30) }
    var showsLearning by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val streak = remember(store, version) { store.streak }

    val gains by produceState<Pair<PeriodGains, PeriodGains>?>(null, store, version) {
        val records = store.allRecords
        value = withContext(Dispatchers.Default) {
            val now = Instant.now()
            val zone = ZoneId.systemDefault()
            fun since(start: Instant) = MemorizationHistoryAnalytics.gains(
                start.minusMillis(1), now, records, store.database.statusEventsSince(start), store.index,
            )
            since(MemorizationHistoryAnalytics.weekStart(now, zone)) to since(MemorizationHistoryAnalytics.monthStart(now, zone))
        }
    }
    val points by produceState<List<ProgressPoint>>(emptyList(), store, version, range) {
        val records = store.allRecords
        value = withContext(Dispatchers.Default) {
            val now = Instant.now()
            val zone = ZoneId.systemDefault()
            val first = if (range == ProgressRange.ALL) null
            else MemorizationHistoryAnalytics.sampleDates(range, now, null, zone).first()
            MemorizationHistoryAnalytics.series(range, now, records, store.database.statusEventsSince(first), store.index, zone)
        }
    }

    fun describe(value: PeriodGains?) = if (value == null) "…" else
        "+${memoNumber(value.newAyat)} آية · ${memoDecimal(value.pageEquivalents)} صفحة تقريباً · ${memoNumber(value.surahsCompleted)} سورة مكتملة"

    MemoCard("التقدم") {
        GainRow("هذا الأسبوع", describe(gains?.first))
        GainRow("هذا الشهر", describe(gains?.second))
        MemoValueRow("سلسلة الحفظ", "${memoNumber(streak.current)} يوم")
        MemoValueRow("الأطول", "${memoNumber(streak.longest)} يوم") // Android-only figure kept.
        HorizontalDivider()
        Box {
            TextButton(onClick = { menu = true }) { Text("المدة: ${rangeTitles.getValue(range)}") }
            DropdownMenu(menu, { menu = false }) {
                rangeTitles.forEach { (candidate, title) ->
                    DropdownMenuItem(text = { Text(title) }, onClick = { range = candidate; menu = false })
                }
            }
        }
        ProgressChart(points, showsLearning)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("إظهار تقدم الحفظ", Modifier.weight(1f), fontSize = 13.sp)
            Switch(showsLearning, { showsLearning = it })
        }
    }
}

@Composable
private fun GainRow(title: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 14.sp)
        Spacer(Modifier.width(8.dp))
        Text(value, Modifier.weight(1f), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}

@Composable
private fun ProgressChart(points: List<ProgressPoint>, showsLearning: Boolean) {
    val strict = memoColor(MemorizationStatus.MASTERED)
    val learning = memoColor(MemorizationStatus.MEMORIZED_WITH_ERRORS)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val top = maxOf(1.0, points.maxOfOrNull { if (showsLearning) maxOf(it.strictPercent, it.learningPercent) else it.strictPercent } ?: 1.0)
    val summary = if (points.isEmpty()) "لا توجد بيانات" else
        "الحفظ المتقن من ${ArabicDigits.percent(points.first().strictPercent)} إلى ${ArabicDigits.percent(points.last().strictPercent)}"
    Text(ArabicDigits.percent(top), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val axis = MaterialTheme.colorScheme.outline.copy(alpha = .4f)
    Canvas(Modifier.fillMaxWidth().height(140.dp).semantics { contentDescription = summary }) {
        drawLine(axis, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
        if (points.size < 2) return@Canvas
        val start = points.first().date.toEpochMilli()
        val span = maxOf(1L, points.last().date.toEpochMilli() - start).toFloat()
        fun draw(color: Color, value: (ProgressPoint) -> Double) {
            val offsets = points.map {
                val x = (it.date.toEpochMilli() - start) / span * size.width
                Offset(if (rtl) size.width - x else x, size.height - (value(it) / top).toFloat() * (size.height - 2.dp.toPx()))
            }
            offsets.zipWithNext { a, b -> drawLine(color, a, b, 2.dp.toPx()) }
        }
        draw(strict) { it.strictPercent }
        if (showsLearning) draw(learning) { it.learningPercent }
    }
}

/** Goals are shown with their progress; Android does not create or delete them yet. */
@Composable
internal fun MemorizationGoalsCard(store: MemorizationStore, names: Map<Int, String>) {
    val version = store.version
    val rows by produceState<List<Pair<GoalDefinition, GoalProgress>>?>(null, store, version) {
        val records = store.allRecords
        value = withContext(Dispatchers.Default) {
            val goals = store.goals
            if (goals.isEmpty()) emptyList() else {
                val now = Instant.now()
                val zone = ZoneId.systemDefault()
                val today = now.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant()
                val since = minOf(MemorizationHistoryAnalytics.weekStart(now, zone), today).minusSeconds(1)
                val events = store.database.statusEventsSince(since)
                goals.map { it to MemorizationGoalEngine.progress(it, records, events, store.index, now, zone) }
            }
        }
    }
    MemoCard("الأهداف") {
        if (rows?.isEmpty() == true) {
            Text("لا توجد أهداف. الأهداف اختيارية.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        rows?.forEach { (goal, progress) ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MemoValueRow(goalTitle(goal.kind, names), ArabicDigits.percent(progress.fraction * 100))
                LinearProgressIndicator(
                    progress = { progress.fraction.toFloat() },
                    modifier = Modifier.fillMaxWidth(),
                    color = memoColor(MemorizationStatus.MASTERED),
                )
                Text(goalRemaining(progress), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun goalTitle(kind: GoalKind, names: Map<Int, String>): String = when (kind) {
    is GoalKind.AyatPerDay -> "${memoNumber(kind.count)} آية يومياً"
    is GoalKind.PageEquivalentsPerWeek -> "${memoDecimal(kind.pages)} صفحة أسبوعياً"
    is GoalKind.CompleteSurah -> "إتمام سورة ${names[kind.surah] ?: memoNumber(kind.surah)}"
    is GoalKind.CompleteJuz -> "إتمام الجزء ${memoNumber(kind.juz)}"
    is GoalKind.CompleteQuranBy -> "إتمام القرآن بحلول ${memoDate(kind.date)}"
}

private fun goalRemaining(progress: GoalProgress): String {
    if (progress.isReached) return "تم تحقيق الهدف"
    val parts = buildList {
        progress.remainingDays?.let { add("${memoNumber(it)} يوم") }
        if (progress.remainingAyat > 0) add("${memoNumber(progress.remainingAyat)} آية")
        if (progress.remainingPageEquivalents > 0.05) add("${memoDecimal(progress.remainingPageEquivalents)} صفحة")
    }
    return "المتبقي: " + parts.joinToString(" · ")
}
