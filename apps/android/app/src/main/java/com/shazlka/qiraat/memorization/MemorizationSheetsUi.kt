package com.shazlka.qiraat.memorization

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shazlka.qiraat.core.MUSHAF_PAGE_COUNT
import com.shazlka.qiraat.core.Surah

private enum class UpdateMode(val title: String) { SURAH("سورة"), AYAT("آيات"), PAGES("صفحات"), JUZ("جزء"), CUSTOM("") }

/** The controls of the update sheet for a preselected range, as iOS `initialValues`. */
internal data class UpdateValues(
    val mode: String = "SURAH",
    val custom: MemorizationSelection? = null,
    val surah: Int = 1,
    val fromAyah: Int = 1,
    val toAyah: Int = 7,
    val fromPage: Int = 1,
    val toPage: Int = 1,
    val juz: Int = 1,
) {
    companion object {
        fun from(selection: MemorizationSelection?): UpdateValues = when {
            selection == null -> UpdateValues()
            selection is MemorizationSelection.Surah -> UpdateValues(surah = selection.number)
            selection is MemorizationSelection.AyahRange ->
                UpdateValues("AYAT", surah = selection.surah, fromAyah = selection.from, toAyah = selection.to)
            selection is MemorizationSelection.PageRange ->
                UpdateValues("PAGES", fromPage = selection.pages.first, toPage = selection.pages.last)
            selection is MemorizationSelection.Juz -> UpdateValues("JUZ", juz = selection.number)
            selection is MemorizationSelection.Span && selection.from.surah == selection.to.surah -> UpdateValues(
                "AYAT", surah = selection.from.surah,
                fromAyah = minOf(selection.from.ayah, selection.to.ayah), toAyah = maxOf(selection.from.ayah, selection.to.ayah),
            )
            else -> UpdateValues("CUSTOM", custom = selection)
        }
    }

    fun selection(): MemorizationSelection = when (mode) {
        "SURAH" -> MemorizationSelection.Surah(surah)
        "AYAT" -> MemorizationSelection.AyahRange(surah, fromAyah, toAyah)
        "PAGES" -> {
            val a = fromPage.coerceIn(1, MUSHAF_PAGE_COUNT)
            val b = toPage.coerceIn(1, MUSHAF_PAGE_COUNT)
            MemorizationSelection.PageRange(minOf(a, b)..maxOf(a, b))
        }
        "JUZ" -> MemorizationSelection.Juz(juz)
        else -> custom ?: MemorizationSelection.Ayat(emptySet())
    }
}

/** Matches iOS `UpdateSheet`: an off switch leaves existing `is_learning` unchanged (`null`). */
internal fun updateSheetLearningArg(checked: Boolean): Boolean? = if (checked) true else null

@Composable
internal fun FullScreenSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) { content() }
    }
}

