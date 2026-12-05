package com.shazlka.qiraat.memorization

import android.accessibilityservice.AccessibilityServiceInfo
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.core.Surah
import com.shazlka.qiraat.reading.ArabicDigits
import kotlinx.coroutines.delay
import java.time.Instant
import java.util.UUID

private sealed interface MemoRoute {
    data object Dashboard : MemoRoute
    data object Surahs : MemoRoute
    data class SurahDetail(val number: Int, val fromList: Boolean = false) : MemoRoute
    data object Pages : MemoRoute
    data object Juz : MemoRoute
    data class Ayat(val filter: MemorizationAyahFilter) : MemoRoute
    data object History : MemoRoute
}

private sealed interface MemoDialog {
    data class Update(val initial: MemorizationSelection?) : MemoDialog
    data class Review(val selection: MemorizationSelection, val title: String) : MemoDialog
}

internal data class MemoToastState(
    val batchID: UUID,
    val changed: Int,
    val milestones: List<Milestone>,
) {
    companion object {
        fun from(result: MemorizationStore.ApplyResult): MemoToastState =
            MemoToastState(
                batchID = result.batch.id,
                changed = result.batch.ayahCount,
                milestones = result.milestones,
            )
    }
}

internal fun memoToastDurationMs(assistive: Boolean): Long = if (assistive) 60_000L else 8_000L

internal fun shouldTriggerMilestoneHaptic(milestones: List<Milestone>): Boolean = milestones.isNotEmpty()

@Composable
fun MemorizationDashboardScreen(
    store: MemorizationStore,
    surahs: List<Surah>,
    onOpenInMushaf: (Int) -> Unit,
    onOpenBackup: () -> Unit,
) {
    var route by remember { mutableStateOf<MemoRoute>(MemoRoute.Dashboard) }
    var dialog by remember { mutableStateOf<MemoDialog?>(null) }
    var toast by remember { mutableStateOf<MemoToastState?>(null) }
    val names = remember(surahs) { surahNames(surahs) }
    val home = { route = MemoRoute.Dashboard }
    val back = {
        val current = route
        route = if (current is MemoRoute.SurahDetail && current.fromList) MemoRoute.Surahs else MemoRoute.Dashboard
    }
    // Keeps each screen's scroll position and filters while a screen above it is open.
    val screens = rememberSaveableStateHolder()

    LaunchedEffect(store, store.storageProblem) {
        if (store.storageProblem == null) {
            com.shazlka.qiraat.cloud.LiveSync.syncScreenOnAppear(com.shazlka.qiraat.cloud.ProgressDataset.MEMORIZATION)
        }
    }

    BackHandler(enabled = route != MemoRoute.Dashboard, onBack = back)

    Box(Modifier.fillMaxSize()) {
        screens.SaveableStateProvider(route.toString()) { when (val current = route) {
            MemoRoute.Dashboard -> MemorizationParityDashboard(
                store = store,
                surahs = surahs,
                navigate = { route = it },
                update = { dialog = MemoDialog.Update(it) },
                review = { selection, title -> dialog = MemoDialog.Review(selection, title) },
                openMushaf = onOpenInMushaf,
                openBackup = onOpenBackup,
            )
            MemoRoute.Surahs -> MemorizationSurahListScreen(store, surahs, home) { route = MemoRoute.SurahDetail(it, fromList = true) }
            is MemoRoute.SurahDetail -> MemorizationSurahDetailScreen(
                current.number, store, surahs, back, onOpenInMushaf,
            ) { dialog = MemoDialog.Update(MemorizationSelection.Surah(current.number)) }
            MemoRoute.Pages -> MemorizationPageGridScreen(store, home, onOpenInMushaf)
            MemoRoute.Juz -> MemorizationJuzListScreen(store, home, onOpenInMushaf)
            is MemoRoute.Ayat -> MemorizationAyahListScreen(current.filter, store, surahs, home, onOpenInMushaf)
            MemoRoute.History -> MemorizationHistoryScreen(store, home)
        } }

        toast?.let { state ->
            MemorizationDashboardUndoToast(
                state = state,
                store = store,
                names = names,
                onDismiss = { if (toast?.batchID == state.batchID) toast = null },
                onUndoFailed = {
                    if (toast?.batchID == state.batchID) toast = null
                    route = MemoRoute.History
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (route == MemoRoute.Dashboard) 74.dp else 16.dp),
            )
        }

        store.storageProblem?.let { problem ->
            MemorizationStorageProblemOverlay(problem)
        }
    }

    when (val request = dialog) {
        is MemoDialog.Update -> MemorizationParityUpdateDialog(store, surahs, request.initial, { dialog = null }) { result ->
            dialog = null
            toast = MemoToastState.from(result)
        }
        is MemoDialog.Review -> MemorizationReviewDialog(request.selection, request.title, store, { dialog = null }) { result ->
            dialog = null
            toast = MemoToastState.from(result)
        }
        null -> Unit
    }
}

