package com.shazlka.qiraat.reading

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.shazlka.qiraat.core.Surah
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import kotlin.math.abs
import kotlin.math.roundToInt

private data class ReadingStatisticsSnapshot(
    val overview: ReadingStatsOverview,
    val weeklyDays: List<WeeklyDayStatus>,
    val recentDays: List<ReadingDayRecord>,
    val surahsProgress: List<SurahProgress>,
)

@Composable
fun ReadingStatisticsScreen(
    tracker: ReadingTracker,
    surahs: List<Surah>,
    surahAyahCounts: Map<Int, Int>,
    currentPage: Int,
    onNavigateToPage: (Int) -> Unit,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var selectedFilter by remember { mutableStateOf(SurahProgressFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var showAddSessionDialog by remember { mutableStateOf(false) }
    var refreshKey by remember { mutableIntStateOf(0) }

    val initialSnapshot = remember(tracker) {
        ReadingStatisticsSnapshot(
            overview = ReadingStatsOverview(
                currentKhatma = tracker.activeKhatma,
                currentStreak = tracker.currentStreak,
                longestStreak = tracker.longestStreak,
                totalReadingDays = tracker.totalReadingDays,
                completedKhatmasCount = tracker.completedKhatmasCount,
                totalAyahsReadInCurrentKhatma = tracker.totalAyahsRead,
                totalQuranAyahs = 6236,
                totalPagesReadInCurrentKhatma = (tracker.activeKhatma.percentComplete * 604.0 / 100.0).toInt(),
                completedSurahsCount = 0,
                lifetimeAyahsRead = tracker.totalAyahsRead,
                lifetimeReadingSeconds = 0,
            ),
            weeklyDays = emptyList(),
            recentDays = emptyList(),
            surahsProgress = emptyList(),
        )
    }

    val snapshot by produceState(
        initialValue = initialSnapshot,
        tracker.totalAyahsRead,
        tracker.currentStreak,
        tracker.progressVersion,
        refreshKey,
        surahs,
    ) {
        value = withContext(Dispatchers.IO) {
            ReadingStatisticsSnapshot(
                overview = tracker.readingStatsOverview(),
                weeklyDays = tracker.currentWeekReadingDays(),
                recentDays = tracker.db.allReadingDays(),
                surahsProgress = tracker.surahProgressList(surahs),
            )
        }
    }

    val overview = snapshot.overview
    val weeklyDays = snapshot.weeklyDays
    val recentDays = snapshot.recentDays
    val surahsProgress = snapshot.surahsProgress

    val filteredSurahs = remember(surahsProgress, selectedFilter, searchQuery) {
        val q = searchQuery.trim()
        surahsProgress.filter { item ->
            val matchesFilter = when (selectedFilter) {
                SurahProgressFilter.ALL -> true
                SurahProgressFilter.REMAINING -> !item.isCompleted
                SurahProgressFilter.COMPLETED -> item.isCompleted
                SurahProgressFilter.STARTED -> item.isStarted
            }
            val matchesSearch = q.isEmpty() ||
                item.surahName.contains(q, ignoreCase = true) ||
                item.surahNumber.toString() == q
            matchesFilter && matchesSearch
        }
    }

    Scaffold(
        topBar = {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack) { Text("رجوع") }
                Text(
                    "إحصائيات القراءة والختمة",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                )
                TextButton(onClick = { showAddSessionDialog = true }) {
                    Text("+ تسجيل جلسة")
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
        ) {
            item {
                KhatmaSummaryCard(
                    overview = overview,
                    completedSurahs = surahsProgress.count { it.isCompleted },
                )
            }

            item {
                ContinueReadingBanner(page = currentPage) {
                    onNavigateToPage(currentPage)
                    onBack()
                }
            }

            item {
                WeeklyStreakTrackerCard(
                    currentStreak = tracker.currentStreak,
                    longestStreak = tracker.longestStreak,
                    days = weeklyDays,
                    onAddSession = { showAddSessionDialog = true },
                )
            }

            item {
                DailyReadingProgressChartCard(days = recentDays)
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(
                                "الختم على حسب السورة",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                "متابعة إنجاز كل سورة والمتبقي منها",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            "${surahsProgress.count { it.isCompleted }} / 114",
                            color = Color(0xFF2E7D32),
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("تصفية حسب الاسم أو الرقم…") },
                        singleLine = true,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SurahProgressFilter.entries.forEach { filter ->
                            FilterChip(
                                selected = selectedFilter == filter,
                                onClick = { selectedFilter = filter },
                                label = { Text(filter.title) },
                            )
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Default.TouchApp,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "اسحب أي سورة لإكمالها أو إلغائها في الختمة",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            items(filteredSurahs, key = { it.surahNumber }) { progress ->
                SwipeableSurahProgressRow(
                    progress = progress,
                    onToggleComplete = { completed ->
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                tracker.markSurahCompleted(
                                    surahNumber = progress.surahNumber,
                                    completed = completed,
                                    surahAyahCounts = surahAyahCounts,
                                    pageResolver = { _, _ -> progress.firstPage },
                                )
                            }
                            refreshKey++
                        }
                    },
                    onClick = {
                        onNavigateToPage(progress.firstPage)
                        onBack()
                    },
                )
            }
        }
    }

    if (showAddSessionDialog) {
        AddReadingSessionDialog(
            surahs = surahs,
            surahAyahCounts = surahAyahCounts,
            onDismiss = { showAddSessionDialog = false },
            onSaveSession = { fromSurah, fromAyah, toSurah, toAyah, duration ->
                showAddSessionDialog = false
                scope.launch {
                    withContext(Dispatchers.IO) {
                        tracker.recordManualSession(
                            fromSurah = fromSurah,
                            fromAyah = fromAyah,
                            toSurah = toSurah,
                            toAyah = toAyah,
                            sessionDate = Instant.now(),
                            durationMinutes = duration,
                            surahAyahCounts = surahAyahCounts,
                            pageResolver = { s, _ ->
                                surahs.firstOrNull { it.number == s }?.firstPage ?: 1
                            },
                        )
                    }
                    refreshKey++
                }
            },
            onSavePageSession = { fromPage, toPage, duration ->
                showAddSessionDialog = false
                scope.launch {
                    withContext(Dispatchers.IO) {
                        tracker.recordManualPageRangeSession(
                            fromPage = fromPage,
                            toPage = toPage,
                            sessionDate = Instant.now(),
                            durationMinutes = duration,
                            pageAyahsResolver = { emptyList() },
                        )
                    }
                    refreshKey++
                }
            },
        )
    }
}

@Composable
fun KhatmaSummaryCard(
    overview: ReadingStatsOverview,
    completedSurahs: Int,
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        "الختمة رقم ${ArabicDigits.formatWhole(overview.currentKhatma.khatmaNumber.toLong())}",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "${ArabicDigits.formatWhole(overview.currentKhatma.durationInDays.toLong())} يوم منذ البدء",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "${ArabicDigits.format(overview.currentKhatma.percentComplete)}%",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFF2E7D32),
                )
            }

            LinearProgressIndicator(
                progress = {
                    (overview.totalAyahsReadInCurrentKhatma.toFloat() / overview.totalQuranAyahs.coerceAtLeast(1))
                        .coerceIn(0f, 1f)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp),
                color = Color(0xFF2E7D32),
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                StatPill(
                    label = "الآيات المقروءة",
                    value = "${ArabicDigits.formatWhole(overview.totalAyahsReadInCurrentKhatma.toLong())} / ${ArabicDigits.formatWhole(overview.totalQuranAyahs.toLong())}",
                )
                StatPill(
                    label = "السور المكتملة",
                    value = "${ArabicDigits.formatWhole(completedSurahs.toLong())} / ١١٤",
                )
                StatPill(
                    label = "الختمات السابقة",
                    value = ArabicDigits.formatWhole(overview.completedKhatmasCount.toLong()),
                )
            }
        }
    }
}