@Composable
internal fun MemorizationParityUpdateDialog(
    store: MemorizationStore,
    surahs: List<Surah>,
    initial: MemorizationSelection?,
    onDismiss: () -> Unit,
    onApplied: (MemorizationStore.ApplyResult) -> Unit,
) {
    var values by remember { mutableStateOf(UpdateValues.from(initial)) }
    var status by remember { mutableStateOf<MemorizationStatus?>(null) }
    var learning by remember { mutableStateOf(false) }
    var setCurrent by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var pickingSurah by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<BatchPlan?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val names = remember(surahs) { surahNames(surahs) }
    val selection = values.selection()
    val count = remember(selection) { selection.resolve(store.index).size }
    val label = memoSelectionLabel(selection, names)

    fun commit(plan: BatchPlan) {
        try {
            val result = store.apply(plan)
            if (setCurrent) {
                val keys = selection.resolve(store.index)
                if (keys.isNotEmpty()) store.currentPosition = keys.first() to keys.last()
            }
            onApplied(result)
        } catch (e: Exception) {
            error = e.message ?: "تعذر التحديث"
        }
    }

    FullScreenSheet(onDismiss) {
        MemoScaffold("تحديث الحفظ", onDismiss, backTitle = "إلغاء") { padding ->
            Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
                LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        OutlinedTextField(
                            search, { search = it },
                            placeholder = { Text("اكتب: يس · البقرة ٢٥٥ · صفحة ٥٨٢", fontSize = 13.sp) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {
                                SelectionParser.parse(search, names, store.index)?.let { values = UpdateValues.from(it.asSelection) }
                            }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            UpdateMode.entries.filter { it != UpdateMode.CUSTOM }.forEach { mode ->
                                FilterChip(
                                    selected = values.mode == mode.name,
                                    onClick = { values = values.copy(mode = mode.name) },
                                    label = { Text(mode.title, Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (values.mode == "SURAH" || values.mode == "AYAT") {
                                MemoValueRow(
                                    "السورة",
                                    "${memoNumber(values.surah)}. ${names[values.surah].orEmpty()}",
                                    Modifier.heightIn(min = 48.dp).clickable { pickingSurah = true },
                                )
                            }
                            when (values.mode) {
                                "AYAT" -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    NumberField("من آية", values.fromAyah, Modifier.weight(1f)) { values = values.copy(fromAyah = it) }
                                    NumberField("إلى آية", values.toAyah, Modifier.weight(1f)) { values = values.copy(toAyah = it) }
                                }
                                "PAGES" -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    NumberField("من صفحة", values.fromPage, Modifier.weight(1f)) { values = values.copy(fromPage = it) }
                                    NumberField("إلى صفحة", values.toPage, Modifier.weight(1f)) { values = values.copy(toPage = it) }
                                }
                                "JUZ" -> (1..30).chunked(6).forEach { row ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        row.forEach { number ->
                                            Box(
                                                Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(8.dp))
                                                    .background(
                                                        if (values.juz == number) memoColor(MemorizationStatus.MASTERED).copy(alpha = .25f)
                                                        else MaterialTheme.colorScheme.onSurface.copy(alpha = .06f),
                                                    )
                                                    .clickable { values = values.copy(juz = number) },
                                                contentAlignment = Alignment.Center,
                                            ) { Text(memoNumber(number), fontSize = 14.sp) }
                                        }
                                    }
                                }
                                "CUSTOM" -> Text(label, fontSize = 14.sp)
                            }
                        }
                    }
                    item { Text("الحالة", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    items(MemorizationStatus.entries) { candidate ->
                        MemoStatusRow(candidate, if (status == candidate) "✓" else "", Modifier.heightIn(min = 44.dp).clickable { status = candidate })
                    }
                    item {
                        SwitchRow("قيد الحفظ", learning) { learning = it }
                        SwitchRow("اجعله موضع الحفظ الحالي", setCurrent) { setCurrent = it }
                    }
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${memoNumber(count)} آية · $label", fontSize = 14.sp)
                    Button(
                        onClick = {
                            val chosen = status ?: return@Button
                            val plan = store.plan(selection, label, chosen, updateSheetLearningArg(learning))
                            when {
                                plan.changes.isEmpty() -> error = "لا يوجد تغيير: كل هذه الآيات بهذه الحالة بالفعل."
                                store.needsConfirmation(selection, plan) -> pending = plan
                                else -> commit(plan)
                            }
                        },
                        enabled = status != null && count > 0,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = memoColor(MemorizationStatus.MASTERED)),
                    ) { Text("حفظ") }
                }
            }
        }
    }

    if (pickingSurah) {
        AlertDialog(
            onDismissRequest = { pickingSurah = false },
            title = { Text("السورة") },
            text = {
                LazyColumn {
                    items(surahs, key = { it.number }) { surah ->
                        Text(
                            "${memoNumber(surah.number)}. ${surah.name}",
                            Modifier.fillMaxWidth().clickable {
                                val ayat = maxOf(1, store.index.ayahCount(surah.number))
                                values = values.copy(
                                    surah = surah.number,
                                    fromAyah = minOf(values.fromAyah, ayat),
                                    toAyah = values.toAyah.coerceIn(1, ayat),
                                )
                                pickingSurah = false
                            }.padding(vertical = 12.dp),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { pickingSurah = false }) { Text("إلغاء") } },
        )
    }
    pending?.let { plan ->
        val same = if (plan.unchangedCount > 0) " (${memoNumber(plan.unchangedCount)} منها بهذه الحالة بالفعل)" else ""
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("تأكيد التحديث") },
            text = { Text("سيتم تحديث ${memoNumber(plan.changes.size)} آية من $label إلى «${status?.let(::memoLabel).orEmpty()}».$same") },
            confirmButton = { Button(onClick = { pending = null; commit(plan) }) { Text("تأكيد") } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("إلغاء") } },
        )
    }
    error?.let { message ->
        AlertDialog(
            onDismissRequest = { error = null },
            title = { Text("تعذر التحديث") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { error = null }) { Text("حسنًا") } },
        )
    }
}

@Composable
private fun SwitchRow(title: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontSize = 14.sp)
        Switch(checked, change)
    }
}

@Composable
private fun NumberField(title: String, value: Int, modifier: Modifier, change: (Int) -> Unit) {
    // The text is kept apart from the value so the field can be emptied while typing.
    var text by remember { mutableStateOf(value.toString()) }
    LaunchedEffect(value) { if (SelectionParser.latinDigits(text).toIntOrNull() != value) text = value.toString() }
    OutlinedTextField(
        value = text,
        onValueChange = { typed ->
            text = typed
            SelectionParser.latinDigits(typed).toIntOrNull()?.let(change)
        },
        label = { Text(title, fontSize = 12.sp) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        modifier = modifier,
    )
}

/** Rating a recitation never changes the status; it only schedules the next review. */
@Composable
internal fun MemorizationReviewDialog(
    selection: MemorizationSelection,
    title: String,
    store: MemorizationStore,
    onDismiss: () -> Unit,
    onFinished: (MemorizationStore.ApplyResult) -> Unit,
) {
    val version = store.version
    val count = remember(selection, version) { store.reviewPlan(selection, title, ReviewResult.GOOD).changes.size }
    var error by remember { mutableStateOf<String?>(null) }
    FullScreenSheet(onDismiss) {
        MemoScaffold("مراجعة", onDismiss, backTitle = "إغلاق") { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                MemoCard(null) {
                    Text(title, fontWeight = FontWeight.Bold)
                    Text(if (count == 0) "لا توجد آيات محفوظة في هذا النطاق" else "${memoNumber(count)} آية للمراجعة", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (count > 0) {
                    MemoCard("كيف كانت التلاوة؟") {
                        listOf(ReviewResult.EXCELLENT to "ممتاز", ReviewResult.GOOD to "جيد", ReviewResult.MISTAKES to "أخطاء", ReviewResult.FORGOT to "لم أتذكر").forEach { (result, name) ->
                            Text(
                                name,
                                Modifier.fillMaxWidth().clickable {
                                    try {
                                        onFinished(store.apply(store.reviewPlan(selection, title, result)))
                                    } catch (e: Exception) {
                                        error = e.message ?: "تعذرت المراجعة"
                                    }
                                }.padding(vertical = 12.dp),
                            )
                        }
                    }
                    Text("المراجعة لا تغيّر حالة الحفظ، بل تحدد موعد المراجعة القادمة.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    error?.let { message ->
        AlertDialog(
            onDismissRequest = { error = null },
            title = { Text("تعذرت المراجعة") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { error = null }) { Text("حسنًا") } },
        )
    }
}