@Composable
private fun MemorizationDashboardUndoToast(
    state: MemoToastState,
    store: MemorizationStore,
    names: Map<Int, String>,
    onDismiss: () -> Unit,
    onUndoFailed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val view = LocalView.current
    LaunchedEffect(state.batchID) {
        if (shouldTriggerMilestoneHaptic(state.milestones)) {
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                HapticFeedbackConstants.CONFIRM
            } else {
                HapticFeedbackConstants.VIRTUAL_KEY
            }
            view.performHapticFeedback(code)
        }
        val am = context.getSystemService(AccessibilityManager::class.java)
        val assistive = am?.isTouchExplorationEnabled == true ||
            am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_SPOKEN)?.isNotEmpty() == true
        delay(memoToastDurationMs(assistive))
        onDismiss()
    }
    Surface(
        modifier = modifier
            .padding(horizontal = 16.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = RoundedCornerShape(14.dp),
        shadowElevation = 6.dp,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier
                .clickable(onClick = onDismiss)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "تم تحديث ${memoNumber(state.changed)} آية",
                    Modifier.weight(1f).testTag("memo-undo-toast"),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                TextButton(
                    onClick = {
                        runCatching { store.undo(state.batchID) }
                            .onSuccess { onDismiss() }
                            .onFailure { onUndoFailed() }
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("memo-undo-button"),
                ) {
                    Text("تراجع", fontWeight = FontWeight.Bold)
                }
            }
            state.milestones.forEach { milestone ->
                Text(
                    memoMilestone(milestone, names),
                    fontSize = 12.sp,
                    color = memoColor(MemorizationStatus.MASTERED),
                    modifier = Modifier.testTag("memo-milestone"),
                )
            }
        }
    }
}