@Composable
private fun StatPill(
    label: String,
    value: String,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ContinueReadingBanner(
    page: Int,
    onClick: () -> Unit,
) {
    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("متابعة القراءة", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(
                    "الصفحة ${ArabicDigits.formatWhole(page.toLong())}",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "فتح المصحف ←",
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
fun WeeklyStreakTrackerCard(
    currentStreak: Int,
    longestStreak: Int,
    days: List<WeeklyDayStatus>,
    onAddSession: () -> Unit,
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        "سلسلة القراءة اليومية",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "أطول سلسلة: ${ArabicDigits.formatWhole(longestStreak.toLong())} يوم",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("🔥", fontSize = 20.sp)
                    Text(
                        "${ArabicDigits.formatWhole(currentStreak.toLong())} يوم",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFE65100),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                days.forEach { day ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            day.dayNameAr.take(3),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .background(
                                    color = when {
                                        day.isRead -> Color(0xFF2E7D32)
                                        day.isToday -> MaterialTheme.colorScheme.primaryContainer
                                        else -> MaterialTheme.colorScheme.surfaceVariant
                                    },
                                    shape = CircleShape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                day.dayNumber,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (day.isRead) Color.White else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Text(
                            day.formattedDuration,
                            fontSize = 9.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DailyReadingProgressChartCard(
    days: List<ReadingDayRecord>,
) {
    var selectedMetric by remember { mutableStateOf(ReadingChartMetric.AYAHS) }
    var selectedRange by remember { mutableStateOf(ReadingChartRange.DAYS_7) }
    val points = remember(selectedRange, days) {
        DailyReadingChartPoint.points(selectedRange, days)
    }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "مخطط القراءة اليومي",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ReadingChartRange.entries.forEach { range ->
                        val isSelected = selectedRange == range
                        Text(
                            text = range.titleAr,
                            fontSize = 11.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier
                                .clickable { selectedRange = range }
                                .padding(4.dp),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ReadingChartMetric.entries.forEach { metric ->
                    FilterChip(
                        selected = selectedMetric == metric,
                        onClick = { selectedMetric = metric },
                        label = { Text(metric.titleAr, fontSize = 12.sp) },
                    )
                }
            }

            val maxValue = (points.maxOfOrNull { it.value(selectedMetric) } ?: 0.0)
                .coerceAtLeast(selectedMetric.emptyAxisMaximum)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp),
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    if (points.isEmpty()) return@Canvas
                    val barWidth = size.width / (points.size * 1.5f)
                    val spacing = barWidth * 0.5f
                    val bottomPaddingPx = 20.dp.toPx()
                    val heightRatio = if (maxValue > 0.0) {
                        (size.height - bottomPaddingPx) / maxValue.toFloat()
                    } else {
                        0f
                    }
                    val minBarHeightPx = 2.dp.toPx()
                    val cornerRadiusPx = 4.dp.toPx()
                    points.forEachIndexed { index, point ->
                        val v = point.value(selectedMetric).toFloat()
                        val barHeight = (v * heightRatio).coerceAtLeast(minBarHeightPx)
                        drawRoundRect(
                            color = if (v > 0f) Color(0xFF2E7D32) else Color(0xFFCCCCCC),
                            topLeft = Offset(
                                x = index * (barWidth + spacing) + spacing / 2f,
                                y = size.height - bottomPaddingPx - barHeight,
                            ),
                            size = Size(barWidth, barHeight),
                            cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
                        )
                    }
                }
            }

            val total = points.sumOf { it.value(selectedMetric) }
            val avg = if (points.isEmpty()) 0.0 else total / points.size.toDouble()
            Text(
                text = "المجموع: ${selectedMetric.formatted(total)} · المعدل: ${selectedMetric.formatted(avg)} / يوم",
                modifier = Modifier.fillMaxWidth(),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
fun SwipeableSurahProgressRow(
    progress: SurahProgress,
    onToggleComplete: (Boolean) -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var offsetX by remember { mutableFloatStateOf(0f) }
    val animatedOffsetX by animateFloatAsState(
        targetValue = offsetX,
        animationSpec = spring(stiffness = 400f),
        label = "swipeOffset",
    )
    val view = LocalView.current
    val haptic = LocalHapticFeedback.current
    var hasPassedThreshold by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val thresholdPx = with(density) { 75.dp.toPx() }
    val maxDragPx = with(density) { 130.dp.toPx() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp)),
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    color = if (progress.isCompleted) Color(0xFFE65100) else Color(0xFF2E7D32),
                    shape = RoundedCornerShape(14.dp),
                )
                .padding(horizontal = 16.dp),
            contentAlignment = if (animatedOffsetX > 0f) {
                AbsoluteAlignment.CenterLeft
            } else {
                AbsoluteAlignment.CenterRight
            },
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = if (progress.isCompleted) Icons.Default.Replay else Icons.Default.CheckCircle,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = Color.White,
                )
                Text(
                    text = if (progress.isCompleted) "إلغاء الإكمال" else "إكمال في الختمة",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        ElevatedCard(
            modifier = Modifier
                .fillMaxWidth()
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, placeable.height) {
                        placeable.place(animatedOffsetX.roundToInt(), 0)
                    }
                }
                .pointerInput(progress.surahNumber, progress.isCompleted) {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            hasPassedThreshold = false
                        },
                        onDragEnd = {
                            if (abs(offsetX) >= thresholdPx) {
                                view.performHapticFeedback(16)
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onToggleComplete(!progress.isCompleted)
                            }
                            offsetX = 0f
                            hasPassedThreshold = false
                        },
                        onDragCancel = {
                            offsetX = 0f
                            hasPassedThreshold = false
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val newOffset = (offsetX + dragAmount).coerceIn(-maxDragPx, maxDragPx)
                            offsetX = newOffset
                            if (abs(newOffset) >= thresholdPx && !hasPassedThreshold) {
                                hasPassedThreshold = true
                                view.performHapticFeedback(4)
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            } else if (abs(newOffset) < thresholdPx && hasPassedThreshold) {
                                hasPassedThreshold = false
                            }
                        },
                    )
                }
                .clickable(onClick = onClick),
            shape = RoundedCornerShape(14.dp),
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .background(
                            color = if (progress.isCompleted) {
                                Color(0xFF2E7D32)
                            } else {
                                MaterialTheme.colorScheme.primaryContainer
                            },
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = ArabicDigits.formatWhole(progress.surahNumber.toLong()),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (progress.isCompleted) {
                            Color.White
                        } else {
                            MaterialTheme.colorScheme.onPrimaryFixed
                        },
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            progress.surahName,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "${ArabicDigits.formatWhole(progress.readAyahsCount.toLong())} / ${ArabicDigits.formatWhole(progress.totalAyahsCount.toLong())}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { (progress.percentage / 100.0).toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = Color(0xFF2E7D32),
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                }

                IconButton(
                    onClick = {
                        view.performHapticFeedback(16)
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onToggleComplete(!progress.isCompleted)
                    },
                ) {
                    Text(
                        text = if (progress.isCompleted) "✓" else "○",
                        fontSize = 20.sp,
                        color = if (progress.isCompleted) {
                            Color(0xFF2E7D32)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun SurahProgressRow(
    progress: SurahProgress,
    onToggleComplete: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    SwipeableSurahProgressRow(
        progress = progress,
        onToggleComplete = onToggleComplete,
        onClick = onClick,
    )
}

@Composable
fun BookmarksScreen(
    tracker: ReadingTracker,
    surahNames: Map<Int, String>,
    onSelectBookmark: (QuranBookmark) -> Unit,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var selectedFilter by remember { mutableStateOf<BookmarkType?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    val bookmarks by produceState(
        initialValue = emptyList<QuranBookmark>(),
        tracker.bookmarksVersion,
        selectedFilter,
        searchQuery,
    ) {
        value = withContext(Dispatchers.IO) {
            tracker.allBookmarks(selectedFilter, searchQuery)
        }
    }

    Scaffold(
        topBar = {
            Row(
                Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack) { Text("رجوع") }
                Text(
                    "الفواصل المحفوظة",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.width(48.dp))
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = selectedFilter == null,
                    onClick = { selectedFilter = null },
                    label = { Text("الكل") },
                )
                FilterChip(
                    selected = selectedFilter == BookmarkType.AYAH,
                    onClick = { selectedFilter = BookmarkType.AYAH },
                    label = { Text("الآيات") },
                )
                FilterChip(
                    selected = selectedFilter == BookmarkType.PAGE,
                    onClick = { selectedFilter = BookmarkType.PAGE },
                    label = { Text("الصفحات") },
                )
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("بحث في الفواصل...") },
                singleLine = true,
            )

            if (bookmarks.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("لا توجد فواصل محفوظة", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 8.dp),
                ) {
                    items(bookmarks, key = { it.id }) { bm ->
                        ElevatedCard(Modifier.fillMaxWidth().clickable { onSelectBookmark(bm) }) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Surface(
                                            color = if (bm.type == BookmarkType.PAGE) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.tertiaryContainer,
                                            shape = RoundedCornerShape(4.dp),
                                        ) {
                                            Text(bm.type.title, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                        }
                                        val sName = surahNames[bm.surah] ?: "سورة ${bm.surah}"
                                        Text("$sName · آية ${bm.ayah}", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    }
                                    Text("صفحة ${bm.page}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    bm.note?.let { Text(it, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary) }
                                }
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            withContext(Dispatchers.IO) {
                                                tracker.removeBookmark(bm.id)
                                            }
                                        }
                                    },
                                ) {
                                    Text("✕", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AddReadingSessionDialog(
    surahs: List<Surah>,
    surahAyahCounts: Map<Int, Int>,
    onDismiss: () -> Unit,
    onSaveSession: (Int, Int, Int, Int, Int) -> Unit,
    onSavePageSession: (Int, Int, Int) -> Unit,
) {
    var modeBySurah by remember { mutableStateOf(true) }
    var startSurah by remember { mutableIntStateOf(1) }
    var startAyah by remember { mutableIntStateOf(1) }
    var endSurah by remember { mutableIntStateOf(1) }
    var endAyah by remember { mutableIntStateOf(7) }
    var startPage by remember { mutableIntStateOf(1) }
    var endPage by remember { mutableIntStateOf(1) }
    var durationMinutes by remember { mutableIntStateOf(15) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("تسجيل جلسة قراءة", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    FilterChip(selected = modeBySurah, onClick = { modeBySurah = true }, label = { Text("حسب السورة") })
                    FilterChip(selected = !modeBySurah, onClick = { modeBySurah = false }, label = { Text("حسب الصفحة") })
                }

                if (modeBySurah) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = startSurah.toString(),
                            onValueChange = { startSurah = it.toIntOrNull() ?: 1 },
                            label = { Text("من سورة") },
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = startAyah.toString(),
                            onValueChange = { startAyah = it.toIntOrNull() ?: 1 },
                            label = { Text("من آية") },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = endSurah.toString(),
                            onValueChange = { endSurah = it.toIntOrNull() ?: 1 },
                            label = { Text("إلى سورة") },
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = endAyah.toString(),
                            onValueChange = { endAyah = it.toIntOrNull() ?: 1 },
                            label = { Text("إلى آية") },
                            modifier = Modifier.weight(1f),
                        )
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = startPage.toString(),
                            onValueChange = { startPage = it.toIntOrNull() ?: 1 },
                            label = { Text("من صفحة") },
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = endPage.toString(),
                            onValueChange = { endPage = it.toIntOrNull() ?: 1 },
                            label = { Text("إلى صفحة") },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                OutlinedTextField(
                    value = durationMinutes.toString(),
                    onValueChange = { durationMinutes = it.toIntOrNull() ?: 15 },
                    label = { Text("المدة بالدقائق") },
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("إلغاء") }
                    Button(onClick = {
                        if (modeBySurah) {
                            onSaveSession(startSurah, startAyah, endSurah, endAyah, durationMinutes)
                        } else {
                            onSavePageSession(startPage, endPage, durationMinutes)
                        }
                    }) { Text("حفظ الجلسة") }
                }
            }
        }
    }
}

@Composable
fun KhatmaCelebrationDialog(
    record: KhatmaRecord,
    onStartNewKhatma: () -> Unit,
    onViewStatistics: () -> Unit,
) {
    Dialog(onDismissRequest = onStartNewKhatma) {
        Surface(shape = RoundedCornerShape(20.dp), tonalElevation = 8.dp) {
            Column(
                Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text("🎉", fontSize = 48.sp)
                Text(
                    "مبارك إتمام الختمة!",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFD4AF37),
                    textAlign = TextAlign.Center,
                )
                Text(
                    "أتممت الختمة رقم ${ArabicDigits.formatWhole(record.khatmaNumber.toLong())} في ${ArabicDigits.formatWhole(record.durationInDays.toLong())} يومًا.\nتقبل الله طاعتكم وبارك في قرآنكم.",
                    textAlign = TextAlign.Center,
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Button(
                    onClick = onStartNewKhatma,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                ) {
                    Text("بدء ختمة جديدة")
                }

                OutlinedButton(
                    onClick = onViewStatistics,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("عرض الإحصائيات")
                }
            }
        }
    }
}
