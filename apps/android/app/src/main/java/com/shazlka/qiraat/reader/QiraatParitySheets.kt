package com.shazlka.qiraat.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shazlka.qiraat.core.*
import com.shazlka.qiraat.search.QuranSearchNormalizer
import com.shazlka.qiraat.ui.QiraatBottomSheet
import com.shazlka.qiraat.ui.SheetDetent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.URI

// MARK: - QRT-003 & RDR-034: 3-column QiraatFilterGrid (Exact port of iOS QiraatFilterGrid.swift)

internal const val ACCESSIBILITY_FONT_SCALE_THRESHOLD = 1.5f

internal fun qiraatFilterGridColumns(fontScale: Float): Int =
    if (fontScale >= ACCESSIBILITY_FONT_SCALE_THRESHOLD) 1 else 3

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QiraatFilterGrid(
    model: ReaderViewModel,
    onDismiss: () -> Unit,
) {
    val catalog = model.qiraatStore.catalog
    val selection = model.qiraatFilter
    val fontScale = LocalDensity.current.fontScale
    val columnCount = qiraatFilterGridColumns(fontScale)
    val readers = remember(catalog) { catalog.readers.sortedBy { it.sortOrder } }

    fun choose(filter: QiraatFilter) {
        model.setFilter(filter)
        onDismiss()
    }

    QiraatBottomSheet(onDismiss, detents = setOf(SheetDetent.LARGE)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 24.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "اختر القارئ أو الراوي",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("qiraat-filter-close"),
                    ) {
                        Text("إغلاق", fontWeight = FontWeight.SemiBold, color = QiraatThemeColors.mushafBrown)
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val allColor = hexColor(catalog.multiReaderColor)
                    QiraatFilterGridTile(
                        title = "كل القراء والرواة",
                        color = allColor,
                        isSelected = selection == QiraatFilter.All,
                        fontWeight = FontWeight.SemiBold,
                        isAccessibilitySize = columnCount == 1,
                        modifier = Modifier.testTag("qiraat-reader-all"),
                        onClick = { choose(QiraatFilter.All) },
                    )

                    readers.chunked(columnCount).forEach { rowReaders ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            rowReaders.forEach { reader ->
                                QiraatFilterReaderCard(
                                    reader = reader,
                                    narrators = catalog.narrators(reader.id),
                                    selection = selection,
                                    isAccessibilitySize = columnCount == 1,
                                    onChoose = ::choose,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            repeat(columnCount - rowReaders.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QiraatFilterReaderCard(
    reader: QiraatCatalog.Reader,
    narrators: List<QiraatCatalog.Narrator>,
    selection: QiraatFilter,
    isAccessibilitySize: Boolean,
    onChoose: (QiraatFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    val color = hexColor(reader.color)
    val readerFilter = QiraatFilter.Reader(reader.id)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = color.copy(alpha = 0.07f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.25f)),
    ) {
        Column(
            modifier = Modifier.padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            QiraatFilterGridTile(
                title = "الإمام ${reader.nameArShort}",
                color = color,
                isSelected = selection == readerFilter,
                fontWeight = FontWeight.Bold,
                isAccessibilitySize = isAccessibilitySize,
                modifier = Modifier.testTag("qiraat-reader-${reader.id}"),
                onClick = { onChoose(readerFilter) },
            )
            narrators.forEach { narrator ->
                val narratorColor = hexColor(narrator.color)
                val filter = QiraatFilter.Reading(narrator.id)
                QiraatFilterGridTile(
                    title = narrator.nameAr,
                    color = narratorColor,
                    isSelected = selection == filter,
                    fontWeight = FontWeight.Normal,
                    isAccessibilitySize = isAccessibilitySize,
                    modifier = Modifier.testTag("qiraat-narrator-${narrator.id}"),
                    onClick = { onChoose(filter) },
                )
            }
        }
    }
}

@Composable
private fun QiraatFilterGridTile(
    title: String,
    color: Color,
    isSelected: Boolean,
    fontWeight: FontWeight,
    isAccessibilitySize: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                selected = isSelected
                role = Role.Button
            },
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = if (isSelected) 0.22f else 0.10f),
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = color.copy(alpha = if (isSelected) 0.7f else 0.25f),
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(color, CircleShape),
            )
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = fontWeight,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = if (isAccessibilitySize) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (isSelected) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = color,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

// MARK: - QRT-005: Searchable Single/Multi-Select QiraatReaderPicker (Exact port of iOS QiraatReaderPicker.swift)

sealed interface QiraatPickerSelectionMode {
    data object Single : QiraatPickerSelectionMode
    data class Multiple(val max: Int = 2) : QiraatPickerSelectionMode
}

internal data class FilteredPickerReader(
    val reader: QiraatCatalog.Reader,
    val showReaderRow: Boolean,
    val narrators: List<QiraatCatalog.Narrator>,
)

internal object QiraatReaderPickerLogic {
    fun normalize(text: String): String = QuranSearchNormalizer.canonical(text).lowercase()

    fun matches(target: String, query: String): Boolean {
        val normQuery = normalize(query)
        if (normQuery.isEmpty()) return true
        return normalize(target).contains(normQuery)
    }

    fun showAllRow(searchText: String, isMultiSelect: Boolean): Boolean {
        if (isMultiSelect) return false
        if (searchText.isEmpty()) return true
        val normQuery = normalize(searchText)
        return normalize("كل القراء والرواة").contains(normQuery) || normalize("الكل").contains(normQuery)
    }

    fun filterReaders(catalog: QiraatCatalog, searchText: String): List<FilteredPickerReader> {
        val readers = catalog.readers.sortedBy { it.sortOrder }
        val query = normalize(searchText)
        if (query.isEmpty()) {
            return readers.map { reader ->
                FilteredPickerReader(
                    reader = reader,
                    showReaderRow = true,
                    narrators = catalog.narrators(reader.id),
                )
            }
        }
        return readers.mapNotNull { reader ->
            val readerMatches = matches(reader.nameAr, query) ||
                matches(reader.nameArShort, query) ||
                matches(reader.id, query)
            val allNarrators = catalog.narrators(reader.id)
            val matchingNarrators = allNarrators.filter { narrator ->
                matches(narrator.nameAr, query) || matches(narrator.id, query)
            }
            when {
                readerMatches -> FilteredPickerReader(reader, showReaderRow = true, narrators = allNarrators)
                matchingNarrators.isNotEmpty() -> FilteredPickerReader(reader, showReaderRow = false, narrators = matchingNarrators)
                else -> null
            }
        }
    }

    fun toggleMultiSelection(current: List<String>, id: String, maxSelectable: Int): List<String> {
        val mutable = current.toMutableList()
        val idx = mutable.indexOf(id)
        if (idx >= 0) {
            mutable.removeAt(idx)
        } else {
            if (maxSelectable <= 0) return emptyList()
            while (mutable.size >= maxSelectable && mutable.isNotEmpty()) {
                mutable.removeAt(0)
            }
            mutable.add(id)
        }
        return mutable
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QiraatReaderPickerSheet(
    catalog: QiraatCatalog,
    selection: QiraatFilter,
    selectionMode: QiraatPickerSelectionMode = QiraatPickerSelectionMode.Single,
    initialSelectedIds: List<String>? = null,
    onSelectSingle: (QiraatFilter) -> Unit = {},
    onPickMany: ((List<String>) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val isMultiSelect = selectionMode is QiraatPickerSelectionMode.Multiple
    val maxSelectable = when (selectionMode) {
        QiraatPickerSelectionMode.Single -> 1
        is QiraatPickerSelectionMode.Multiple -> selectionMode.max
    }
    var searchText by remember { mutableStateOf("") }
    var selectedManyIds by remember(selection, initialSelectedIds, selectionMode) {
        val initial = initialSelectedIds ?: when (selection) {
            QiraatFilter.All -> emptyList()
            is QiraatFilter.Reader -> listOf(selection.id)
            is QiraatFilter.Reading -> listOf(selection.id)
        }
        mutableStateOf(initial)
    }

    val showAll = remember(searchText, isMultiSelect) {
        QiraatReaderPickerLogic.showAllRow(searchText, isMultiSelect)
    }
    val filteredReaders = remember(catalog, searchText) {
        QiraatReaderPickerLogic.filterReaders(catalog, searchText)
    }

    fun isSelected(filter: QiraatFilter): Boolean = if (isMultiSelect) {
        when (filter) {
            QiraatFilter.All -> false
            is QiraatFilter.Reader -> filter.id in selectedManyIds
            is QiraatFilter.Reading -> filter.id in selectedManyIds
        }
    } else {
        selection == filter
    }

    fun chooseSingle(filter: QiraatFilter) {
        onSelectSingle(filter)
        val ids = when (filter) {
            QiraatFilter.All -> listOf("all")
            is QiraatFilter.Reader -> listOf(filter.id)
            is QiraatFilter.Reading -> listOf(filter.id)
        }
        onPickMany?.invoke(ids)
        onDismiss()
    }

    QiraatBottomSheet(onDismiss, detents = setOf(SheetDetent.MEDIUM, SheetDetent.LARGE)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(if (isMultiSelect) "إلغاء" else "إغلاق", color = QiraatThemeColors.mushafBrown)
                    }
                    Text(
                        text = "اختر القارئ أو الراوي",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (isMultiSelect) {
                        TextButton(
                            onClick = {
                                onPickMany?.invoke(selectedManyIds)
                                onDismiss()
                            },
                            enabled = selectedManyIds.isNotEmpty(),
                            modifier = Modifier.testTag("qiraat-picker-done"),
                        ) {
                            Text("تم", fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Spacer(Modifier.width(48.dp))
                    }
                }

                OutlinedTextField(
                    value = searchText,
                    onValueChange = { searchText = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("qiraat-picker-search"),
                    singleLine = true,
                    placeholder = { Text("بحث عن قارئ أو راوٍ") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchText.isNotEmpty()) {
                            IconButton(onClick = { searchText = "" }) {
                                Icon(Icons.Default.Clear, contentDescription = "مسح البحث")
                            }
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                )

                if (isMultiSelect) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.CompareArrows,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "اختر حتى $maxSelectable للمقارنة",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${selectedManyIds.size}/$maxSelectable",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selectedManyIds.size == maxSelectable) QiraatThemeColors.progressGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (filteredReaders.isEmpty() && !showAll) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 160.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("لا توجد نتائج", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 460.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (showAll) {
                            item("all") {
                                ReaderPickerRow(
                                    title = "كل القراء والرواة",
                                    colorHex = catalog.multiReaderColor,
                                    isSelected = isSelected(QiraatFilter.All),
                                    isMultiSelect = isMultiSelect,
                                    modifier = Modifier.testTag("qiraat-reader-all"),
                                    onClick = { chooseSingle(QiraatFilter.All) },
                                )
                            }
                        }
                        filteredReaders.forEach { item ->
                            val reader = item.reader
                            item("header-${reader.id}") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 8.dp, bottom = 2.dp)
                                        .semantics { heading() },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .background(hexColor(reader.color), CircleShape),
                                    )
                                    Text(
                                        text = reader.nameAr,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                            if (item.showReaderRow) {
                                item("reader-${reader.id}") {
                                    ReaderPickerRow(
                                        title = "روايتا الإمام ${reader.nameArShort}",
                                        colorHex = reader.color,
                                        isSelected = isSelected(QiraatFilter.Reader(reader.id)),
                                        isMultiSelect = isMultiSelect,
                                        modifier = Modifier.testTag("qiraat-reader-${reader.id}"),
                                        onClick = {
                                            if (isMultiSelect) {
                                                selectedManyIds = QiraatReaderPickerLogic.toggleMultiSelection(
                                                    selectedManyIds,
                                                    reader.id,
                                                    maxSelectable,
                                                )
                                            } else {
                                                chooseSingle(QiraatFilter.Reader(reader.id))
                                            }
                                        },
                                    )
                                }
                            }
                            items(item.narrators, key = { "narrator-${it.id}" }) { narrator ->
                                ReaderPickerRow(
                                    title = narrator.nameAr,
                                    colorHex = narrator.color,
                                    isSelected = isSelected(QiraatFilter.Reading(narrator.id)),
                                    isMultiSelect = isMultiSelect,
                                    modifier = Modifier.testTag("qiraat-narrator-${narrator.id}"),
                                    onClick = {
                                        if (isMultiSelect) {
                                            selectedManyIds = QiraatReaderPickerLogic.toggleMultiSelection(
                                                selectedManyIds,
                                                narrator.id,
                                                maxSelectable,
                                            )
                                        } else {
                                            chooseSingle(QiraatFilter.Reading(narrator.id))
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderPickerRow(
    title: String,
    colorHex: String,
    isSelected: Boolean,
    isMultiSelect: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val color = hexColor(colorHex)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                selected = isSelected
                role = Role.Button
            }
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = color.copy(alpha = if (isSelected) 0.18f else 0.08f),
            border = BorderStroke(1.dp, color.copy(alpha = if (isSelected) 0.5f else 0.22f)),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(modifier = Modifier.size(8.dp).background(color, CircleShape))
                Text(
                    text = title,
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        if (isMultiSelect) {
            Icon(
                imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (isSelected) color else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        } else if (isSelected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

// MARK: - QRT-006 & RDR-104: 8s Auto-Dismissing First-Use Hint (Exact port of iOS QiraatFirstUseHint.swift)

internal const val QIRAAT_FIRST_USE_HINT_DURATION_MS = 8_000L

internal fun showsQiraatFirstUseHint(qiraatEnabled: Boolean, dismissed: Boolean): Boolean =
    qiraatEnabled && !dismissed

@Composable
fun QiraatFirstUseHint(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(Unit) {
        delay(QIRAAT_FIRST_USE_HINT_DURATION_MS)
        onDismiss()
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .testTag("qiraat-first-use-hint"),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, QiraatThemeColors.cardStroke),
            shadowElevation = 4.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(QiraatThemeColors.badgeFill)
                    .padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.TouchApp,
                    contentDescription = null,
                    tint = QiraatThemeColors.badgeInk,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "المس كلمة ملوّنة لعرض قراءاتها",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = QiraatThemeColors.badgeInk,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(44.dp)
                        .testTag("qiraat-first-use-hint-dismiss"),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "إخفاء التلميح",
                        tint = QiraatThemeColors.badgeInk,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

// MARK: - QRT-013 & QRT-014: Dabt Symbols & Collapsible Notes & Neighbour Lookup

enum class QiraatDabtSymbolKind { TASHIL, SAKT }

fun qiraatDabtSymbols(action: String): List<QiraatDabtSymbolKind> = buildList {
    if ("تسهيل" in action) add(QiraatDabtSymbolKind.TASHIL)
    if ("سكت" in action) add(QiraatDabtSymbolKind.SAKT)
}

@Composable
fun QiraatDabtSymbol(kind: QiraatDabtSymbolKind) {
    when (kind) {
        QiraatDabtSymbolKind.TASHIL -> Box(
            modifier = Modifier
                .size(7.dp)
                .background(MaterialTheme.colorScheme.onSurface, CircleShape)
                .clearAndSetSemantics { contentDescription = "علامة ضبط التسهيل: دائرة مطموسة الوسط" }
                .testTag("qiraat-dabt-tashil"),
        )
        QiraatDabtSymbolKind.SAKT -> Text(
            text = "سـ",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .clearAndSetSemantics { contentDescription = "علامة ضبط السكت: سين صغيرة فوق الحرف" }
                .testTag("qiraat-dabt-sakt"),
        )
    }
}

internal fun rulingNoteParagraphs(ruling: QiraatRuling): List<String> =
    (listOfNotNull(ruling.notes) + ruling.sourceNotes.orEmpty()).filter { it.isNotBlank() }

@Composable
fun CollapsibleText(
    text: String,
    lineLimit: Int = 3,
) {
    var expanded by remember(text) { mutableStateOf(false) }
    var isTruncated by remember(text) { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = text,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = if (expanded) Int.MAX_VALUE else lineLimit,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { result ->
                if (!expanded) isTruncated = result.hasVisualOverflow
            },
        )
        if (isTruncated || expanded) {
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .semantics {
                        contentDescription = if (expanded) "أقل — يطوي الملاحظات" else "المزيد — يعرض الملاحظات كاملة"
                        role = Role.Button
                    }
                    .testTag("qiraat-notes-toggle"),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = if (expanded) "أقل" else "المزيد",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = QiraatThemeColors.badgeInk,
                )
            }
        }
    }
}

internal data class RulingNeighbourWords(
    val previousWord: String? = null,
    val nextWord: String? = null,
)

internal suspend fun resolveRulingNeighbours(
    ruling: QiraatRuling,
    lookup: suspend (surah: Int, ayah: Int, token: Int) -> String?,
): RulingNeighbourWords {
    val previous = if (ruling.startToken > 1) lookup(ruling.surah, ruling.ayah, ruling.startToken - 1) else null
    val endAyah = ruling.endAyah ?: ruling.ayah
    val next = lookup(ruling.surah, endAyah, ruling.endToken + 1) ?: lookup(ruling.surah, endAyah + 1, 1)
    return RulingNeighbourWords(previousWord = previous, nextWord = next)
}

internal fun sharedRulingForm(
    ruling: QiraatRuling,
    groups: List<RulingActionGroup>,
    neighbours: RulingNeighbourWords,
): String? {
    if (groups.isEmpty()) return null
    val forms = groups.map { group ->
        QiraatReadingForm.form(
            baseText = ruling.baseText,
            action = group.action,
            categoryCode = ruling.category,
            previousWord = neighbours.previousWord,
            nextWord = neighbours.nextWord,
        )
    }
    val first = forms.firstOrNull() ?: return null
    return if (forms.all { it == first }) first else null
}

// MARK: - QRT-017: References Row Helpers

internal fun weakestReferenceStatus(references: List<QiraatReference>): String = when {
    references.any { it.status == "extracted" } -> "extracted"
    references.any { it.status == "reviewed" } -> "reviewed"
    references.isEmpty() -> "extracted"
    else -> "verified"
}

internal fun referenceStatusLabelAr(status: String): String = when (status) {
    "reviewed" -> "مراجَع"
    "verified" -> "موثّق"
    else -> "مستخرج"
}

internal fun fromMatnWorkAr(work: QiraatMatn): String = when (work) {
    QiraatMatn.SHATIBIYYAH -> "من متن الشاطبية"
    QiraatMatn.DURRAH -> "من متن الدرة"
    QiraatMatn.TAYYIBAH -> "من متن طيبة النشر"
}

internal fun isSafeShamelaUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val scheme = runCatching { URI(url.trim()).scheme?.lowercase() }.getOrNull()
    return scheme == "https" || scheme == "http"
}

// MARK: - QRT-030: 3-Tab Qiraat Legend Sheet (Exact port of iOS QiraatLegendSheet.swift)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QiraatLegendSheet(
    model: ReaderViewModel,
    onDismiss: () -> Unit,
) {
    val catalog = model.qiraatStore.catalog
    val hidesUsul = model.hidesUsul
    val uthmanicFont = rememberUthmanicFont()
    var scanResult by remember { mutableStateOf<QiraatLegendScanResult?>(null) }
    var tab by remember { mutableStateOf(QiraatLegendGroup.MARKS) }

    LaunchedEffect(model.qiraatStore, hidesUsul) {
        if (hidesUsul && tab == QiraatLegendGroup.USUL) tab = QiraatLegendGroup.MARKS
        scanResult = withContext(Dispatchers.IO) {
            QiraatLegend.scan(model.qiraatStore)
        }
    }

    val tabs = remember(hidesUsul) {
        if (hidesUsul) listOf(QiraatLegendGroup.MARKS, QiraatLegendGroup.READERS)
        else listOf(QiraatLegendGroup.MARKS, QiraatLegendGroup.READERS, QiraatLegendGroup.USUL)
    }
    val allRows = remember(catalog, scanResult, hidesUsul) {
        QiraatLegend.entries(
            catalog = catalog,
            usulCategories = scanResult?.categories.orEmpty(),
            sampleWords = scanResult?.sampleWords.orEmpty(),
            hidesUsul = hidesUsul,
        )
    }
    val visibleRows = remember(allRows, tab) { allRows.filter { it.group == tab } }

    QiraatBottomSheet(onDismiss, detents = setOf(SheetDetent.MEDIUM, SheetDetent.LARGE)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "مفتاح الألوان",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("qiraat-legend-close"),
                    ) {
                        Text("إغلاق", fontWeight = FontWeight.SemiBold, color = QiraatThemeColors.mushafBrown)
                    }
                }

                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                        .testTag("qiraat-legend-tabs"),
                ) {
                    tabs.forEachIndexed { index, group ->
                        val (label, tag) = when (group) {
                            QiraatLegendGroup.MARKS -> "علامات الكلمة" to "qiraat-legend-tab-marks"
                            QiraatLegendGroup.READERS -> "ألوان القرّاء والرواة" to "qiraat-legend-tab-readers"
                            QiraatLegendGroup.USUL -> "أبواب الأصول" to "qiraat-legend-tab-usul"
                        }
                        SegmentedButton(
                            selected = tab == group,
                            onClick = { tab = group },
                            shape = SegmentedButtonDefaults.itemShape(index, tabs.size),
                            modifier = Modifier.testTag(tag),
                        ) {
                            Text(label, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                if (tab == QiraatLegendGroup.USUL && scanResult == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 180.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp))
                            Text("جارٍ تحميل أبواب الأصول", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 480.dp)
                            .testTag("qiraat-legend"),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(visibleRows, key = { it.id }) { entry ->
                            QiraatLegendRow(entry = entry, uthmanicFont = uthmanicFont)
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QiraatLegendRow(
    entry: QiraatLegendEntry,
    uthmanicFont: FontFamily,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = if (entry.isNarrator) 16.dp else 0.dp, top = 8.dp, bottom = 8.dp)
            .clearAndSetSemantics { contentDescription = entry.accessibilityLabel },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        QiraatLegendSample(
            mark = entry.mark,
            colors = entry.colors,
            textColor = entry.textColor,
            word = entry.sampleWord,
            uthmanicFont = uthmanicFont,
            modifier = Modifier.width(84.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = entry.title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = entry.explanation,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun QiraatLegendSample(
    mark: QiraatLegendMark,
    colors: List<String>,
    textColor: String?,
    word: String?,
    uthmanicFont: FontFamily,
    modifier: Modifier = Modifier,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val resolvedColors = remember(colors, ink) {
        colors.map { hexColor(it) }.ifEmpty { listOf(ink) }
    }
    val wordInk = textColor?.let(::hexColor) ?: ink

    Box(
        modifier = modifier.heightIn(min = 52.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (word != null) {
                Text(
                    text = word,
                    fontFamily = uthmanicFont,
                    fontSize = 20.sp,
                    color = wordInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            } else {
                Text(
                    text = "كلمة",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = wordInk,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                )
            }
        }
        Canvas(modifier = Modifier.matchParentSize()) {
            val padX = 12.dp.toPx()
            val padY = 14.dp.toPx()
            val left = padX
            val right = (size.width - padX).coerceAtLeast(left + 8f)
            val top = padY
            val bottom = (size.height - padY).coerceAtLeast(top + 8f)
            val wordWidth = right - left
            val wordHeight = bottom - top
            val thickness = maxOf(1.5.dp.toPx(), wordHeight * 0.09f)
            val dot = maxOf(4.dp.toPx(), wordHeight * 0.26f)
            fun colorAt(i: Int) = resolvedColors.getOrElse(i) { ink }

            when (mark) {
                QiraatLegendMark.SOLID_LINE,
                QiraatLegendMark.PERFORMANCE_LINE,
                QiraatLegendMark.UNRESOLVED_LINE -> {
                    drawRect(
                        color = colorAt(0),
                        topLeft = Offset(left, bottom),
                        size = Size(wordWidth, thickness),
                    )
                }
                QiraatLegendMark.SEGMENTED_LINE -> {
                    val count = resolvedColors.size.coerceAtLeast(1)
                    val segWidth = wordWidth / count
                    for (i in 0 until count) {
                        drawRect(
                            color = colorAt(i),
                            topLeft = Offset(left + i * segWidth, bottom),
                            size = Size(segWidth, thickness),
                        )
                    }
                }
                QiraatLegendMark.DOTTED_LINE -> {
                    val y = bottom + thickness * 2.6f
                    drawLine(
                        color = colorAt(0),
                        start = Offset(left, y),
                        end = Offset(right, y),
                        strokeWidth = thickness * 0.9f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(thickness, thickness * 1.3f), 0f),
                    )
                }
                QiraatLegendMark.FAMILY_DOT -> {
                    drawCircle(
                        color = colorAt(0),
                        radius = dot / 2f,
                        center = Offset(left - dot * 0.2f, top + dot / 2f),
                    )
                }
                QiraatLegendMark.IMALAH_FILLED -> {
                    drawCircle(
                        color = colorAt(0),
                        radius = dot / 2f,
                        center = Offset(left - dot * 0.2f, bottom + thickness * 3.6f + dot / 2f),
                    )
                }
                QiraatLegendMark.IMALAH_RING -> {
                    val strokeW = maxOf(1.dp.toPx(), dot * 0.28f)
                    drawCircle(
                        color = colorAt(0),
                        radius = (dot - strokeW) / 2f,
                        center = Offset(left - dot * 0.2f, bottom + thickness * 3.6f + dot / 2f),
                        style = Stroke(width = strokeW),
                    )
                }
                QiraatLegendMark.RULING_WORD -> Unit
            }
        }
    }
}
