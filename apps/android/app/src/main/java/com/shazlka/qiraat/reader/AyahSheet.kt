package com.shazlka.qiraat.reader

import com.shazlka.qiraat.ui.QiraatBottomSheet
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.memorization.BatchPlan
import com.shazlka.qiraat.memorization.MemorizationSelection
import com.shazlka.qiraat.memorization.MemorizationStatus
import com.shazlka.qiraat.memorization.MemorizationStore
import com.shazlka.qiraat.memorization.Milestone
import com.shazlka.qiraat.memorization.MemoMixBar
import com.shazlka.qiraat.reading.ArabicDigits
import com.shazlka.qiraat.settings.AppLanguage
import kotlinx.coroutines.delay
import java.util.UUID

private fun AppLanguage.pick(ar: String, en: String) = if (this == AppLanguage.ENGLISH) en else ar

private fun AppLanguage.digits(value: Int) =
    if (this == AppLanguage.ENGLISH) value.toString() else ArabicDigits.formatWhole(value.toLong())

private val AppLanguage.direction get() = if (this == AppLanguage.ENGLISH) LayoutDirection.Ltr else LayoutDirection.Rtl

private fun statusShape(status: MemorizationStatus) = when (status) {
    MemorizationStatus.MASTERED -> "✓✓"
    MemorizationStatus.MEMORIZED_WITH_ERRORS -> "!"
    MemorizationStatus.NEEDS_MUSHAF -> "◐"
    MemorizationStatus.NOT_MEMORIZED -> "○"
}

@Composable
private fun statusTint(status: MemorizationStatus): Color {
    val dark = MaterialTheme.colorScheme.surface.red < 0.5f
    return when (status) {
        MemorizationStatus.MASTERED -> if (dark) Color(0xFF6BBD8F) else Color(0xFF1A6B4A)
        MemorizationStatus.MEMORIZED_WITH_ERRORS -> if (dark) Color(0xFFE0B359) else Color(0xFF804F05)
        MemorizationStatus.NEEDS_MUSHAF -> if (dark) Color(0xFF9EB0C2) else Color(0xFF54697A)
        MemorizationStatus.NOT_MEMORIZED -> if (dark) Color(0xFF9E9E9E) else Color(0xFF5C5C5C)
    }
}

/** An update that can still be undone. */
data class MemorizationToastState(val batchID: UUID, val changed: Int, val milestones: List<Milestone>)

private fun MemorizationStore.commit(plan: BatchPlan, onApplied: (MemorizationToastState) -> Unit): String? =
    runCatching { apply(plan) }.fold(
        onSuccess = { onApplied(MemorizationToastState(it.batch.id, plan.changes.size, it.milestones)); null },
        onFailure = { it.message ?: "تعذر حفظ التغيير" },
    )

@Composable
private fun SheetRow(text: String, tag: String, enabled: Boolean = true, trailing: @Composable () -> Unit = {}, leading: @Composable () -> Unit = {}, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = enabled, onClick = onClick).testTag(tag).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        leading()
        Text(text, Modifier.weight(1f), color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
        trailing()
    }
}

@Composable
private fun SectionTitle(text: String) {
    HorizontalDivider(Modifier.padding(top = 6.dp))
    Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 10.dp))
}

@Composable
private fun StatusRow(status: MemorizationStatus, language: AppLanguage, checked: Boolean, tag: String, enabled: Boolean = true, onClick: () -> Unit) {
    SheetRow(
        text = language.pick(status.titleAr, status.titleEn),
        tag = tag,
        enabled = enabled,
        leading = { Text(statusShape(status), Modifier.width(30.dp), color = statusTint(status), fontWeight = FontWeight.Bold) },
        trailing = { if (checked) Icon(Icons.Default.Check, contentDescription = language.pick("محددة", "Selected"), tint = statusTint(status)) },
        onClick = onClick,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LargeSheet(title: String, language: AppLanguage, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    QiraatBottomSheet(onDismiss) {
        CompositionLocalProvider(LocalLayoutDirection provides language.direction) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    TextButton(onClick = onDismiss) { Text(language.pick("إغلاق", "Close")) }
                }
                content()
            }
        }
    }
}

