package com.shazlka.qiraat.mutshabehat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shazlka.qiraat.reader.ReaderViewModel
import com.shazlka.qiraat.reader.rememberUthmanicFont
import com.shazlka.qiraat.search.AyahSearchResult
import com.shazlka.qiraat.search.QuranSearchMode
import com.shazlka.qiraat.settings.AppLanguage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** The kinds a word can be painted with, in the iOS brush order. */
private val brushTypes = listOf("shared", "diff", "diff2", "diff3", "addition", "unique")

@Composable
internal fun PartDot(type: String) {
    val color = partVisualStyles[type]?.foreground(isDarkSurface()) ?: Color.Gray
    Box(Modifier.size(8.dp).background(color, CircleShape))
}

@Composable
internal fun ColoringMenu(onAutoColor: () -> Unit, onWordLinker: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) { Icon(Icons.Default.Tune, contentDescription = "خيارات التلوين") }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text("تلوين تلقائي") }, onClick = { expanded = false; onAutoColor() })
            DropdownMenuItem(text = { Text("ربط وتلوين الكلمات") }, onClick = { expanded = false; onWordLinker() })
        }
    }
}

@Composable
private fun ToolDialog(
    title: String,
    onDismiss: () -> Unit,
    confirm: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss) { Text("إلغاء") }
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    confirm?.invoke()
                }
                HorizontalDivider()
                content()
            }
        }
    }
}

