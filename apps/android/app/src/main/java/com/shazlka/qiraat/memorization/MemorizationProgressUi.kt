package com.shazlka.qiraat.memorization

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shazlka.qiraat.core.Surah
import com.shazlka.qiraat.reading.ArabicDigits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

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

private enum class AddGoalKindOption(val title: String) {
    AYAT_PER_DAY("آيات يومياً"),
    PAGES_PER_WEEK("صفحات أسبوعياً"),
    SURAH("إتمام سورة"),
    JUZ("إتمام جزء"),
    QURAN("إتمام القرآن بتاريخ"),
}

internal fun clampGoalAmount(value: Int): Int = value.coerceIn(1, 200)

/** Optional goals: list with progress, creation sheet for all five iOS kinds, and menu deletion matching iOS. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MemorizationGoalsCard(
    store: MemorizationStore,
    surahs: List<Surah>,
    names: Map<Int, String>,
) {
    val version = store.version
    var adding by remember { mutableStateOf(false) }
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
    MemoCard("الأهداف", Modifier.testTag("memo-goals")) {
        if (rows?.isEmpty() == true) {
            Text("لا توجد أهداف. الأهداف اختيارية.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        rows?.forEach { (goal, progress) ->
            var menuOpen by remember(goal.id) { mutableStateOf(false) }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = {},
                        onLongClick = { menuOpen = true },
                    )
                    .semantics {
                        customActions = listOf(
                            CustomAccessibilityAction("حذف الهدف") {
                                store.deleteGoal(goal.id)
                                true
                            },
                        )
                    }
                    .testTag("memo-goal-${goal.id.toString().uppercase()}"),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(goalTitle(goal.kind, names), Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            ArabicDigits.percent(progress.fraction * 100),
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("memo-goal-fraction"),
                        )
                        IconButton(
                            onClick = { menuOpen = true },
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MoreVert,
                                contentDescription = "خيارات الهدف",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    LinearProgressIndicator(
                        progress = { progress.fraction.toFloat() },
                        modifier = Modifier.fillMaxWidth(),
                        color = memoColor(MemorizationStatus.MASTERED),
                    )
                    Text(goalRemaining(progress), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("حذف الهدف", color = MaterialTheme.colorScheme.error) },
                        onClick = {
                            menuOpen = false
                            store.deleteGoal(goal.id)
                        },
                    )
                }
            }
        }
        TextButton(
            onClick = { adding = true },
            modifier = Modifier.testTag("memo-goal-add"),
        ) {
            Text("إضافة هدف")
        }
    }
    if (adding) {
        AddGoalSheet(
            store = store,
            surahs = surahs,
            names = names,
            onDismiss = { adding = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddGoalSheet(
    store: MemorizationStore,
    surahs: List<Surah>,
    names: Map<Int, String>,
    onDismiss: () -> Unit,
) {
    var kind by remember { mutableStateOf(AddGoalKindOption.AYAT_PER_DAY) }
    var amount by remember { mutableIntStateOf(10) }
    var surah by remember { mutableIntStateOf(78) }
    var juz by remember { mutableIntStateOf(30) }
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }
    var targetDate by remember { mutableStateOf(today.plusMonths(1)) }
    var pickingSurah by remember { mutableStateOf(false) }
    var pickingJuz by remember { mutableStateOf(false) }
    var pickingDate by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    FullScreenSheet(onDismiss) {
        MemoScaffold("هدف جديد", onDismiss, backTitle = "إلغاء") { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                LazyColumn(
                    Modifier.weight(1f).padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
                ) {
                    item {
                        MemoCard("نوع الهدف", Modifier.testTag("memo-goal-kind")) {
                            AddGoalKindOption.entries.forEach { option ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clickable { kind = option },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(option.title, Modifier.weight(1f), fontSize = 14.sp)
                                    if (kind == option) {
                                        Text("✓", color = memoColor(MemorizationStatus.MASTERED), fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                    item {
                        when (kind) {
                            AddGoalKindOption.AYAT_PER_DAY, AddGoalKindOption.PAGES_PER_WEEK -> {
                                MemoCard(null, Modifier.testTag("memo-goal-amount")) {
                                    Row(
                                        Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(kind.title, fontSize = 14.sp)
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            OutlinedButton(
                                                onClick = { amount = clampGoalAmount(amount - 1) },
                                                enabled = amount > 1,
                                                modifier = Modifier.heightIn(min = 48.dp),
                                                contentPadding = PaddingValues(horizontal = 16.dp),
                                            ) { Text("−", fontSize = 18.sp, fontWeight = FontWeight.Bold) }
                                            Text(memoNumber(amount), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                            OutlinedButton(
                                                onClick = { amount = clampGoalAmount(amount + 1) },
                                                enabled = amount < 200,
                                                modifier = Modifier.heightIn(min = 48.dp),
                                                contentPadding = PaddingValues(horizontal = 16.dp),
                                            ) { Text("+", fontSize = 18.sp, fontWeight = FontWeight.Bold) }
                                        }
                                    }
                                }
                            }
                            AddGoalKindOption.SURAH -> {
                                MemoCard(null) {
                                    MemoValueRow(
                                        "السورة",
                                        names[surah] ?: memoNumber(surah),
                                        Modifier.heightIn(min = 48.dp).clickable { pickingSurah = true },
                                    )
                                }
                            }
                            AddGoalKindOption.JUZ -> {
                                MemoCard(null) {
                                    MemoValueRow(
                                        "الجزء",
                                        memoNumber(juz),
                                        Modifier.heightIn(min = 48.dp).clickable { pickingJuz = true },
                                    )
                                }
                            }
                            AddGoalKindOption.QURAN -> {
                                MemoCard(null) {
                                    MemoValueRow(
                                        "التاريخ",
                                        memoDate(targetDate.atStartOfDay(zone).toInstant()),
                                        Modifier.heightIn(min = 48.dp).clickable { pickingDate = true },
                                    )
                                }
                            }
                        }
                    }
                }
                Button(
                    onClick = {
                        val goalKind = when (kind) {
                            AddGoalKindOption.AYAT_PER_DAY -> GoalKind.AyatPerDay(clampGoalAmount(amount))
                            AddGoalKindOption.PAGES_PER_WEEK -> GoalKind.PageEquivalentsPerWeek(clampGoalAmount(amount).toDouble())
                            AddGoalKindOption.SURAH -> GoalKind.CompleteSurah(surah)
                            AddGoalKindOption.JUZ -> GoalKind.CompleteJuz(juz)
                            AddGoalKindOption.QURAN -> GoalKind.CompleteQuranBy(targetDate.atStartOfDay(zone).toInstant())
                        }
                        try {
                            store.addGoal(goalKind)
                            onDismiss()
                        } catch (e: Exception) {
                            error = e.message ?: "تعذر الحفظ"
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(16.dp).height(48.dp).testTag("memo-goal-save"),
                    colors = ButtonDefaults.buttonColors(containerColor = memoColor(MemorizationStatus.MASTERED)),
                ) { Text("حفظ الهدف") }
            }
        }
    }

    if (pickingSurah) {
        AlertDialog(
            onDismissRequest = { pickingSurah = false },
            title = { Text("السورة") },
            text = {
                LazyColumn {
                    items(surahs, key = { it.number }) { entry ->
                        Text(
                            "${memoNumber(entry.number)}. ${entry.name}",
                            Modifier.fillMaxWidth().clickable {
                                surah = entry.number
                                pickingSurah = false
                            }.padding(vertical = 12.dp),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { pickingSurah = false }) { Text("إلغاء") } },
        )
    }

    if (pickingJuz) {
        AlertDialog(
            onDismissRequest = { pickingJuz = false },
            title = { Text("الجزء") },
            text = {
                LazyColumn {
                    items((1..30).toList()) { number ->
                        Text(
                            memoNumber(number),
                            Modifier.fillMaxWidth().clickable {
                                juz = number
                                pickingJuz = false
                            }.padding(vertical = 12.dp),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { pickingJuz = false }) { Text("إلغاء") } },
        )
    }

    if (pickingDate) {
        val todayUtcMillis = remember(today) { today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = targetDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis >= todayUtcMillis
                override fun isSelectableYear(year: Int): Boolean = year >= today.year
            },
        )
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(onClick = {
                    datePickerState.selectedDateMillis?.let { millis ->
                        targetDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                    }
                    pickingDate = false
                }) { Text("تم") }
            },
            dismissButton = {
                TextButton(onClick = { pickingDate = false }) { Text("إلغاء") }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }

    error?.let { message ->
        AlertDialog(
            onDismissRequest = { error = null },
            title = { Text("تعذر الحفظ") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { error = null }) { Text("حسنًا") } },
        )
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