/** What a long press on an ayah offers (iOS `AyahSheet`): bookmarks, memorization status, the page, and range mode. */
@Composable
fun AyahSheet(
    ayah: AyahKey,
    page: Int,
    model: ReaderViewModel,
    onStartRange: () -> Unit,
    onOpenPageSheet: () -> Unit,
    onApplied: (MemorizationToastState) -> Unit,
    onDismiss: () -> Unit,
) {
    val language = model.language
    val store = model.memorizationStore
    val tracker = model.readingTracker
    val surah = model.surahNames[ayah.surah] ?: "${ayah.surah}"
    val label = "$surah ${ayah.ayah}"
    var error by remember { mutableStateOf<String?>(null) }
    var bookmarks by remember { mutableIntStateOf(0) }
    val ayahMarked = remember(ayah, bookmarks, tracker.bookmarksVersion) { tracker.isAyahBookmarked(ayah.surah, ayah.ayah) }
    val pageMarked = remember(page, bookmarks, tracker.bookmarksVersion) { tracker.isPageBookmarked(page) }

    LargeSheet(language.pick("خيارات الآية", "Ayah options"), language, onDismiss) {
        LazyColumn {
            item {
                Text(
                    language.pick("$surah - آية ${language.digits(ayah.ayah)} (صفحة ${language.digits(page)})", "$surah - Ayah ${ayah.ayah} (Page $page)"),
                    style = MaterialTheme.typography.bodyMedium,
                )
                SectionTitle(language.pick("الفواصل", "Bookmarks"))
                SheetRow(
                    if (ayahMarked) language.pick("إزالة فاصل الآية", "Remove Ayah Bookmark") else language.pick("حفظ فاصل للآية", "Bookmark Ayah"),
                    "ayah-sheet-bookmark-ayah",
                ) {
                    tracker.toggleAyahBookmark(ayah.surah, ayah.ayah, page)
                    bookmarks++
                    onDismiss()
                }
                SheetRow(
                    if (pageMarked) language.pick("إزالة فاصل الصفحة", "Remove Page Bookmark") else language.pick("حفظ فاصل للصفحة", "Bookmark Page"),
                    "ayah-sheet-bookmark-page",
                ) {
                    tracker.togglePageBookmark(page, ayah.surah, ayah.ayah)
                    model.refreshBookmarkState()
                    bookmarks++
                    onDismiss()
                }
                SectionTitle(language.pick("حالة الحفظ", "Memorization status"))
                MemorizationStatus.entries.forEach { status ->
                    StatusRow(status, language, checked = store.status(ayah) == status, tag = "memo-ayah-status-${status.rawValue}") {
                        val plan = AyahMemorizationActions.statusPlan(store, ayah, label, status)
                        error = plan?.let { store.commit(it, onApplied) }
                        if (error == null) onDismiss()
                    }
                }
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(language.pick("قيد الحفظ", "Currently memorizing"), Modifier.weight(1f))
                    Switch(
                        checked = store.record(ayah)?.isCurrentlyLearning ?: false,
                        onCheckedChange = { value ->
                            AyahMemorizationActions.learningPlan(store, ayah, label, value)?.let { error = store.commit(it, onApplied) }
                        },
                        modifier = Modifier.testTag("memo-ayah-learning"),
                    )
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                SectionTitle("")
                SheetRow(language.pick("تحديد من هنا", "Start a range here"), "memo-range-start") { onStartRange(); onDismiss() }
                SheetRow(language.pick("تحديث حفظ الصفحة كلها", "Update the whole page"), "memo-ayah-page-all") { onDismiss(); onOpenPageSheet() }
            }
        }
    }
}

private fun noChange(language: AppLanguage) =
    language.pick("لا يوجد تغيير: كل هذه الآيات بهذه الحالة بالفعل.", "Nothing to change: all these ayat already have this status.")

@Composable
private fun ConfirmPlan(plan: BatchPlan, status: MemorizationStatus, language: AppLanguage, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val count = language.digits(plan.changes.size)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(language.pick("تأكيد التحديث", "Confirm update")) },
        text = { Text(language.pick("سيتم تحديث $count آية إلى «${status.titleAr}».", "$count ayat will be set to “${status.titleEn}”.")) },
        confirmButton = { Button(onClick = onConfirm) { Text(language.pick("تأكيد", "Confirm")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(language.pick("إلغاء", "Cancel")) } },
    )
}