/** iOS `MutshabehatQuranSearchView`: search the Quran, tick ayaat, add them to the group. */
@Composable
internal fun QuranVersePicker(model: ReaderViewModel, onDismiss: () -> Unit, onAdd: (List<PersonalVerse>) -> Unit) {
    var query by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(QuranSearchMode.SMART) }
    var results by remember { mutableStateOf(emptyList<AyahSearchResult>()) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var searching by remember { mutableStateOf(false) }

    LaunchedEffect(query, mode) {
        if (query.isBlank()) {
            results = emptyList()
            searching = false
            return@LaunchedEffect
        }
        delay(250)
        searching = true
        results = try {
            model.searchQuran(query.trim(), mode).distinctBy { it.ayah }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
        // Only ticks that are still on screen can be added.
        selected = selected intersect results.map { it.key }.toSet()
        searching = false
    }

    ToolDialog("إضافة آيات من القرآن", onDismiss) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = if (query.isEmpty()) null else {
                { IconButton(onClick = { query = ""; selected = emptySet() }) { Icon(Icons.Default.Clear, "مسح البحث") } }
            },
            placeholder = { Text("ابحث عن آية أو كلمة من القرآن...") },
        )
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(QuranSearchMode.SMART to "ذكي", QuranSearchMode.EXACT to "مطابق", QuranSearchMode.BROAD to "موسع").forEach { (value, label) ->
                FilterChip(selected = mode == value, onClick = { mode = value }, label = { Text(label) })
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                searching -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                results.isEmpty() -> if (query.isNotBlank()) Text("لا توجد نتائج مطابقة", Modifier.align(Alignment.Center))
                else -> LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                    item { Text("${results.size} نتيجة بحث", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    items(results, key = { it.key }) { result ->
                        val ticked = result.key in selected
                        Row(
                            Modifier.fillMaxWidth()
                                .toggleable(ticked, role = Role.Checkbox) { selected = if (it) selected + result.key else selected - result.key }
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                if (ticked) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                                contentDescription = null,
                                tint = if (ticked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("${surahTitle(model, result.ayah.surah)} — آية ${result.ayah.ayah}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                Text(result.text, fontFamily = rememberUthmanicFont(), fontSize = 21.sp, lineHeight = 34.sp)
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
        if (selected.isNotEmpty()) {
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("تم تحديد ${selected.size} آية", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Button(onClick = {
                    onAdd(results.filter { it.key in selected }.map { verseFromAyah(surahTitle(model, it.ayah.surah), it.ayah.ayah, it.text) })
                }) { Text("إضافة للمجموعة") }
            }
        }
    }
}

private val AyahSearchResult.key: String get() = "${ayah.surah}:${ayah.ayah}"

private fun surahTitle(model: ReaderViewModel, surah: Int) = model.surahNames[surah] ?: "سورة $surah"

/** iOS `AutoColorPickerView`: pick any two verses, preview the comparison, apply it. */
@Composable
internal fun AutoColorPicker(
    verses: List<PersonalVerse>,
    onDismiss: () -> Unit,
    language: AppLanguage = AppLanguage.ARABIC,
    onApply: (List<PersonalVerse>) -> Unit,
) {
    var first by remember { mutableIntStateOf(0) }
    var second by remember { mutableIntStateOf(1) }
    val ready = first != second && verses.getOrNull(first)?.text?.isNotBlank() == true && verses.getOrNull(second)?.text?.isNotBlank() == true
    val preview = remember(verses, first, second) { autoColorVerses(verses, first, second) }

    ToolDialog(
        "تلوين تلقائي",
        onDismiss,
        confirm = { TextButton(onClick = { onApply(preview) }, enabled = ready) { Text("تطبيق التلوين", fontWeight = FontWeight.Bold) } },
    ) {
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Text("التلوين التلقائي للفروقات", fontWeight = FontWeight.Bold)
                Text("يقارن آيتين كلمةً كلمة ويعيّن أنواع الفروقات (مشترك، اختلاف، زيادة، فريد) تلقائياً.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) { VerseChoice("الآية الأولى (المرجع)", verses, first) { first = it } }
                    Column(Modifier.weight(1f)) { VerseChoice("الآية الثانية (المقارنة)", verses, second) { second = it } }
                }
            }
            if (first == second) item { Text("يرجى اختيار آيتين مختلفتين للمقارنة", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error) }
            if (ready) {
                listOf(first, second).forEach { index ->
                    item {
                        Text("معاينة الآية ${index + 1} (${verses[index].surah} : ${verses[index].ayah})", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        ElevatedCard(Modifier.fillMaxWidth()) { ColoredVerseText(preview[index].parts, Modifier.fillMaxWidth().padding(12.dp), language = language) }
                    }
                }
            }
            item { Text("ملاحظة: سيتم استبدال الأجزاء الحالية للآيتين بنتيجة المقارنة.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun VerseChoice(caption: String, verses: List<PersonalVerse>, selected: Int, onSelect: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    fun title(index: Int) = verses.getOrNull(index)?.let { "${index + 1}. ${it.surah.ifEmpty { "آية" }} — ${it.ayah}" }.orEmpty()
    Text(caption, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Box {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) { Text(title(selected), maxLines = 1) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            verses.indices.forEach { index -> DropdownMenuItem(text = { Text(title(index)) }, onClick = { onSelect(index); expanded = false }) }
        }
    }
}

/** iOS `WordLinkerView`: choose a kind, then tap words to paint them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WordLinker(verses: List<PersonalVerse>, onDismiss: () -> Unit, onApply: (List<PersonalVerse>) -> Unit) {
    var words by remember { mutableStateOf(verses.map(::linkerWords)) }
    var brush by remember { mutableStateOf("shared") }
    val font = rememberUthmanicFont()
    val dark = isDarkSurface()

    fun repaint(verse: Int, change: (Int, LinkerWord) -> LinkerWord) {
        words = words.mapIndexed { index, list -> if (index == verse) list.mapIndexed(change) else list }
    }

    ToolDialog(
        "ربط الكلمات",
        onDismiss,
        confirm = { TextButton(onClick = { onApply(applyLinkerWords(verses, words)) }) { Text("تطبيق", fontWeight = FontWeight.Bold) } },
    ) {
        Text("اختر نوع التلوين ثم اضغط على الكلمات لتلوينها:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (listOf("normal") + brushTypes).forEach { type ->
                FilterChip(
                    selected = brush == type,
                    onClick = { brush = type },
                    label = { Text(partVisualStyles[type]?.title ?: "عادي", fontWeight = FontWeight.Bold) },
                    leadingIcon = if (type == "normal") null else ({ PartDot(type) }),
                )
            }
        }
        HorizontalDivider()
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            itemsIndexed(verses, key = { _, verse -> verse.id }) { verseIndex, verse ->
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${verseIndex + 1}. ${verse.surah} — آية ${verse.ayah}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                            Spacer(Modifier.width(8.dp))
                            TextButton(onClick = { repaint(verseIndex) { _, word -> word.copy(type = "normal") } }) { Text("إعادة تعيين", fontSize = 11.sp) }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            words[verseIndex].forEachIndexed { wordIndex, word ->
                                val style = partVisualStyles[word.type]
                                Text(
                                    word.text,
                                    fontFamily = font,
                                    fontSize = 21.sp,
                                    color = style?.foreground(dark) ?: MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier
                                        .background(style?.background(dark) ?: Color.Transparent, RoundedCornerShape(6.dp))
                                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp))
                                        .clickable { repaint(verseIndex) { index, old -> if (index == wordIndex) old.copy(type = brush) else old } }
                                        .padding(horizontal = 6.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
