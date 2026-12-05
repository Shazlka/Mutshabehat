package com.shazlka.qiraat.mutshabehat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.key
import androidx.compose.ui.text.style.TextOverflow
import com.shazlka.qiraat.reader.rememberUthmanicFont
import com.shazlka.qiraat.search.advancedSurahMetadata
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shazlka.qiraat.reader.ReaderViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private val suggestedColors = listOf(
    "#55b94f" to "أخضر", "#4b63e6" to "أزرق ملكي", "#c9a84c" to "ذهبي", "#7c3aed" to "بنفسجي", "#15803d" to "أخضر داكن",
    "#2563eb" to "أزرق", "#d92323" to "أحمر", "#0f766e" to "أخضر مائل للأزرق", "#9a5d00" to "كهرماني", "#1A4A6E" to "كحلي",
)

private val partTypes = listOf(
    "shared" to "مشترك", "diff" to "اختلاف", "diff2" to "اختلاف ٢",
    "diff3" to "اختلاف ٣", "addition" to "زيادة", "unique" to "فريد", "normal" to "عادي",
)

@Composable
fun MutshabehatGroupEditor(
    model: ReaderViewModel,
    original: PersonalGroup?,
    onCancel: () -> Unit,
    onSaved: () -> Unit,
    onDeleted: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var title by remember(original?.id) { mutableStateOf(original?.title.orEmpty()) }
    var color by remember(original?.id) { mutableStateOf(original?.color ?: suggestedColors.random().first) }
    var status by remember(original?.id) { mutableStateOf(original?.status ?: "draft") }
    var favorite by remember(original?.id) { mutableStateOf(original?.favorite ?: false) }
    var completed by remember(original?.id) { mutableStateOf(original?.completed ?: false) }
    var note by remember(original?.id) { mutableStateOf(original?.note.orEmpty()) }
    var unote by remember(original?.id) { mutableStateOf(original?.unote.orEmpty()) }
    var verses by remember(original?.id) { mutableStateOf(original?.verses.orEmpty().map(PersonalVerse::withOrderedParts)) }
    var expandedVerseId by remember { mutableStateOf<String?>(verses.firstOrNull()?.id) }
    var error by remember { mutableStateOf<String?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var showQuranSearch by remember { mutableStateOf(false) }
    var showAutoColor by remember { mutableStateOf(false) }
    var showWordLinker by remember { mutableStateOf(false) }
    var showCustomColorPicker by remember { mutableStateOf(false) }

    fun save() {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) {
            error = "يرجى كتابة عنوان للمجموعة"
            return
        }
        val id = original?.id ?: UUID.randomUUID().toString()
        val saved = mergeGroupEdits(
            original = original,
            id = id,
            title = cleanTitle,
            color = color,
            status = status,
            favorite = favorite,
            completed = completed,
            note = note.takeIf(String::isNotBlank),
            unote = unote.takeIf(String::isNotBlank),
            verses = verses,
        )
        saving = true
        scope.launch {
            val failure = runCatching { withContext(Dispatchers.IO) { model.mutshabehatStore.save(saved) } }.exceptionOrNull()
            saving = false
            if (failure == null) onSaved() else error = failure.message ?: "تعذر حفظ المجموعة"
        }
    }

    BackHandler(onBack = onCancel)

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onCancel, modifier = Modifier.testTag("mutshabehat-group-cancel-button")) { Text("إلغاء") }
            Text(if (original == null) "مجموعة جديدة" else "تعديل المجموعة", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Button(onClick = ::save, enabled = !saving, modifier = Modifier.testTag("mutshabehat-group-save-button")) { Text(if (saving) "جارٍ الحفظ…" else "حفظ") }
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                EditorSection("بيانات المجموعة") {
                    OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth().testTag("mutshabehat-group-title-input"), label = { Text("عنوان المتشابه") }, placeholder = { Text("مثال: الرجفة / الصيحة") })
                    Text("اللون المميّز", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val isCustomColor = suggestedColors.none { color.equals(it.first, ignoreCase = true) }
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        suggestedColors.forEach { (hex, colorName) ->
                            val isChosen = color.equals(hex, true)
                            Box(
                                Modifier
                                    .size(48.dp)
                                    .clickable(role = Role.RadioButton) { color = hex }
                                    .semantics {
                                        contentDescription = colorName
                                        selected = isChosen
                                        role = Role.RadioButton
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    Modifier.size(32.dp).background(safeGroupColor(hex), CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) { if (isChosen) Text("✓", color = Color.White, fontWeight = FontWeight.Bold) }
                            }
                        }
                        Box(
                            Modifier
                                .padding(horizontal = 4.dp)
                                .width(1.dp)
                                .height(24.dp)
                                .background(MaterialTheme.colorScheme.outlineVariant),
                        )
                        Box(
                            Modifier
                                .size(48.dp)
                                .testTag("mutshabehat-custom-color-button")
                                .clickable(role = Role.Button) { showCustomColorPicker = true }
                                .semantics {
                                    contentDescription = "مخصص"
                                    selected = isCustomColor
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier
                                    .size(32.dp)
                                    .border(
                                        width = 3.dp,
                                        brush = Brush.sweepGradient(
                                            listOf(
                                                Color(0xFFE53935),
                                                Color(0xFFFDD835),
                                                Color(0xFF43A047),
                                                Color(0xFF1E88E5),
                                                Color(0xFF8E24AA),
                                                Color(0xFFE53935),
                                            ),
                                        ),
                                        shape = CircleShape,
                                    )
                                    .padding(3.dp)
                                    .background(safeGroupColor(color), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isCustomColor) {
                                    Text("✓", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                } else {
                                    Icon(Icons.Default.Palette, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                    OutlinedTextField(color, { color = it }, Modifier.fillMaxWidth(), label = { Text("لون مخصص (Hex)") }, singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(12.dp).background(safeGroupColor(color), CircleShape))
                        Spacer(Modifier.width(10.dp))
                        Text(title.ifBlank { "عنوان المجموعة سيظهر هنا…" }, fontWeight = FontWeight.Bold, color = if (title.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
            item {
                EditorSection("الحالة والفرز") {
                    ToggleRow("مفضّلة", favorite) { favorite = it }
                    ToggleRow("مكتملة", completed) { completed = it }
                    Text("الحالة", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("draft" to "مسودة", "published" to "منشورة", "locked" to "مقفلة").forEach { (value, label) ->
                            FilterChip(selected = status == value, onClick = { status = value }, label = { Text(label) })
                        }
                    }
                }
            }
            item {
                EditorSection("الآيات (${verses.size})") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = { showQuranSearch = true }) {
                            Icon(Icons.Default.Search, null)
                            Text("إضافة من القرآن", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(onClick = {
                            val verse = PersonalVerse(sortOrder = verses.size, parts = listOf(PersonalPart()))
                            verses = verses + verse
                            expandedVerseId = verse.id
                        }) {
                            Icon(Icons.Default.Add, null)
                            Text("إضافة آية", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.weight(1f))
                        if (verses.size >= 2) {
                            ColoringMenu(onAutoColor = { showAutoColor = true }, onWordLinker = { showWordLinker = true })
                        }
                    }
                    if (verses.isEmpty()) Text("لا توجد آيات مضافة حتى الآن. يمكنك إضافة آيات من القرآن الكريم أو كتابتها يدوياً.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            itemsIndexed(verses, key = { _, verse -> verse.id }) { index, verse ->
                VerseEditorCard(
                    model = model,
                    verse = verse,
                    position = index,
                    count = verses.size,
                    expanded = expandedVerseId == verse.id,
                    onToggle = { expandedVerseId = if (expandedVerseId == verse.id) null else verse.id },
                    onUpdate = { change -> verses = updateVerse(verses, verse.id, change) },
                    onMoveUp = if (index > 0) ({ verses = verses.swapped(index, index - 1) }) else null,
                    onMoveDown = if (index < verses.lastIndex) ({ verses = verses.swapped(index, index + 1) }) else null,
                    onDelete = { verses = verses.filterNot { it.id == verse.id } },
                )
            }
            if (verses.size >= 2 && verses[0].text.isNotBlank() && verses[1].text.isNotBlank()) item {
                EditorSection("المقارنة الحية") {
                    val pair = remember(verses[0].text, verses[1].text) { ArabicDiff.autoColorPair(verses[0].text, verses[1].text) }
                    ColoredVerseText(pair.first, language = model.language)
                    ColoredVerseText(pair.second, language = model.language)
                    TextButton(onClick = { verses = autoColorVerses(verses, 0, 1) }) { Text("تطبيق التلوين على الآيتين") }
                }
            }
            item {
                EditorSection("الملاحظات والفوائد") {
                    OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("ملاحظة عامة") }, minLines = 3)
                    OutlinedTextField(unote, { unote = it }, Modifier.fillMaxWidth(), label = { Text("فائدة فريدة / إضافية") }, minLines = 3)
                }
            }
            if (original != null) item {
                TextButton(onClick = { showDeleteConfirm = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error)
                    Text("حذف هذه المجموعة نهائياً", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (showQuranSearch) {
        QuranVersePicker(model, onDismiss = { showQuranSearch = false }) { added ->
            verses = verses + added
            showQuranSearch = false
        }
    }
    if (showAutoColor) {
        AutoColorPicker(verses, onDismiss = { showAutoColor = false }, language = model.language) { updated ->
            verses = updated
            showAutoColor = false
        }
    }
    if (showWordLinker) {
        WordLinker(verses, onDismiss = { showWordLinker = false }) { updated ->
            verses = updated
            showWordLinker = false
        }
    }
    if (showCustomColorPicker) {
        CustomColorPickerDialog(
            initialHex = color,
            onDismiss = { showCustomColorPicker = false },
            onSelect = { pickedHex ->
                color = pickedHex
                showCustomColorPicker = false
            },
        )
    }

    error?.let { message ->
        AlertDialog(
            onDismissRequest = { error = null },
            title = { Text("تنبيه") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { error = null }) { Text("حسناً") } },
        )
    }

    if (showDeleteConfirm && original != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("تأكيد الحذف") },
            text = { Text("هل أنت متأكد من حذف هذه المجموعة نهائياً؟ لا يمكن التراجع عن هذا الإجراء.") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    scope.launch {
                        val failure = runCatching { withContext(Dispatchers.IO) { model.mutshabehatStore.delete(original.id) } }.exceptionOrNull()
                        if (failure == null) onDeleted() else error = failure.message ?: "تعذر حذف المجموعة"
                    }
                }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("إلغاء") } },
        )
    }
}

@Composable
private fun EditorSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            HorizontalDivider()
            content()
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked, onCheckedChange)
    }
}

@Composable
private fun VerseEditorCard(
    model: ReaderViewModel,
    verse: PersonalVerse,
    position: Int,
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    onUpdate: ((PersonalVerse) -> PersonalVerse) -> Unit,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
    onDelete: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onToggle) { Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, if (expanded) "إغلاق المحرر" else "فتح المحرر") }
                Text(if (verse.surah.isBlank()) "سورة جديدة" else verse.surah, fontWeight = FontWeight.Bold)
                Text(
                    " — آية ${verse.ayah}" + verse.label?.takeIf(String::isNotBlank)?.let { " ($it)" }.orEmpty(),
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                onMoveUp?.let { IconButton(onClick = it) { Icon(Icons.Default.ArrowUpward, "نقل الآية ${position + 1} للأعلى") } }
                onMoveDown?.let { IconButton(onClick = it) { Icon(Icons.Default.ArrowDownward, "نقل الآية ${position + 1} للأسفل") } }
                IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, "حذف الآية ${position + 1}", tint = MaterialTheme.colorScheme.error) }
            }
            if (verse.parts.isNotEmpty()) ColoredVerseText(verse.parts, Modifier.fillMaxWidth().clickable(onClick = onToggle), language = model.language)
            if (expanded) {
                HorizontalDivider()
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(verse.surah, { value -> onUpdate { it.copy(surah = value) } }, Modifier.weight(1f), label = { Text("السورة") })
                    // Its own text state, so the field can be cleared while a new number is typed.
                    var ayahInput by remember(verse.id, verse.ayah) { mutableStateOf(verse.ayah.toString()) }
                    OutlinedTextField(
                        ayahInput,
                        { value ->
                            ayahInput = value.filter(Char::isDigit)
                            ayahInput.toIntOrNull()?.let { number -> onUpdate { it.copy(ayah = number) } }
                        },
                        Modifier.width(90.dp),
                        label = { Text("رقم الآية") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
                OutlinedTextField(verse.label.orEmpty(), { value -> onUpdate { it.copy(label = value.takeIf(String::isNotBlank)) } }, Modifier.fillMaxWidth(), label = { Text("ملاحظة الآية (اختياري)") })
                TextButton(onClick = {
                    val surahNumber = surahNumberFor(verse.surah, model.surahNames, advancedSurahMetadata.mapValues { it.value.name }) ?: return@TextButton
                    scope.launch {
                        val text = model.ayahText(surahNumber, verse.ayah)
                        // An unknown ayah number returns nothing; keep what the user already has.
                        if (text.isNotBlank()) onUpdate { it.copy(parts = listOf(PersonalPart(type = "normal", text = text))) }
                    }
                }) { Text("جلب من المصحف") }
                Text("أجزاء الآية", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                verse.parts.forEachIndexed { partIndex, part ->
                    key(part.id) {
                        PartEditorRow(
                            part = part,
                            index = partIndex,
                            onUpdate = { updated -> onUpdate { current -> current.copy(parts = current.parts.map { if (it.id == updated.id) updated else it }) } },
                            onMoveUp = if (partIndex > 0) ({ onUpdate { it.copy(parts = it.parts.swapped(partIndex, partIndex - 1)) } }) else null,
                            onMoveDown = if (partIndex < verse.parts.lastIndex) ({ onUpdate { it.copy(parts = it.parts.swapped(partIndex, partIndex + 1)) } }) else null,
                            onDelete = { onUpdate { current -> current.copy(parts = current.parts.filterNot { it.id == part.id }) } },
                        )
                    }
                }
                TextButton(onClick = { onUpdate { it.copy(parts = it.parts + PersonalPart()) } }) {
                    Icon(Icons.Default.Add, null)
                    Text("جزء")
                }
            }
        }
    }
}

@Composable
private fun PartEditorRow(
    part: PersonalPart,
    index: Int,
    onUpdate: (PersonalPart) -> Unit,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box {
                TextButton(onClick = { menuExpanded = true }) {
                    PartDot(part.type)
                    Spacer(Modifier.width(6.dp))
                    Text(partTypes.firstOrNull { it.first == part.type }?.second ?: "عادي")
                    Icon(Icons.Default.MoreVert, null)
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    partTypes.forEach { (type, label) -> DropdownMenuItem(text = { Text(label) }, leadingIcon = { PartDot(type) }, onClick = { onUpdate(part.copy(type = type)); menuExpanded = false }) }
                }
            }
            Spacer(Modifier.weight(1f))
            onMoveUp?.let { IconButton(onClick = it) { Icon(Icons.Default.ArrowUpward, "نقل الجزء ${index + 1} للأعلى") } }
            onMoveDown?.let { IconButton(onClick = it) { Icon(Icons.Default.ArrowDownward, "نقل الجزء ${index + 1} للأسفل") } }
            IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, "حذف الجزء ${index + 1}", tint = MaterialTheme.colorScheme.error) }
        }
        OutlinedTextField(part.text, { onUpdate(part.copy(text = it)) }, Modifier.fillMaxWidth(), label = { Text("نص الجزء...") }, textStyle = LocalTextStyle.current.copy(fontFamily = rememberUthmanicFont(), fontSize = 19.sp), minLines = 2)
    }
}