/** The range chosen by two long presses: pick a status, save (iOS `UpdateSheet` opened on a span). */
@Composable
fun RangeUpdateSheet(
    from: AyahKey,
    to: AyahKey,
    model: ReaderViewModel,
    onApplied: (MemorizationToastState) -> Unit,
    onDismiss: () -> Unit,
) {
    val language = model.language
    val store = model.memorizationStore
    val selection = MemorizationSelection.Span(from, to)
    fun name(key: AyahKey) = "${model.surahNames[key.surah] ?: key.surah} ${language.digits(key.ayah)}"
    val (low, high) = if (compareValuesBy(from, to, { it.surah }, { it.ayah }) <= 0) from to to else to to from
    val label = if (low == high) name(low) else "${name(low)} ← ${name(high)}"
    val count = remember(from, to) { selection.resolve(store.index).size }
    var status by remember { mutableStateOf<MemorizationStatus?>(null) }
    var learning by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<BatchPlan?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    fun commit(plan: BatchPlan) {
        pending = null
        error = store.commit(plan, onApplied)
        if (error == null) onDismiss()
    }

    LargeSheet(language.pick("تحديث الحفظ", "Update memorization"), language, onDismiss) {
        LazyColumn(Modifier.weight(1f, fill = false)) {
            item {
                SectionTitle(language.pick("الحالة", "Status"))
                MemorizationStatus.entries.forEach { candidate ->
                    StatusRow(candidate, language, checked = status == candidate, tag = "memo-status-${candidate.rawValue}") { status = candidate }
                }
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(language.pick("قيد الحفظ", "Currently memorizing"), Modifier.weight(1f))
                    Switch(checked = learning, onCheckedChange = { learning = it })
                }
            }
        }
        Text("${language.digits(count)} ${language.pick("آية", "ayat")} · $label", style = MaterialTheme.typography.bodyMedium)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(
            onClick = {
                val chosen = status ?: return@Button
                val plan = store.plan(selection, label, chosen, if (learning) true else null)
                when {
                    plan.changes.isEmpty() -> error = noChange(language)
                    store.needsConfirmation(selection, plan) -> pending = plan
                    else -> commit(plan)
                }
            },
            enabled = status != null && count > 0,
            modifier = Modifier.fillMaxWidth().testTag("memo-update-apply"),
        ) { Text(language.pick("حفظ", "Save")) }
    }
    val chosen = status
    pending?.let { plan -> if (chosen != null) ConfirmPlan(plan, chosen, language, { commit(plan) }, { pending = null }) }
}

