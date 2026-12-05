package com.shazlka.qiraat.memorization

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.core.Surah
import com.shazlka.qiraat.reading.ArabicDigits
import java.time.Instant

private val sortTitles = mapOf(
    MemorizationSurahSort.MUSHAF_ORDER to "ترتيب المصحف",
    MemorizationSurahSort.MOST_MEMORIZED to "الأكثر حفظاً",
    MemorizationSurahSort.LEAST_MEMORIZED to "الأقل حفظاً",
)

private val surahFilterTitles = mapOf(
    MemorizationSurahFilter.ALL to "الكل",
    MemorizationSurahFilter.COMPLETE to "المكتمل",
    MemorizationSurahFilter.INCOMPLETE to "غير المكتمل",
    MemorizationSurahFilter.CURRENTLY_LEARNING to "قيد الحفظ",
    MemorizationSurahFilter.NEEDS_REVIEW to "يحتاج مراجعة",
)

@Composable
internal fun MemorizationSurahListScreen(
    store: MemorizationStore,
    surahs: List<Surah>,
    onBack: () -> Unit,
    openSurah: (Int) -> Unit,
) {
    var search by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(MemorizationSurahSort.MUSHAF_ORDER) }
    var filter by rememberSaveable { mutableStateOf(MemorizationSurahFilter.ALL) }
    val version = store.version
    val progress = remember(store, version) { store.snapshot.surahs.associateBy { it.surah } }
    val displayed = remember(store, version, surahs, search, sort, filter) {
        MemorizationParityQuery.surahs(surahs, progress, store.allRecords, search, sort, filter, Instant.now())
    }
    MemoScaffold("السور", onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(search, { search = it }, placeholder = { Text("ابحث عن سورة...") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                OptionMenu("الترتيب: ${sortTitles.getValue(sort)}", sortTitles) { sort = it }
                OptionMenu("تصفية: ${surahFilterTitles.getValue(filter)}", surahFilterTitles) { filter = it }
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
                items(displayed, key = { it.number }) { surah ->
                    val row = progress[surah.number]
                    Column(Modifier.fillMaxWidth().clickable { openSurah(surah.number) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${memoNumber(surah.number)}. ${surah.name}", fontWeight = FontWeight.Bold)
                            Text(ArabicDigits.percent(row?.strictPercent ?: 0.0), color = memoColor(MemorizationStatus.MASTERED), fontWeight = FontWeight.SemiBold)
                        }
                        Text("متقن: ${memoNumber(row?.counts?.get(MemorizationStatus.MASTERED) ?: 0)} / ${memoNumber(surah.ayahCount)}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        MemoMixBar(row?.counts.orEmpty().asShares(), 3)
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun <T> OptionMenu(label: String, options: Map<T, String>, select: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilledTonalButton(onClick = { open = true }, shape = RoundedCornerShape(8.dp)) { Text(label, fontSize = 13.sp) }
        DropdownMenu(open, { open = false }) {
            options.forEach { (value, title) -> DropdownMenuItem(text = { Text(title) }, onClick = { select(value); open = false }) }
        }
    }
}

@Composable
internal fun MemorizationSurahDetailScreen(
    number: Int,
    store: MemorizationStore,
    surahs: List<Surah>,
    onBack: () -> Unit,
    openMushaf: (Int) -> Unit,
    update: () -> Unit,
) {
    val version = store.version
    val name = surahs.firstOrNull { it.number == number }?.name ?: memoNumber(number)
    val progress = store.snapshot.surahs.firstOrNull { it.surah == number }
    val records = remember(store, version) { store.allRecords }
    val keys = store.index.ayatOfSurah(number)
    val runs = remember(records, number) { MemorizationDetailRules.runs(number, records, store.index) }
    val lastReview = keys.mapNotNull { records[it]?.lastReviewedAt }.maxOrNull()
    val lastMemorized = keys.filter { ReviewEngine.isMemorized(records[it]?.status ?: MemorizationStatus.NOT_MEMORIZED) }.maxOfOrNull { it.ayah }
    val strength = remember(records, number) { MemorizationDetailRules.weakestStrength(keys, records, Instant.now()) }
    val pages = store.index.pagesOfSurah(number)
    MemoScaffold("سورة $name", onBack) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
            item {
                MemoCard(null) {
                    Text("سورة $name", Modifier.fillMaxWidth(), textAlign = TextAlign.Center, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        MemorizationFigure(ArabicDigits.percent(progress?.strictPercent ?: 0.0), "الحفظ المتقن", memoColor(MemorizationStatus.MASTERED))
                        MemorizationFigure(ArabicDigits.percent(progress?.learningPercent ?: 0.0), "تقدم الحفظ", memoColor(MemorizationStatus.MEMORIZED_WITH_ERRORS))
                    }
                }
            }
            item {
                MemoCard("شريط الآيات") {
                    // A Row follows the layout direction, so ayah 1 starts on the right.
                    Row(
                        Modifier.fillMaxWidth().height(28.dp).clip(RoundedCornerShape(6.dp)),
                        horizontalArrangement = Arrangement.spacedBy(if (runs.size <= 60) 1.dp else 0.dp),
                    ) {
                        runs.forEach { run ->
                            val spoken = if (run.from == run.to) "${memoLabel(run.status)}، الآية ${memoNumber(run.from)}"
                            else "${memoLabel(run.status)}، الآيات ${memoNumber(run.from)} إلى ${memoNumber(run.to)}"
                            Box(
                                Modifier.weight((run.to - run.from + 1).toFloat()).fillMaxHeight()
                                    .background(memoColor(run.status))
                                    .clickable { openMushaf(store.index.page(AyahKey(number, run.from)) ?: 1) }
                                    .semantics { contentDescription = spoken },
                            )
                        }
                    }
                }
            }
            item {
                MemoCard("توزيع الآيات") {
                    MemorizationStatus.entries.forEach { MemoStatusRow(it, memoNumber(progress?.counts?.get(it) ?: 0)) }
                }
            }
            item {
                MemoCard("معلومات السورة") {
                    MemoValueRow("الصفحات", pages?.let { if (it.first == it.last) "صفحة ${memoNumber(it.first)}" else "الصفحات ${memoNumber(it.first)}–${memoNumber(it.last)}" }.orEmpty())
                    MemoValueRow("آخر مراجعة", lastReview?.let(::memoDate) ?: "لم تتم المراجعة")
                    MemoValueRow("قوة المراجعة", memoStrengthLabel(strength))
                    MemoValueRow("آخر آية محفوظة", lastMemorized?.let { "الآية ${memoNumber(it)}" } ?: "لا شيء بعد")
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(update, Modifier.fillMaxWidth().height(48.dp), colors = ButtonDefaults.buttonColors(containerColor = memoColor(MemorizationStatus.MASTERED))) { Text("تحديث") }
                    OutlinedButton({ openMushaf(pages?.first ?: 1) }, Modifier.fillMaxWidth().height(48.dp)) { Text("فتح في المصحف") }
                }
            }
        }
    }
}

@Composable
internal fun MemorizationPageGridScreen(store: MemorizationStore, onBack: () -> Unit, openPage: (Int) -> Unit) {
    MemoScaffold("الصفحات", onBack) { padding ->
        LazyVerticalGrid(
            GridCells.Adaptive(52.dp),
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                MemoCard(null, Modifier.padding(bottom = 6.dp)) {
                    MemorizationStatus.entries.chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth()) {
                            pair.forEach { status ->
                                Row(Modifier.weight(1f)) {
                                    Text(memoShape(status), Modifier.width(26.dp), color = memoColor(status), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    Text(memoLabel(status), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    Text("حالة الصفحة هي حالة أضعف آية فيها", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(store.snapshot.pages, key = { it.page }) { progress ->
                val color = memoColor(progress.state)
                val spoken = "صفحة ${memoNumber(progress.page)}: ${memoLabel(progress.state)}، ${memoNumber(progress.mix.masteredAyahs)} من ${memoNumber(progress.mix.ayahCount)} آيات متقنة"
                Surface(
                    onClick = { openPage(progress.page) },
                    modifier = Modifier.heightIn(min = 52.dp).semantics { contentDescription = spoken },
                    shape = RoundedCornerShape(8.dp),
                    color = color.copy(alpha = .08f),
                    border = BorderStroke(.5.dp, color.copy(alpha = .35f)),
                ) {
                    Column(Modifier.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(memoNumber(progress.page), fontSize = 11.sp)
                        Text(memoShape(progress.state), color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        MemoMixBar(progress.mix.fractions, 2, Modifier.padding(horizontal = 4.dp))
                    }
                }
            }
        }
    }
}

/** Android-only: the per-juz progress list. Tapping a juz opens its first page. */
@Composable
internal fun MemorizationJuzListScreen(store: MemorizationStore, onBack: () -> Unit, openPage: (Int) -> Unit) {
    MemoScaffold("الأجزاء (٣٠)", onBack) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
        ) {
            items(store.snapshot.juz, key = { it.juz }) { juz ->
                JuzMemorizationRow(juz) { store.index.pagesOfJuz(juz.juz)?.first?.let(openPage) }
            }
        }
    }
}

private sealed interface AyahListRow {
    data class SurahHeader(val surah: Int) : AyahListRow
    data class PageHeader(val surah: Int, val page: Int) : AyahListRow
    data class Ayah(val key: AyahKey, val page: Int) : AyahListRow
}

@Composable
internal fun MemorizationAyahListScreen(
    initial: MemorizationAyahFilter,
    store: MemorizationStore,
    surahs: List<Surah>,
    onBack: () -> Unit,
    openMushaf: (Int) -> Unit,
) {
    var filter by rememberSaveable { mutableStateOf(initial) }
    val version = store.version
    val rows = remember(store, version, filter) {
        buildList<AyahListRow> {
            var surah = 0
            var page = 0
            for (key in MemorizationParityQuery.ayat(filter, store.allRecords, store.index, Instant.now())) {
                val keyPage = store.index.page(key) ?: 1
                if (key.surah != surah) {
                    surah = key.surah
                    page = 0
                    add(AyahListRow.SurahHeader(surah))
                }
                if (keyPage != page) {
                    page = keyPage
                    add(AyahListRow.PageHeader(surah, page))
                }
                add(AyahListRow.Ayah(key, keyPage))
            }
        }
    }
    val names = remember(surahs) { surahNames(surahs) }
    val title = when (filter) {
        MemorizationAyahFilter.DUE_FOR_REVIEW -> "مستحقة للمراجعة"
        MemorizationAyahFilter.CURRENTLY_LEARNING -> "قيد الحفظ"
        else -> memoLabel(MemorizationStatus.valueOf(filter.name))
    }
    MemoScaffold(title, onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MemorizationStatus.entries.forEach { status ->
                    val candidate = MemorizationAyahFilter.valueOf(status.name)
                    AyahChip("${memoShape(status)} ${memoLabel(status)}", memoColor(status), filter == candidate) { filter = candidate }
                }
                AyahChip("مستحقة للمراجعة", memoCaution(), filter == MemorizationAyahFilter.DUE_FOR_REVIEW) { filter = MemorizationAyahFilter.DUE_FOR_REVIEW }
                AyahChip("قيد الحفظ", memoInfo(), filter == MemorizationAyahFilter.CURRENTLY_LEARNING) { filter = MemorizationAyahFilter.CURRENTLY_LEARNING }
            }
            if (rows.isEmpty()) {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text("لا توجد آيات", fontWeight = FontWeight.Bold)
                    Text("لا توجد آيات تطابق هذا التصنيف.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(rows) { row ->
                        when (row) {
                            is AyahListRow.SurahHeader -> Text(
                                names[row.surah] ?: memoNumber(row.surah),
                                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
                                fontWeight = FontWeight.Bold,
                            )
                            is AyahListRow.PageHeader -> Text(
                                "صفحة ${memoNumber(row.page)}",
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                                fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            is AyahListRow.Ayah -> {
                                val status = store.status(row.key)
                                Row(Modifier.fillMaxWidth().clickable { openMushaf(row.page) }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(memoShape(status), color = memoColor(status), fontWeight = FontWeight.Bold, modifier = Modifier.width(36.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text("${names[row.key.surah] ?: memoNumber(row.key.surah)} ${memoNumber(row.key.ayah)}", fontWeight = FontWeight.Medium)
                                        Text("صفحة ${memoNumber(row.page)}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Text("‹", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AyahChip(title: String, color: Color, selected: Boolean, action: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = action,
        label = { Text(title, fontSize = 12.sp) },
        shape = RoundedCornerShape(50),
        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = color.copy(alpha = .18f), selectedLabelColor = color),
    )
}