@Composable
private fun CustomColorPickerDialog(
    initialHex: String,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    val initial = remember(initialHex) { hexToHsv(initialHex) }
    var hue by remember(initialHex) { mutableFloatStateOf(initial.hue) }
    var saturation by remember(initialHex) { mutableFloatStateOf(initial.saturation) }
    var value by remember(initialHex) { mutableFloatStateOf(initial.value) }
    val selectedHex = hsvToHex(hue, saturation, value)
    val previewColor = safeGroupColor(selectedHex)
    val fullHueColor = safeGroupColor(hsvToHex(hue, 1f, value))
    val zeroSatColor = safeGroupColor(hsvToHex(hue, 0f, value))
    val fullValueColor = safeGroupColor(hsvToHex(hue, saturation, 1f))
    val hueSpectrum = remember {
        listOf(
            Color(0xFFFF0000),
            Color(0xFFFFFF00),
            Color(0xFF00FF00),
            Color(0xFF00FFFF),
            Color(0xFF0000FF),
            Color(0xFFFF00FF),
            Color(0xFFFF0000),
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("مخصص", fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(previewColor)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                    )
                    Text(selectedHex, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                }
                ColorChannelSlider(
                    label = "درجة اللون",
                    value = hue,
                    valueRange = 0f..360f,
                    gradient = hueSpectrum,
                    onValueChange = { hue = it },
                )
                ColorChannelSlider(
                    label = "التشبّع",
                    value = saturation,
                    valueRange = 0f..1f,
                    gradient = listOf(zeroSatColor, fullHueColor),
                    onValueChange = { saturation = it },
                )
                ColorChannelSlider(
                    label = "السطوع",
                    value = value,
                    valueRange = 0f..1f,
                    gradient = listOf(Color.Black, fullValueColor),
                    onValueChange = { value = it },
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSelect(selectedHex) }) { Text("تطبيق") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء") }
        },
    )
}

@Composable
private fun ColorChannelSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    gradient: List<Color>,
    onValueChange: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(12.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Brush.horizontalGradient(gradient)),
        )
        Slider(value = value, onValueChange = onValueChange, valueRange = valueRange)
    }
}