/** «تحديث حفظ الصفحة كلها»: one status for the page, or for chosen ayat of it (iOS `PageSheet`). */
@Composable
fun PageUpdateSheet(page: Int, model: ReaderViewModel, onApplied: (MemorizationToastState) -> Unit, onDismiss: () -> Unit) {
    val language = model.language
    val store = model.memorizationStore
    val keys = remember(page) { store.index.ayatOnPage(page) }
    var picking by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<AyahKey>()) }
    var pending by remember { mutableStateOf<Pair<BatchPlan, MemorizationStatus>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val label = language.pick("صفحة ${language.digits(page)}", "Page $page")

    fun commit(plan: BatchPlan) {
        pending = null
        error = store.commit(plan, onApplied)
        if (error == null) onDismiss()
    }

    LargeSheet(language.pick("حفظ الصفحة ${language.digits(page)}", "Page $page memorization"), language, onDismiss) {
        LazyColumn {
            item {
                val progress = store.pageProgress(page)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(statusShape(progress.state), color = statusTint(progress.state), fontWeight = FontWeight.Bold)
                    Text(language.pick(progress.state.titleAr, progress.state.titleEn), fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(8.dp))
                MemoMixBar(progress.mix.fractions, 8)
                Text(
                    pageMasteredSummary(progress.mix.masteredAyahs, progress.mix.ayahCount, language),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 6.dp).testTag("memo-page-summary"),
                )
                SectionTitle(if (picking) language.pick("الحالة للآيات المحددة", "Status for the chosen ayat") else language.pick("الصفحة كلها", "The whole page"))
                MemorizationStatus.entries.forEach { status ->
                    StatusRow(status, language, checked = false, tag = "memo-page-status-${status.rawValue}", enabled = !picking || selected.isNotEmpty()) {
                        val selection = if (picking) MemorizationSelection.Ayat(selected) else MemorizationSelection.PageRange(page..page)
                        val plan = store.plan(selection, label, status)
                        when {
                            plan.changes.isEmpty() -> error = noChange(language)
                            store.needsConfirmation(selection, plan) -> pending = plan to status
                            else -> commit(plan)
                        }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                SectionTitle(if (picking) language.pick("اختر الآيات", "Choose ayat") else "")
                if (!picking) SheetRow(language.pick("تحديد آيات فقط", "Choose ayat only"), "memo-page-pick") { picking = true }
            }
            if (picking) items(keys, key = { it.toString() }) { key ->
                SheetRow(
                    "${model.surahNames[key.surah].orEmpty()} ${language.digits(key.ayah)}",
                    "memo-page-ayah-row-${key.surah}-${key.ayah}",
                    leading = { Checkbox(checked = key in selected, onCheckedChange = null) },
                    trailing = { Text(statusShape(store.status(key)), color = statusTint(store.status(key))) },
                ) { selected = if (key in selected) selected - key else selected + key }
            }
        }
    }
    pending?.let { (plan, status) -> ConfirmPlan(plan, status, language, { commit(plan) }, { pending = null }) }
}

internal fun pageMasteredSummary(mastered: Int, total: Int, language: AppLanguage): String =
    if (language == AppLanguage.ENGLISH) "$mastered of $total ayat mastered"
    else "${ArabicDigits.formatWhole(mastered.toLong())} من ${ArabicDigits.formatWhole(total.toLong())} آيات متقنة"

/** Shown while the start of a range is stored. */
@Composable
fun RangePill(start: AyahKey, model: ReaderViewModel, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val language = model.language
    val name = model.surahNames[start.surah] ?: "${start.surah}"
    CompositionLocalProvider(LocalLayoutDirection provides language.direction) {
        Surface(modifier.padding(horizontal = 16.dp), shape = RoundedCornerShape(50), shadowElevation = 6.dp, color = MaterialTheme.colorScheme.surface) {
            Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    language.pick("من $name ${language.digits(start.ayah)} — اختر آية النهاية", "From $name ${start.ayah} — choose the last ayah"),
                    Modifier.weight(1f, fill = false).testTag("memo-range-pill"),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                TextButton(onClick = onCancel, modifier = Modifier.testTag("memo-range-cancel")) { Text(language.pick("إلغاء", "Cancel"), fontWeight = FontWeight.Bold) }
            }
        }
    }
}

private fun milestoneText(milestone: Milestone, model: ReaderViewModel): String {
    val language = model.language
    return when (milestone) {
        is Milestone.SurahCompleted -> (model.surahNames[milestone.surah] ?: "${milestone.surah}").let { language.pick("أتممت حفظ سورة $it", "You completed surah $it") }
        is Milestone.JuzCompleted -> language.pick("أتممت حفظ الجزء ${language.digits(milestone.juz)}", "You completed juz ${milestone.juz}")
        is Milestone.Percent -> language.pick("أتممت ${language.digits(milestone.percent)}٪ من القرآن", "You reached ${milestone.percent}% of the Quran")
        Milestone.QuranCompleted -> language.pick("أتممت حفظ القرآن الكريم", "You completed memorizing the Quran")
    }
}

/** «تم تحديث N آية — تراجع», for a few seconds after an update made from the page. */
@Composable
fun MemorizationUndoToast(state: MemorizationToastState, model: ReaderViewModel, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val language = model.language
    val context = LocalContext.current
    var failure by remember(state.batchID) { mutableStateOf<String?>(null) }
    LaunchedEffect(state.batchID, failure) {
        val assistive = context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true
        delay(if (assistive) 60_000 else 8_000)
        onDone()
    }
    CompositionLocalProvider(LocalLayoutDirection provides language.direction) {
        Surface(
            modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite },
            shape = RoundedCornerShape(14.dp),
            shadowElevation = 6.dp,
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.clickable(onClick = onDone).padding(horizontal = 16.dp, vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        failure ?: language.pick("تم تحديث ${language.digits(state.changed)} آية", "Updated ${state.changed} ayat"),
                        Modifier.weight(1f),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (failure == null) TextButton(onClick = {
                        runCatching { model.memorizationStore.undo(state.batchID) }
                            .onSuccess { onDone() }
                            .onFailure { failure = it.message ?: language.pick("تعذر التراجع", "Could not undo") }
                    }) { Text(language.pick("تراجع", "Undo"), fontWeight = FontWeight.Bold) }
                }
                state.milestones.forEach { Text(milestoneText(it, model), fontSize = 12.sp, color = statusTint(MemorizationStatus.MASTERED)) }
            }
        }
    }
}