@Composable
private fun MemorizationStorageProblemOverlay(problem: String) {
    Surface(
        modifier = Modifier.fillMaxSize().testTag("memo-storage-problem"),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = null,
                tint = memoCaution(),
                modifier = Modifier.size(44.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "تعذّر فتح بيانات الحفظ",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "لن تُحفظ أي تغييرات حتى تُحل المشكلة. أعد تشغيل التطبيق، وإن استمرت فاستعد نسخة احتياطية من الإعدادات.",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                problem,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun MemorizationParityDashboard(
    store: MemorizationStore,
    surahs: List<Surah>,
    navigate: (MemoRoute) -> Unit,
    update: (MemorizationSelection?) -> Unit,
    review: (MemorizationSelection, String) -> Unit,
    openMushaf: (Int) -> Unit,
    openBackup: () -> Unit,
) {
    val version = store.version
    val snapshot = store.snapshot
    val names = remember(surahs) { surahNames(surahs) }
    val records = remember(store, version) { store.allRecords }
    val now = remember(store, version) { Instant.now() }
    val due = remember(records) { MemorizationParityQuery.dueAyat(records, now) }
    val overdue = remember(records) { MemorizationParityQuery.mostOverdueSurahs(records, now, 3) }
    val recent = remember(store, version) { store.database.batches(3, 0) }
    var search by remember { mutableStateOf("") }
    var target by remember { mutableStateOf<SelectionTarget?>(null) }
    val mastered = memoColor(MemorizationStatus.MASTERED)

    Scaffold(
        topBar = {
            Row(
                Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("الحفظ", Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                TextButton(onClick = { navigate(MemoRoute.History) }) { Text("السجل") }
                TextButton(onClick = openBackup) { Text("النسخ") }
            }
        },
        bottomBar = {
            Surface(tonalElevation = 4.dp) {
                Button(
                    onClick = { update(null) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).height(48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = mastered),
                ) { Text("تحديث الحفظ", fontSize = 16.sp, fontWeight = FontWeight.Bold) }
            }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it; target = null },
                        placeholder = { Text("ابحث: البقرة ٢٥٥ · صفحة ٤٢ · الجزء ٣٠", fontSize = 13.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { target = SelectionParser.parse(search, names, store.index) }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    target?.let { found ->
                        MemoCard(null, Modifier.clickable {
                            when (found) {
                                is SelectionTarget.Page -> openMushaf(found.page)
                                is SelectionTarget.Ayah -> openMushaf(store.index.page(found.key) ?: 1)
                                is SelectionTarget.SurahDetail -> navigate(MemoRoute.SurahDetail(found.number))
                                is SelectionTarget.Juz -> update(found.asSelection)
                            }
                        }) {
                            MemoValueRow(
                                when (found) {
                                    is SelectionTarget.SurahDetail -> "سورة ${names[found.number] ?: memoNumber(found.number)}"
                                    is SelectionTarget.Page -> "صفحة ${memoNumber(found.page)}"
                                    is SelectionTarget.Ayah -> "${names[found.key.surah] ?: memoNumber(found.key.surah)} ${memoNumber(found.key.ayah)}"
                                    is SelectionTarget.Juz -> "الجزء ${memoNumber(found.juz)}"
                                },
                                "‹",
                            )
                        }
                    }
                }
            }
            item { MemorizationHeadline(snapshot, store.quranCompletedAt) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MemorizationTile("السور", "${memoNumber(snapshot.completedSurahs)} / ${memoNumber(snapshot.surahs.size)}", "جزئي: ${memoNumber(snapshot.partialSurahs)}", Modifier.weight(1f)) { navigate(MemoRoute.Surahs) }
                    MemorizationTile("الصفحات", "${memoNumber(snapshot.pagesFullyMastered)} / ${memoNumber(snapshot.pages.size)}", "≈ ${memoDecimal(snapshot.pageEquivalentMastered)}", Modifier.weight(1f)) { navigate(MemoRoute.Pages) }
                    MemorizationTile("الآيات", "${memoNumber(snapshot.counts[MemorizationStatus.MASTERED] ?: 0)} / ${memoNumber(snapshot.totalAyahs)}", "تلاوة: ${memoNumber(snapshot.canReciteCount)}", Modifier.weight(1f)) { navigate(MemoRoute.Ayat(MemorizationAyahFilter.MASTERED)) }
                }
            }
            item { CurrentMemorizationCard(store, names, openMushaf, update) }
            item { StatusBreakdown(snapshot) { navigate(MemoRoute.Ayat(it.toFilter())) } }
            // Android-only: the per-juz breakdown the previous dashboard had.
            item {
                MemoCard(null, Modifier.clickable { navigate(MemoRoute.Juz) }) {
                    MemoValueRow("الأجزاء (٣٠)", "${memoNumber(snapshot.completedJuz)} / ${memoNumber(snapshot.juz.size)}")
                }
            }
            item {
                MemorizationSuggestionCard(
                    store.suggestion, names,
                    openSurah = { navigate(MemoRoute.SurahDetail(it)) },
                    startReview = { review(MemorizationSelection.Surah(it), "مراجعة سورة ${names[it] ?: memoNumber(it)}") },
                )
            }
            item { MemorizationProgressCard(store) }
            item {
                MemoCard("يحتاج مراجعة") {
                    MemoActionRow("آيات مستحقة للمراجعة", memoNumber(due.size)) { navigate(MemoRoute.Ayat(MemorizationAyahFilter.DUE_FOR_REVIEW)) }
                    overdue.forEach { MemoValueRow(names[it.surah] ?: memoNumber(it.surah), memoNumber(it.dueCount)) }
                    TextButton(
                        onClick = { review(MemorizationSelection.Ayat(due.toSet()), "مراجعة") },
                        enabled = due.isNotEmpty(),
                    ) { Text("ابدأ المراجعة") }
                }
            }
            item {
                MemoCard("آخر النشاط") {
                    if (recent.isEmpty()) Text("لا توجد تحديثات بعد.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    recent.forEach { MemoValueRow(if (it.undoneAt == null) it.label else "${it.label} ⟲", memoNumber(it.ayahCount)) }
                    if (recent.isNotEmpty()) TextButton(onClick = { navigate(MemoRoute.History) }) { Text("عرض الكل") }
                }
            }
            item { MemorizationGoalsCard(store, surahs, names) }
            item {
                MemoCard("النسخ الاحتياطي") {
                    TextButton(onClick = openBackup) { Text("إعدادات النسخ الاحتياطي والاستعادة") }
                }
            }
        }
    }
}

@Composable
private fun MemorizationHeadline(snapshot: MemorizationSnapshot, completedAt: Instant?) {
    val recite = if (snapshot.totalAyahs == 0) 0.0 else snapshot.canReciteCount.toDouble() / snapshot.totalAyahs * 100.0
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (completedAt != null && snapshot.counts[MemorizationStatus.MASTERED] == snapshot.totalAyahs) {
            Text("تم حفظ القرآن كاملاً", color = memoColor(MemorizationStatus.MASTERED), fontWeight = FontWeight.Bold)
            Text(memoDate(completedAt), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("الحفظ المتقن", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
        Text(ArabicDigits.percent(snapshot.strictPercent), color = memoColor(MemorizationStatus.MASTERED), fontSize = 54.sp, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            MemorizationFigure(ArabicDigits.percent(snapshot.learningPercent), "تقدم الحفظ")
            MemorizationFigure(ArabicDigits.percent(recite), "قادر على التلاوة")
        }
    }
}

@Composable
internal fun MemorizationFigure(value: String, label: String, color: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = color)
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun MemorizationTile(title: String, value: String, detail: String, modifier: Modifier, action: () -> Unit) {
    MemoCard(null, modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = action)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
            Text(detail, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun CurrentMemorizationCard(
    store: MemorizationStore,
    names: Map<Int, String>,
    openMushaf: (Int) -> Unit,
    update: (MemorizationSelection?) -> Unit,
) {
    val range = store.currentPosition
    MemoCard("الحفظ الحالي") {
        if (range == null) {
            Text("لم تحدد موضع الحفظ الحالي بعد. اختره من «تحديث الحفظ».", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            val (from: AyahKey, to: AyahKey) = range
            val keys = store.index.ayatSpan(from, to)
            val mastered = keys.count { store.status(it) == MemorizationStatus.MASTERED }
            fun name(surah: Int) = names[surah] ?: memoNumber(surah)
            Text(
                if (from.surah == to.surah) "${name(from.surah)} ${memoNumber(from.ayah)}–${memoNumber(to.ayah)}"
                else "${name(from.surah)} ${memoNumber(from.ayah)} → ${name(to.surah)} ${memoNumber(to.ayah)}",
                fontWeight = FontWeight.Bold,
            )
            LinearProgressIndicator(
                progress = { mastered.toFloat() / maxOf(1, keys.size) },
                modifier = Modifier.fillMaxWidth(),
                color = memoColor(MemorizationStatus.MASTERED),
            )
            Text("${memoNumber(mastered)} / ${memoNumber(keys.size)} آيات", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { openMushaf(store.index.page(from) ?: 1) }) { Text("فتح في المصحف") }
                TextButton(onClick = { update(MemorizationSelection.Span(from, to)) }) { Text("تحديث الحفظ") }
            }
        }
    }
}

@Composable
private fun StatusBreakdown(snapshot: MemorizationSnapshot, onClick: (MemorizationStatus) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        MemoMixBar(snapshot.counts.asShares(), 12, Modifier.padding(bottom = 8.dp))
        MemorizationStatus.entries.forEach { status ->
            MemoStatusRow(status, memoNumber(snapshot.counts[status] ?: 0), Modifier.heightIn(min = 44.dp).clickable { onClick(status) })
        }
    }
}

private fun MemorizationStatus.toFilter(): MemorizationAyahFilter = when (this) {
    MemorizationStatus.MASTERED -> MemorizationAyahFilter.MASTERED
    MemorizationStatus.MEMORIZED_WITH_ERRORS -> MemorizationAyahFilter.MEMORIZED_WITH_ERRORS
    MemorizationStatus.NEEDS_MUSHAF -> MemorizationAyahFilter.NEEDS_MUSHAF
    MemorizationStatus.NOT_MEMORIZED -> MemorizationAyahFilter.NOT_MEMORIZED
}
