package com.shazlka.qiraat.reader

import kotlinx.coroutines.launch
import com.shazlka.qiraat.ui.SheetDetent
import com.shazlka.qiraat.ui.QiraatBottomSheet
import android.content.Intent
import android.graphics.Typeface
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.shazlka.qiraat.core.*
import java.text.Normalizer

data class WordSelection(val word: MushafWord, val selection: QiraatSelection)

object QiraatThemeColors {
    val mushafBrown = Color(0xFF8D6E63)
    val cardStroke = Color(0x1F000000)
    val cardFillLight = Color(0x08000000)
    val badgeInk = Color(0xFF8A6D3B)
    val badgeFill = Color(0x1A8A6D3B)
    val reviewInk = Color(0xFFC2410C)
    val reviewFill = Color(0x1FC2410C)
    val progressGreen = Color(0xFF16A34A)
    val cautionOrange = Color(0xFFEA580C)
}

/**
 * Reuses the process-wide cached KFGQPC Uthmanic Script HAFS font for true Arabic Quran typography,
 * loading it off the Main thread on first access if prewarm has not populated the cache yet.
 */
@Composable
fun rememberUthmanicFont(): FontFamily {
    val context = LocalContext.current
    var typeface by remember { mutableStateOf<Typeface?>(QcfFontStore.cachedUthmanicHafsTypeface()) }
    LaunchedEffect(typeface) {
        if (typeface == null) {
            typeface = runCatching {
                QcfFontStore.uthmanicHafsTypefaceOffMain(context.assets)
            }.getOrNull()
        }
    }
    return remember(typeface) {
        typeface?.let { FontFamily(it) } ?: FontFamily.Default
    }
}

/**
 * Loads the QCF page-specific glyph font from assets.
 */
@Composable
fun rememberPageFont(model: ReaderViewModel, page: Int): FontFamily {
    return remember(page) {
        runCatching {
            FontFamily(model.fontStore.font(page))
        }.getOrDefault(FontFamily.Default)
    }
}

// MARK: - Qiraat Word Sheet (Exact port of iOS QiraatSheet.swift)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QiraatWordSheet(
    value: WordSelection,
    model: ReaderViewModel,
    onDismiss: () -> Unit,
    onCompare: (WordSelection) -> Unit,
    onWordChanged: (WordSelection) -> Unit = {},
) {
    var current by remember(value) { mutableStateOf(value) }
    val value = current
    val uthmanicFont = rememberUthmanicFont()
    val pageFont = rememberPageFont(model, value.word.page)
    val catalog = model.qiraatStore.catalog
    val filter = model.qiraatFilter
    val surahName = model.surahNames[value.word.ayahKey.surah] ?: "سورة ${value.word.ayahKey.surah}"
    val canCompare = QiraatCompare.defaultPair(value.selection, catalog) != null
    val neighbours by produceState(WordNeighbours(), value.word.id, filter) {
        val navigation = QiraatWordNavigation { number ->
            val marks = model.marks(number)
            if (marks == null) emptyList() else QiraatWordNavigation.markedWords(model.page(number), marks, filter)
        }
        this.value = WordNeighbours(value.word.id)
        this.value = WordNeighbours(value.word.id, navigation.previous(value), navigation.next(value), navigation.position(value))
    }

    fun step(direction: SwipeStep) {
        // Answers for the word on screen only: a second swipe waits until its neighbours are known.
        if (neighbours.wordId != current.word.id) return
        val target = (if (direction == SwipeStep.NEXT) neighbours.next else neighbours.previous) ?: return
        current = target
        onWordChanged(target)
    }

    QiraatBottomSheet(onDismiss, detents = setOf(SheetDetent.MEDIUM, SheetDetent.LARGE)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalSwipe { dx, dy -> SwipeNavigation.wordCard(dx, dy)?.let(::step) }
                    .verticalScroll(rememberScrollState())
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Top Sheet Navigation Bar: Title + Close
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "القراءات العشر",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    TextButton(onClick = onDismiss, modifier = Modifier.testTag("qiraat-sheet-close")) {
                        Text(
                            text = "إغلاق",
                            fontWeight = FontWeight.SemiBold,
                            color = QiraatThemeColors.mushafBrown
                        )
                    }
                }

                StepNavigator(
                    previousLabel = "الكلمة السابقة",
                    nextLabel = "الكلمة التالية",
                    position = neighbours.position?.let { (index, count) -> "${index?.let(::arabicNumber) ?: "—"} من ${arabicNumber(count)}" }.orEmpty(),
                    hasPrevious = neighbours.previous != null,
                    hasNext = neighbours.next != null,
                    previousTag = "qiraat-sheet-prev",
                    nextTag = "qiraat-sheet-next",
                    positionTag = "qiraat-sheet-position",
                    onPrevious = { step(SwipeStep.PREVIOUS) },
                    onNext = { step(SwipeStep.NEXT) },
                )

                // Word Header: Surah, Ayah & Word Info on Right, Word Glyph on Left
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss
                        ),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "سورة $surahName",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = QiraatThemeColors.mushafBrown
                            )
                            Text(
                                text = "الآية ${value.word.ayahKey.ayah} · الكلمة ${value.word.indexInAyah}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // Word glyph rendered in QCF / Uthmani font
                        Text(
                            text = value.word.textUthmani,
                            fontFamily = pageFont,
                            fontSize = 32.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.semantics {
                                contentDescription = value.word.textUthmani
                                heading()
                            }
                        )
                    }
                }

                // Sheet Actions: Compare button if comparison available
                if (canCompare) {
                    OutlinedButton(
                        onClick = { onCompare(value) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("qiraat-compare-open"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.primary
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                    ) {
                        Icon(
                            imageVector = Icons.Default.CompareArrows,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "مقارنة القراءات",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }
                }

                QiraatNoteActions(word = value.word, store = model.qiraatNotesStore)

                // Section 1: الفرش (Variant Cards)
                if (value.selection.variants.isNotEmpty()) {
                    Text(
                        text = "الفرش",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 4.dp).semantics { heading() }
                    )
                    val referenceStore by produceState(initialValue = model.referencesOrNull, model) {
                        if (this.value == null) this.value = model.awaitReferences()
                    }
                    value.selection.variants.forEach { variant ->
                        VariantCard(
                            variant = variant,
                            catalog = catalog,
                            filter = filter,
                            references = referenceStore?.references(variant).orEmpty(),
                            uthmanicFont = uthmanicFont,
                            showSubcategory = model.showSubcategory,
                            referenceStore = referenceStore,
                            onClick = onDismiss,
                        )
                    }
                }

                // Section 2: الأصول (Ruling Cards)
                if (value.selection.rulings.isNotEmpty()) {
                    val rulingNeighbours by produceState(
                        initialValue = emptyMap<String, RulingNeighbourWords>(),
                        value.word.id,
                        value.selection.rulings,
                    ) {
                        this.value = value.selection.rulings.associate { ruling ->
                            ruling.id to resolveRulingNeighbours(ruling) { s, a, t ->
                                model.wordText(s, a, t, value.word.page)
                            }
                        }
                    }
                    Text(
                        text = "الأصول",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 4.dp).semantics { heading() }
                    )
                    value.selection.rulings.forEach { ruling ->
                        val neighboursForRuling = rulingNeighbours[ruling.id]
                        RulingCard(
                            ruling = ruling,
                            catalog = catalog,
                            filter = filter,
                            uthmanicFont = uthmanicFont,
                            previousWord = neighboursForRuling?.previousWord,
                            nextWord = neighboursForRuling?.nextWord,
                            onClick = onDismiss,
                        )
                    }
                }

                if (value.selection.variants.isEmpty() && value.selection.rulings.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "لا توجد خلافات مسجلة لهذه الكلمة في القراءات العشر",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                ReportErrorLink(QiraatErrorReport(value))
            }
        }
    }
}

@Composable
private fun QiraatNoteActions(word: MushafWord, store: QiraatNotes) {
    val scope = rememberCoroutineScope()
    var saved by remember(word.id) { mutableStateOf<QiraatNote?>(null) }
    var loaded by remember(word.id) { mutableStateOf(false) }
    var editing by remember(word.id) { mutableStateOf(false) }
    var draft by remember(word.id) { mutableStateOf("") }
    var errorMessage by remember(word.id) { mutableStateOf<String?>(null) }

    suspend fun reload() {
        runCatching { store.note(word.ayahKey.surah, word.ayahKey.ayah, word.indexInAyah) }
            .onSuccess {
                saved = it
                loaded = true
            }
            .onFailure {
                loaded = false
                errorMessage = it.message ?: "تعذر قراءة الملاحظات أو حفظها. أعد المحاولة."
            }
    }

    LaunchedEffect(word.id, store) { reload() }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                enabled = loaded,
                onClick = {
                    scope.launch {
                        runCatching {
                            store.setFavorite(
                                favorite = saved?.favorite != true,
                                page = word.page,
                                surah = word.ayahKey.surah,
                                ayah = word.ayahKey.ayah,
                                token = word.indexInAyah,
                            )
                        }.onSuccess { saved = it }
                            .onFailure { errorMessage = it.message }
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("qiraat-favorite-toggle")
                    .semantics {
                        stateDescription = if (saved?.favorite == true) "في المفضلة" else "ليست في المفضلة"
                    },
            ) {
                Icon(
                    imageVector = if (saved?.favorite == true) Icons.Default.Star else Icons.Default.StarBorder,
                    contentDescription = null,
                    tint = QiraatThemeColors.mushafBrown,
                )
                Spacer(Modifier.width(6.dp))
                Text(if (saved?.favorite == true) "إزالة من المفضلة" else "إضافة إلى المفضلة")
            }
            OutlinedButton(
                enabled = loaded,
                onClick = {
                    draft = saved?.note.orEmpty()
                    editing = true
                },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("qiraat-note-edit"),
            ) {
                Icon(Icons.Default.Edit, contentDescription = null, tint = QiraatThemeColors.mushafBrown)
                Spacer(Modifier.width(6.dp))
                Text(if (saved?.note.isNullOrEmpty()) "إضافة ملاحظة" else "تعديل الملاحظة")
            }
        }
        if (!loaded && errorMessage != null) {
            Text(
                text = errorMessage.orEmpty(),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }

    if (editing) {
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("ملاحظة الكلمة") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(word.textUthmani, style = MaterialTheme.typography.titleLarge)
                    Text("سورة ${word.ayahKey.surah} · آية ${word.ayahKey.ayah} · كلمة ${word.indexInAyah} · صفحة ${word.page}")
                    Text("ملاحظة شخصية", fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 180.dp)
                            .testTag("qiraat-note-text"),
                    )
                    Text(
                        "لحذف الملاحظة، امسح النص ثم احفظ. تبقى الكلمة في المفضلة إذا كانت النجمة مفعّلة.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    errorMessage?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            runCatching {
                                store.setNote(draft, word.page, word.ayahKey.surah, word.ayahKey.ayah, word.indexInAyah)
                            }.onSuccess {
                                saved = it
                                editing = false
                            }.onFailure { errorMessage = it.message }
                        }
                    },
                    enabled = loaded,
                    modifier = Modifier.testTag("qiraat-note-save"),
                ) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("إلغاء") } },
        )
    } else if (loaded && errorMessage != null) {
        AlertDialog(
            onDismissRequest = { errorMessage = null },
            title = { Text("تعذر الحفظ") },
            text = { Text(errorMessage.orEmpty()) },
            confirmButton = { TextButton(onClick = { errorMessage = null }) { Text("حسنًا") } },
        )
    }
}

/** «بلّغ عن خطأ»: opens the share sheet with the report prefilled (iOS `QiraatReportErrorLink`). */
@Composable
private fun ReportErrorLink(report: QiraatErrorReport) {
    val context = LocalContext.current
    TextButton(
        onClick = {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report.text)
            runCatching { context.startActivity(Intent.createChooser(send, null)) }
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("qiraat-report-error"),
    ) {
        Icon(Icons.Default.Feedback, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("بلّغ عن خطأ", fontWeight = FontWeight.Bold)
    }
}

private data class WordNeighbours(
    val wordId: String? = null,
    val previous: WordSelection? = null,
    val next: WordSelection? = null,
    val position: Pair<Int?, Int>? = null,
)

private fun arabicNumber(value: Int) = com.shazlka.qiraat.reading.ArabicDigits.formatWhole(value.toLong())

/** Previous / position / next, under the word card and the Mutoon verse (right to left). */
@Composable
internal fun StepNavigator(
    previousLabel: String,
    nextLabel: String,
    position: String,
    hasPrevious: Boolean,
    hasNext: Boolean,
    previousTag: String? = null,
    nextTag: String? = null,
    positionTag: String? = null,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(
            onClick = onPrevious,
            enabled = hasPrevious,
            modifier = Modifier.heightIn(min = 48.dp).then(if (previousTag != null) Modifier.testTag(previousTag) else Modifier),
        ) { Text(previousLabel, fontSize = 13.sp) }
        Text(
            position,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = if (positionTag != null) Modifier.testTag(positionTag) else Modifier,
        )
        TextButton(
            onClick = onNext,
            enabled = hasNext,
            modifier = Modifier.heightIn(min = 48.dp).then(if (nextTag != null) Modifier.testTag(nextTag) else Modifier),
        ) { Text(nextLabel, fontSize = 13.sp) }
    }
}

// MARK: - Variant Card (Exact port of iOS VariantCard.swift)

@Composable
fun VariantCard(
    variant: QiraatVariant,
    catalog: QiraatCatalog,
    filter: QiraatFilter,
    references: List<QiraatReference>,
    uthmanicFont: FontFamily,
    showSubcategory: Boolean = false,
    referenceStore: QiraatReferenceStore? = null,
    onClick: (() -> Unit)? = null,
) {
    val performanceOnly = variant.isPerformanceOnly && variant.performanceNote != null
    val text = variant.uthmaniText ?: if (performanceOnly) variant.hafsText else variant.variantText

    val scopedReadingIds = remember(variant, filter) {
        when (filter) {
            QiraatFilter.All -> variant.readingIds
            is QiraatFilter.Reader -> variant.readingIds.filter { catalog.readerId(it) == filter.id }
            is QiraatFilter.Reading -> variant.readingIds.filter { it == filter.id }
        }.ifEmpty { variant.readingIds }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick
                    )
                } else {
                    Modifier
                }
            ),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top: Classification Line / Sub-category badge (gated on showSubcategory like iOS)
            if (showSubcategory) {
                QiraatClassificationLine(variant = variant)
            }

            // Split Matrix Row: 38% Word column on Right (RTL), 1.dp hairline divider, 62% Readers column on Left
            QiraatMatrixRow(
                wordColumn = {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (variant.endToken > variant.startToken) {
                            Text(
                                text = "الكلمات محل الخلاف",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = QiraatThemeColors.mushafBrown
                            )
                        }
                        variant.description?.trim()?.takeIf { it.isNotEmpty() }?.let { desc ->
                            QiraatDescriptorPill(text = desc)
                        }
                        Text(
                            text = text,
                            fontFamily = uthmanicFont,
                            fontSize = if (text.contains(" ")) 26.sp else 34.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            lineHeight = 42.sp,
                            modifier = Modifier.fillMaxWidth()
                        )
                        val note = variant.performanceNote?.trim()
                        if (!note.isNullOrEmpty() && note != variant.description) {
                            val dabtSymbols = remember(note) { qiraatDabtSymbols(note) }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                dabtSymbols.forEach { symbol ->
                                    QiraatDabtSymbol(kind = symbol)
                                }
                                Text(
                                    text = note,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                },
                readersColumn = {
                    val groups = remember(variant, scopedReadingIds) {
                        variant.attributionByAction(scopedReadingIds, catalog)
                    }
                    if (groups.isEmpty()) {
                        val pills = remember(scopedReadingIds) {
                            rollupAuthorityPills(scopedReadingIds, catalog)
                        }
                        QiraatAttributionGrid(pills = pills, catalog = catalog)
                    } else {
                        val label = variant.performanceNote ?: differenceTypeLabelAr(variant.differenceType)
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            groups.forEach { group ->
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    val pills = remember(group) {
                                        rollupAuthorityPills(group.entries.map { it.authorityId }, catalog)
                                    }
                                    QiraatAttributionGrid(pills = pills, catalog = catalog)
                                    QiraatGroupPerformance(group = group, categoryAr = label)
                                }
                            }
                        }
                    }
                }
            )

            // References Row
            QiraatReferencesRow(
                references = references,
                variant = variant,
                catalog = catalog,
                referenceStore = referenceStore,
            )

            // Needs Review Badge
            if (variant.verificationStatus == "NEEDS_MANUAL_REVIEW") {
                QiraatNeedsReviewBadge()
            }
        }
    }
}

// MARK: - Ruling Card (Exact port of iOS RulingCard.swift)

@Composable
fun RulingCard(
    ruling: QiraatRuling,
    catalog: QiraatCatalog,
    filter: QiraatFilter,
    uthmanicFont: FontFamily,
    previousWord: String? = null,
    nextWord: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val categoryColor = hexColor(ruling.color)
    val distinct = distinctRulingText(
        ruling.text,
        ruling.categoryAr,
        ruling.attribution(filter, catalog).map { it.action }
    )
    val scopedGroups = remember(ruling, filter) {
        ruling.attributionByAction(filter, catalog)
    }
    val neighbours = remember(previousWord, nextWord) { RulingNeighbourWords(previousWord, nextWord) }
    val sharedForm = remember(ruling, scopedGroups, neighbours) {
        sharedRulingForm(ruling, scopedGroups, neighbours)
    }
    val noteParagraphs = remember(ruling) { rulingNoteParagraphs(ruling) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick
                    )
                } else {
                    Modifier
                }
            ),
        shape = RoundedCornerShape(16.dp),
        color = categoryColor.copy(alpha = 0.06f),
        border = BorderStroke(1.dp, categoryColor)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top: Classification line + condition
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                QiraatClassificationLine(ruling = ruling)
                ruling.condition?.takeIf { it.isNotBlank() }?.let { cond ->
                    Text(
                        text = cond,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Split Matrix Row: 38% Word column on Right (RTL), 1.dp hairline divider, 62% Readers column on Left
            QiraatMatrixRow(
                wordColumn = {
                    if (ruling.baseText.isNotEmpty()) {
                        val shown = sharedForm ?: QiraatReadingForm.display(ruling.baseText)
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (ruling.endToken > ruling.startToken) {
                                Text(
                                    text = "الكلمات محل الخلاف",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = QiraatThemeColors.mushafBrown
                                )
                            }
                            if (distinct != null) {
                                QiraatDescriptorPill(text = distinct)
                            }
                            Text(
                                text = shown,
                                fontFamily = uthmanicFont,
                                fontSize = if (shown.contains(" ")) 26.sp else 34.sp,
                                fontWeight = FontWeight.Bold,
                                color = categoryColor,
                                textAlign = TextAlign.Center,
                                lineHeight = 42.sp,
                                modifier = Modifier.fillMaxWidth().testTag("qiraat-ruling-word")
                            )
                        }
                    } else if (distinct != null) {
                        QiraatDescriptorPill(text = distinct)
                    }
                },
                readersColumn = {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        scopedGroups.forEach { group ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                val pills = remember(group) {
                                    rollupAuthorityPills(group.entries.map { it.authorityId }, catalog)
                                }
                                QiraatAttributionGrid(pills = pills, catalog = catalog)
                                QiraatGroupPerformance(group = group, categoryAr = ruling.categoryAr)
                                // Show per-group changed reading form when groups differ
                                if (sharedForm == null) {
                                    val changedForm = QiraatReadingForm.form(
                                        baseText = ruling.baseText,
                                        action = group.action,
                                        categoryCode = ruling.category,
                                        previousWord = previousWord,
                                        nextWord = nextWord,
                                    )
                                    if (changedForm != null && changedForm != ruling.baseText) {
                                        Text(
                                            text = changedForm,
                                            fontFamily = uthmanicFont,
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = categoryColor,
                                            modifier = Modifier
                                                .padding(top = 2.dp)
                                                .testTag("qiraat-ruling-group-word")
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            )

            // Alternate Reading Badge
            if (ruling.hasAlternateReading(filter, catalog)) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = QiraatThemeColors.badgeFill
                ) {
                    Text(
                        text = "ذو وجهين (بخلف عنه) — الوجه الآخر جائز أيضًا",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = QiraatThemeColors.badgeInk,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Notes (collapsible >3 lines, including sourceNotes, matching iOS)
            if (noteParagraphs.isNotEmpty()) {
                CollapsibleText(text = noteParagraphs.joinToString("\n"))
            }

            // Needs Review Badge
            if (ruling.verificationStatus == "NEEDS_MANUAL_REVIEW") {
                QiraatNeedsReviewBadge()
            }
        }
    }
}

// MARK: - Split Matrix Layout (Exact 38% / Hairline / 62% proportional split)

@Composable
fun QiraatMatrixRow(
    wordColumn: @Composable () -> Unit,
    readersColumn: @Composable () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Leading Column (Right in RTL): 38%
        Box(
            modifier = Modifier
                .weight(0.38f)
                .fillMaxHeight(),
            contentAlignment = Alignment.Center
        ) {
            wordColumn()
        }

        // Hairline Divider: 1.dp
        Spacer(Modifier.width(6.dp))
        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
        )
        Spacer(Modifier.width(6.dp))

        // Trailing Column (Left in RTL): 62%
        Box(
            modifier = Modifier
                .weight(0.62f)
                .fillMaxHeight(),
            contentAlignment = Alignment.CenterStart
        ) {
            readersColumn()
        }
    }
}

// MARK: - Classification Line and Badges

@Composable
fun QiraatClassificationLine(variant: QiraatVariant) {
    val sub = QiraatClassification.subCategory(variant)
    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        QiraatBadge(text = sub)
    }
}

@Composable
fun QiraatClassificationLine(ruling: QiraatRuling) {
    val color = hexColor(ruling.color)
    val subDetail = QiraatClassification.usulSubCategory(ruling)
    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        QiraatBadge(text = ruling.categoryAr, background = color, foreground = Color.White)
        if (!subDetail.isNullOrBlank()) {
            Text(
                text = "›",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            QiraatBadge(text = subDetail)
        }
    }
}

@Composable
fun QiraatBadge(
    text: String,
    background: Color = QiraatThemeColors.badgeFill,
    foreground: Color = QiraatThemeColors.badgeInk
) {
    Surface(
        color = background,
        shape = CircleShape
    ) {
        Text(
            text = text,
            color = foreground,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun QiraatDescriptorPill(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
        shape = RoundedCornerShape(10.dp)
    ) {
        Text(
            text = text,
            color = QiraatThemeColors.mushafBrown,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun QiraatNeedsReviewBadge() {
    Surface(
        modifier = Modifier.clearAndSetSemantics { contentDescription = "تحتاج مراجعة يدوية" },
        color = QiraatThemeColors.reviewFill,
        shape = CircleShape,
        border = BorderStroke(1.dp, QiraatThemeColors.reviewInk.copy(alpha = 0.6f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = QiraatThemeColors.reviewInk,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = "تحتاج مراجعة يدوية",
                color = QiraatThemeColors.reviewInk,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

// MARK: - Attribution Grid & Chips (Exact port of iOS QiraatPills.swift)

@Composable
fun QiraatAttributionGrid(
    pills: List<AuthorityPill>,
    catalog: QiraatCatalog
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        pills.chunked(2).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                row.forEach { pill ->
                    Box(modifier = Modifier.weight(1f)) {
                        QiraatAttributionChip(
                            pill = pill,
                            parentName = parentNameOf(pill, catalog)
                        )
                    }
                }
                if (row.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
fun QiraatAttributionChip(
    pill: AuthorityPill,
    parentName: String?
) {
    val pillColor = hexColor(pill.color)
    val isNarrator = pill.kind == AuthorityPill.Kind.NARRATOR
    val bg = if (isNarrator) MaterialTheme.colorScheme.surface.copy(alpha = 0.95f) else pillColor.copy(alpha = 0.14f)
    val strokeColor = pillColor.copy(alpha = if (isNarrator) 0.85f else 0.45f)

    val spokenLabel = if (parentName != null) "${pill.cleanName} عن $parentName" else pill.name
    Surface(
        shape = CircleShape,
        color = bg,
        border = BorderStroke(1.dp, strokeColor),
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = spokenLabel }
    ) {
        Row(
            modifier = Modifier.padding(start = 4.dp, end = 8.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            // Initial circle: solid for reader, bordered for narrator
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .background(
                        color = if (isNarrator) pillColor.copy(alpha = 0.12f) else pillColor,
                        shape = CircleShape
                    )
                    .then(if (isNarrator) Modifier.border(1.2.dp, pillColor, CircleShape) else Modifier),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = pill.initial,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isNarrator) pillColor else Color.White
                )
            }

            Column(verticalArrangement = Arrangement.Center) {
                Text(
                    text = pill.cleanName,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (parentName != null) {
                    Text(
                        text = "عن $parentName",
                        fontSize = 9.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun QiraatGroupPerformance(
    group: RulingActionGroup,
    categoryAr: String
) {
    val actionText = group.action.trim()
    val showAction = actionText.isNotEmpty() && !isRedundantActionLabel(actionText, categoryAr)
    val wajhs = group.entries.mapNotNull { it.wajhOrder }.filter { it > 1 }.distinct()
    val dabtSymbols = remember(actionText) { if (showAction) qiraatDabtSymbols(actionText) else emptyList() }
    val wajhNotes = remember(group) {
        group.entries.mapNotNull { it.wajhNote?.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    if (showAction || wajhs.isNotEmpty()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 2.dp)
        ) {
            wajhs.forEach { wajh ->
                QiraatBadge(text = "الوجه $wajh")
            }
            if (showAction) {
                dabtSymbols.forEach { symbol ->
                    QiraatDabtSymbol(kind = symbol)
                }
                Text(
                    text = actionText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }

    // Show conditions if any
    group.entries.mapNotNull { it.condition?.trim() }.filter { it.isNotEmpty() }.distinct().forEach { cond ->
        Text(
            text = cond,
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
    }

    // Show الخلاف notes if any
    wajhNotes.forEach { note ->
        Text(
            text = "الخلاف: $note",
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
    }
}

// MARK: - References Row (Exact port of iOS QiraatReferencesRow.swift)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QiraatReferencesRow(
    references: List<QiraatReference>,
    variant: QiraatVariant? = null,
    catalog: QiraatCatalog? = null,
    referenceStore: QiraatReferenceStore? = null,
) {
    // Nothing is drawn when the app has no references file at all (or before load when empty).
    if (referenceStore != null && referenceStore.isEmpty) return
    if (referenceStore == null && references.isEmpty()) return

    var expanded by remember(variant?.id, references) { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f)
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (references.isEmpty()) {
                Text(
                    text = "المصادر: لم يُوثَّق بعد",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("qiraat-references-none")
                )
            } else {
                // Header button with expand / collapse chevron + per-work summary chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(role = Role.Button) { expanded = !expanded }
                        .semantics(mergeDescendants = true) {
                            stateDescription = if (expanded) "مفتوح" else "مغلق"
                            role = Role.Button
                        }
                        .testTag("qiraat-references-row")
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "المصادر",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = QiraatThemeColors.mushafBrown
                        )
                        Icon(
                            imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = QiraatThemeColors.mushafBrown,
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        QiraatMatn.entries.filter { work -> references.any { it.work == work } }.forEach { work ->
                            val own = references.filter { it.work == work }
                            val verses = own.mapNotNull { it.verse }
                            val status = weakestReferenceStatus(own)
                            val tint = when (status) {
                                "verified" -> QiraatThemeColors.mushafBrown.copy(alpha = 0.18f)
                                "reviewed" -> QiraatThemeColors.mushafBrown.copy(alpha = 0.08f)
                                else -> Color.Transparent
                            }
                            Surface(
                                shape = CircleShape,
                                color = tint,
                                border = BorderStroke(1.dp, QiraatThemeColors.cardStroke),
                                modifier = Modifier.testTag("qiraat-reference-chip-${work.serialName}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = work.labelAr,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (verses.size == 1) {
                                        Text(
                                            text = verses.first().toString(),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    if (status != "extracted") {
                                        Text("·", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(
                                            text = referenceStatusLabelAr(status),
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Expanded Lines & Metadata from Matn
                AnimatedVisibility(visible = expanded) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        references.forEach { ref ->
                            val isMismatch = referenceStore != null && variant != null && catalog != null &&
                                referenceStore.consistency(ref, variant, catalog) is QiraatReferenceConsistency.Mismatch
                            val pills = remember(ref.readingIds, catalog) {
                                catalog?.let { rollupAuthorityPills(ref.readingIds, it) }.orEmpty()
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                                border = BorderStroke(1.dp, QiraatThemeColors.cardStroke),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = fromMatnWorkAr(ref.work),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = QiraatThemeColors.mushafBrown
                                        )
                                        ref.verse?.let { verse ->
                                            Text("البيت $verse", fontSize = 11.sp, color = QiraatThemeColors.mushafBrown)
                                        }
                                        ref.printedPage?.trim()?.takeIf { it.isNotEmpty() }?.let { page ->
                                            Text("ص $page", fontSize = 11.sp, color = QiraatThemeColors.mushafBrown)
                                        }
                                        Text(
                                            text = referenceStatusLabelAr(ref.status),
                                            fontSize = 10.sp,
                                            color = QiraatThemeColors.mushafBrown
                                        )
                                    }

                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                        modifier = Modifier.testTag("qiraat-reference-lines")
                                    ) {
                                        ref.lines.forEach { line ->
                                            Text(
                                                text = line,
                                                fontFamily = FontFamily.Serif,
                                                fontSize = 14.sp,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }

                                    ref.symbolText?.trim()?.takeIf { it.isNotEmpty() }?.let { symbol ->
                                        Text(
                                            text = "الرمز: $symbol",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    if (pills.isNotEmpty()) {
                                        Text(
                                            text = if (ref.side == "variant") "القرّاء المذكورون (بهذه القراءة)" else "القرّاء المذكورون (بالقراءة الأخرى)",
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        MatnAuthorityPillsRow(pills)
                                    }

                                    if (isMismatch) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            modifier = Modifier.testTag("qiraat-reference-mismatch")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Warning,
                                                contentDescription = null,
                                                tint = QiraatThemeColors.mushafBrown,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = "لا يطابق قراءات هذه الكلمة، يحتاج مراجعة",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = QiraatThemeColors.mushafBrown
                                            )
                                        }
                                    }

                                    ref.note?.trim()?.takeIf { it.isNotEmpty() }?.let { note ->
                                        Text(
                                            text = note,
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    if (isSafeShamelaUrl(ref.sourceUrl)) {
                                        val url = ref.sourceUrl!!.trim()
                                        Box(
                                            modifier = Modifier
                                                .defaultMinSize(minHeight = 44.dp)
                                                .clickable(role = Role.Button) {
                                                    runCatching { uriHandler.openUri(url) }
                                                }
                                                .testTag("qiraat-reference-source"),
                                            contentAlignment = Alignment.CenterStart,
                                        ) {
                                            Text(
                                                text = "افتح في الشاملة",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// MARK: - Word Peek View (iOS QiraatWordPeekView.swift)

/** The short summary that floats over the page while a held finger slides across the words. */
@Composable
fun QiraatPeekCard(value: WordSelection, catalog: QiraatCatalog, filter: QiraatFilter, modifier: Modifier = Modifier) {
    val uthmanicFont = rememberUthmanicFont()
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
            shadowElevation = 10.dp,
            modifier = modifier,
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(value.word.textUthmani, fontFamily = uthmanicFont, fontSize = 22.sp, color = QiraatThemeColors.mushafBrown)
                value.selection.variants.take(3).forEach { variant ->
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(variant.uthmaniText ?: variant.variantText, fontFamily = uthmanicFont, fontSize = 20.sp)
                            variant.performanceNote?.takeIf { it.isNotBlank() }?.let {
                                Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        PeekAuthorities(rollupAuthorityPills(variant.readingIds, catalog))
                    }
                }
                if (value.selection.variants.size > 3) PeekMore("و${value.selection.variants.size - 3} أخرى")
                val groups = value.selection.rulings.groupBy { it.categoryAr }.entries.toList()
                groups.take(2).forEach { (category, rulings) ->
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(category, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        rulings.flatMap { it.attributionByAction(filter, catalog) }.take(2).forEach { group ->
                            Text(group.action, fontSize = 12.sp)
                            PeekAuthorities(rollupAuthorityPills(group.entries.map { it.authorityId }.distinct(), catalog))
                        }
                    }
                }
                if (groups.size > 2) PeekMore("و${groups.size - 2} أبواب أخرى")
            }
        }
    }
}

@Composable
private fun PeekMore(text: String) = Text(text, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** One wrapping line «● قنبل  ● رويس», each dot in the reader's or narrator's colour. */
@Composable
private fun PeekAuthorities(pills: List<AuthorityPill>) {
    if (pills.isEmpty()) return
    Text(
        buildAnnotatedString {
            pills.forEachIndexed { index, pill ->
                if (index > 0) append("   ")
                withStyle(SpanStyle(color = hexColor(pill.color))) { append("●") }
                append("\u00A0" + pill.cleanName.replace(' ', '\u00A0'))
            }
        },
        fontSize = 12.sp,
    )
}

// MARK: - Compare View (Exact port of iOS QiraatCompareView.swift)

@Composable
fun QiraatCompareDialog(
    value: WordSelection,
    model: ReaderViewModel,
    onDismiss: () -> Unit
) {
    val catalog = model.qiraatStore.catalog
    val loci = remember(value.selection) { QiraatCompare.loci(value.selection) }
    var selectedLocusIndex by remember { mutableIntStateOf(0) }
    val locus = loci.getOrNull(selectedLocusIndex) ?: loci.firstOrNull()
    val pair = remember(value.selection, catalog) {
        QiraatCompare.defaultPair(value.selection, catalog) ?: (QiraatCompare.HAFS_READING_ID to "Q01")
    }
    var firstSelection by remember { mutableStateOf(pair.first) }
    var secondSelection by remember { mutableStateOf(pair.second) }
    var showMultiPicker by remember { mutableStateOf(false) }
    val uthmanicFont = rememberUthmanicFont()

    Dialog(onDismissRequest = onDismiss) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp),
                shadowElevation = 12.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                ) {
                    // Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "مقارنة القراءتين",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = { showMultiPicker = true },
                                modifier = Modifier.testTag("qiraat-compare-multi-picker")
                            ) {
                                Text("بحث", fontSize = 13.sp)
                            }
                            TextButton(onClick = onDismiss) { Text("إغلاق") }
                        }
                    }

                    if (locus == null) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("لا تتوفر مقارنة لهذا الموضع")
                        }
                    } else {
                        val voices1 = remember(firstSelection, locus) {
                            QiraatCompare.voice(firstSelection, locus, value.word, catalog)
                        }
                        val voices2 = remember(secondSelection, locus) {
                            QiraatCompare.voice(secondSelection, locus, value.word, catalog)
                        }
                        val isSame = voices1.flatMap { it.texts } == voices2.flatMap { it.texts } &&
                            voices1.flatMap { it.usul } == voices2.flatMap { it.usul }

                        // Locus picker if multiple
                        if (loci.size > 1) {
                            ScrollableTabRow(
                                selectedTabIndex = selectedLocusIndex,
                                edgePadding = 0.dp,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                            ) {
                                loci.forEachIndexed { idx, _ ->
                                    Tab(
                                        selected = selectedLocusIndex == idx,
                                        onClick = { selectedLocusIndex = idx },
                                        text = { Text("الموضع ${idx + 1}") }
                                    )
                                }
                            }
                        }

                        // Verdict (Label: تتفقان في هذه الكلمة / تختلفان في هذه الكلمة)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = if (isSame) Icons.Default.CheckCircle else Icons.Default.CompareArrows,
                                contentDescription = null,
                                tint = if (isSame) QiraatThemeColors.progressGreen else QiraatThemeColors.cautionOrange,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (isSame) "تتفقان في هذه الكلمة" else "تختلفان في هذه الكلمة",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isSame) QiraatThemeColors.progressGreen else QiraatThemeColors.cautionOrange
                            )
                        }

                        // Side by side columns: first on Right (RTL), second on Left
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CompareColumn(
                                modifier = Modifier.weight(1f),
                                selection = firstSelection,
                                onSelect = { firstSelection = it },
                                voices = voices1,
                                catalog = catalog,
                                uthmanicFont = uthmanicFont
                            )
                            CompareColumn(
                                modifier = Modifier.weight(1f),
                                selection = secondSelection,
                                onSelect = { secondSelection = it },
                                voices = voices2,
                                catalog = catalog,
                                uthmanicFont = uthmanicFont
                            )
                        }
                    }
                }
            }
        }
    }

    if (showMultiPicker) {
        QiraatPickerDialog(
            model = model,
            selectionMode = QiraatPickerSelectionMode.Multiple(max = 2),
            initialSelectedIds = listOf(firstSelection, secondSelection).distinct(),
            onPickMany = { ids ->
                if (ids.isNotEmpty()) firstSelection = ids[0]
                if (ids.size >= 2) secondSelection = ids[1]
            },
            onDismiss = { showMultiPicker = false },
        )
    }
}

@Composable
private fun CompareColumn(
    modifier: Modifier = Modifier,
    selection: String,
    onSelect: (String) -> Unit,
    voices: List<ComparedVoice>,
    catalog: QiraatCatalog,
    uthmanicFont: FontFamily
) {
    var expandedMenu by remember { mutableStateOf(false) }
    val currentName = remember(selection) {
        catalog.narrator(selection)?.let { "الراوي ${it.nameAr}" }
            ?: catalog.reader(selection)?.let { "الإمام ${it.nameArShort}" }
            ?: selection
    }
    val currentColor = remember(selection) {
        catalog.narrator(selection)?.color ?: catalog.reader(selection)?.color ?: "#2563EB"
    }

    Surface(
        modifier = modifier.fillMaxHeight(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Authority selector dropdown button
            Box {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(role = Role.Button) { expandedMenu = true }
                        .semantics(mergeDescendants = true) {
                            contentDescription = "اختر القارئ أو الراوي"
                            stateDescription = currentName
                            role = Role.Button
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .background(hexColor(currentColor), CircleShape)
                            )
                            Text(
                                text = currentName,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.ArrowDropDown,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                DropdownMenu(
                    expanded = expandedMenu,
                    onDismissRequest = { expandedMenu = false },
                    modifier = Modifier.heightIn(max = 320.dp)
                ) {
                    catalog.readers.sortedBy { it.sortOrder }.forEach { reader ->
                        DropdownMenuItem(
                            text = { Text("الإمام ${reader.nameArShort}", fontWeight = FontWeight.Bold) },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .background(hexColor(reader.color), CircleShape)
                                )
                            },
                            onClick = {
                                onSelect(reader.id)
                                expandedMenu = false
                            }
                        )
                        catalog.narrators(reader.id).forEach { narrator ->
                            DropdownMenuItem(
                                text = { Text("  الراوي ${narrator.nameAr}", fontSize = 13.sp) },
                                leadingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .background(hexColor(narrator.color), CircleShape)
                                    )
                                },
                                onClick = {
                                    onSelect(narrator.id)
                                    expandedMenu = false
                                }
                            )
                        }
                    }
                }
            }

            // Voices output
            if (voices.isEmpty()) {
                Text(
                    text = "لا توجد بيانات لهذا الاختيار",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                voices.forEach { voice ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(hexColor(voice.color), CircleShape)
                            )
                            Text(
                                text = voice.name,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        voice.texts.forEach { txt ->
                            Text(
                                text = txt,
                                fontFamily = uthmanicFont,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        voice.usul.forEach { u ->
                            Text(
                                text = u,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f))
                }
            }
        }
    }
}

// MARK: - Dialogs: Picker, Preferences, Legend, Page Summary, Hub

@Composable
fun QiraatPickerDialog(
    model: ReaderViewModel,
    selectionMode: QiraatPickerSelectionMode = QiraatPickerSelectionMode.Single,
    initialSelectedIds: List<String>? = null,
    onPickMany: ((List<String>) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    QiraatReaderPickerSheet(
        catalog = model.qiraatStore.catalog,
        selection = model.qiraatFilter,
        selectionMode = selectionMode,
        initialSelectedIds = initialSelectedIds,
        onSelectSingle = model::setFilter,
        onPickMany = onPickMany,
        onDismiss = onDismiss,
    )
}

@Composable
fun QiraatPreferencesDialog(model: ReaderViewModel, onDismiss: () -> Unit) {
    LaunchedEffect(Unit) { model.prepareHub() }
    val installed = model.usulCategories
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("تم") } },
        title = { Text("تفضيلات القراءات") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SwitchRow("إظهار علامات القراءات", model.qiraatEnabled, model::updateQiraatEnabled)
                SwitchRow("إظهار التصنيف الفرعي", model.showSubcategory, model::updateShowSubcategory)
                SwitchRow("فرش فقط", model.hidesUsul, model::updateHidesUsul)
                if (!model.hidesUsul && installed.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (!model.hidesUsul) {
                    installed.forEach { category ->
                        SwitchRow(
                            category.categoryAr,
                            category.code !in model.hiddenUsulCategories
                        ) { model.setCategoryVisible(category.code, it) }
                    }
                }
            }
        }
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, change: (Boolean) -> Unit) = Row(
    Modifier
        .fillMaxWidth()
        .padding(vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween
) {
    Text(label, modifier = Modifier.weight(1f))
    Switch(checked, change)
}

@Composable
fun QiraatLegendDialog(model: ReaderViewModel, onDismiss: () -> Unit) {
    QiraatLegendSheet(model = model, onDismiss = onDismiss)
}

@Composable
fun PageSummaryDialog(
    items: List<QiraatSummaryItem>,
    onSelect: (QiraatSummaryItem) -> Unit,
    onDismiss: () -> Unit
) {
    val uthmanicFont = rememberUthmanicFont()
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("تم") } },
        title = { Text("خلافات الصفحة") },
        text = {
            if (items.isEmpty()) {
                Text("لا توجد مواضع قراءة في هذه الصفحة")
            } else {
                LazyColumn(Modifier.heightIn(max = 480.dp)) {
                    items(items) { item ->
                        ListItem(
                            headlineContent = {
                                Text(
                                    text = item.word.textUthmani,
                                    fontFamily = uthmanicFont,
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            supportingContent = {
                                Text("${item.selection.variants.size} فرش · ${item.selection.rulings.size} أصول")
                            },
                            modifier = Modifier.clickable { onSelect(item) }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f))
                    }
                }
            }
        }
    )
}

internal enum class QiraatSearchScope(val label: String) {
    AUTHORITY("قارئ/راوٍ"), WORD("كلمة"), CATEGORY("باب")
}

internal fun filterUsulCategories(categories: List<UsulCategory>, query: String): List<UsulCategory> {
    val needle = foldArabic(query.trim())
    if (needle.isEmpty()) return categories
    return categories.filter { foldArabic(it.categoryAr).contains(needle) || it.code.contains(query, ignoreCase = true) }
}

internal fun filterUsulPlaces(category: UsulCategory, query: String, surahNames: Map<Int, String>): List<UsulPlace> {
    val trimmed = query.trim()
    val needle = foldArabic(trimmed)
    if (needle.isEmpty()) return category.places
    return category.places.filter { place ->
        foldArabic(place.baseText).contains(needle) ||
            place.page.toString().contains(trimmed) ||
            surahNames[place.surah]?.let { foldArabic(it).contains(needle) } == true
    }
}

internal fun qiraatWordResults(
    index: QiraatSearchIndex?,
    store: QiraatStore,
    query: String,
    ignoreTashkeel: Boolean,
): List<QiraatSearchResult> {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return emptyList()
    val folded = index?.word(trimmed).orEmpty()
    if (ignoreTashkeel) return folded
    val exact = Normalizer.normalize(trimmed, Normalizer.Form.NFC)
    return folded.filter { result ->
        val page = store.page(result.page) ?: return@filter false
        page.variants.any {
            it.surah == result.surah && it.ayah == result.ayah && it.startToken == result.token &&
                listOf(it.hafsText, it.variantText, it.uthmaniText.orEmpty()).any { text ->
                    Normalizer.normalize(text, Normalizer.Form.NFC).contains(exact)
                }
        } || page.rulings.any {
            it.surah == result.surah && it.ayah == result.ayah && it.startToken == result.token &&
                Normalizer.normalize(it.baseText, Normalizer.Form.NFC).contains(exact)
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun QiraatHub(model: ReaderViewModel, initialTab: Int, onClose: () -> Unit, onNavigate: (Int) -> Unit) {
    var tab by remember { mutableIntStateOf(initialTab) }
    var query by remember { mutableStateOf("") }
    var usulCategory by remember { mutableStateOf<UsulCategory?>(null) }
    var searchScope by remember { mutableStateOf(QiraatSearchScope.AUTHORITY) }
    var authority by remember { mutableStateOf<String?>(null) }
    var searchCategory by remember { mutableStateOf<String?>(null) }
    var ignoreTashkeel by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { model.prepareHub() }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.systemBarsPadding()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("مركز القراءات", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                TextButton(onClick = onClose) { Text("عودة للمصحف") }
            }
            PrimaryTabRow(tab) {
                listOf("الأصول", "البحث", "المتون", "المراجع").forEachIndexed { i, label ->
                    Tab(tab == i, { tab = i }, text = { Text(label) })
                }
            }
            when (tab) {
                0 -> if (model.usulCategories.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                } else {
                    Column {
                        OutlinedTextField(
                            query,
                            { query = it },
                            label = { Text(if (usulCategory == null) "بحث في أبواب الأصول..." else "بحث في الكلمات أو الصفحات...") },
                            modifier = Modifier.fillMaxWidth().padding(12.dp).testTag("usul-search-field"),
                            singleLine = true,
                        )
                        val selected = usulCategory
                        if (selected != null) {
                            TextButton(onClick = { usulCategory = null; query = "" }) { Text("رجوع إلى أبواب الأصول") }
                            LazyColumn {
                                items(filterUsulPlaces(selected, query, model.surahNames), key = { it.id }) { place ->
                                    ListItem(
                                        headlineContent = { Text(place.baseText.ifEmpty { "${place.surah}:${place.ayah}" }) },
                                        supportingContent = { Text("صفحة ${place.page} · ${model.surahNames[place.surah] ?: place.surah} · آية ${place.ayah}") },
                                        modifier = Modifier.clickable { onNavigate(place.page) }
                                    )
                                }
                            }
                        } else {
                            LazyColumn {
                                items(filterUsulCategories(model.usulCategories, query), key = { it.code }) { category ->
                                    ListItem(
                                        headlineContent = { Text(category.categoryAr, color = hexColor(category.color)) },
                                        trailingContent = { Text(category.count.toString()) },
                                        modifier = Modifier.clickable { usulCategory = category; query = "" }
                                    )
                                }
                            }
                        }
                    }
                }
                1 -> Column {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                        QiraatSearchScope.entries.forEachIndexed { index, scope ->
                            SegmentedButton(
                                selected = searchScope == scope,
                                onClick = {
                                    searchScope = scope
                                    query = ""
                                    authority = null
                                    searchCategory = null
                                },
                                shape = SegmentedButtonDefaults.itemShape(index, QiraatSearchScope.entries.size),
                            ) { Text(scope.label) }
                        }
                    }
                    OutlinedTextField(
                        query,
                        { query = it },
                        label = { Text(when (searchScope) {
                            QiraatSearchScope.AUTHORITY -> "ابحث عن قارئ أو راوٍ"
                            QiraatSearchScope.WORD -> "ابحث في كلمات الخلاف"
                            QiraatSearchScope.CATEGORY -> "ابحث عن باب"
                        }) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp)
                            .testTag("qiraat-search-field"),
                        singleLine = true,
                    )
                    if (searchScope == QiraatSearchScope.WORD) {
                        Row(
                            Modifier.fillMaxWidth().clickable { ignoreTashkeel = !ignoreTashkeel }.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("تجاهل التشكيل", Modifier.weight(1f))
                            Switch(ignoreTashkeel, { ignoreTashkeel = it })
                        }
                    }
                    val results = remember(query, searchScope, authority, searchCategory, ignoreTashkeel, model.searchIndex) {
                        when (searchScope) {
                            QiraatSearchScope.AUTHORITY -> authority?.let { model.searchIndex?.authority(it) }.orEmpty()
                            QiraatSearchScope.WORD -> qiraatWordResults(model.searchIndex, model.qiraatStore, query, ignoreTashkeel)
                            QiraatSearchScope.CATEGORY -> searchCategory?.let { model.searchIndex?.category(it) }.orEmpty()
                        }
                    }
                    LazyColumn {
                        if (searchScope == QiraatSearchScope.AUTHORITY && authority == null) {
                            model.qiraatStore.catalog.readers.sortedBy { it.sortOrder }.forEach { reader ->
                                if (foldArabic(reader.nameAr).contains(foldArabic(query))) {
                                    item("reader-${reader.id}") {
                                        ListItem(headlineContent = { Text(reader.nameAr) }, modifier = Modifier.clickable { authority = reader.id })
                                    }
                                }
                                items(model.qiraatStore.catalog.narrators(reader.id).filter {
                                    foldArabic(it.nameAr).contains(foldArabic(query)) || foldArabic(reader.nameAr).contains(foldArabic(query))
                                }, key = { "narrator-${it.id}" }) { narrator ->
                                    ListItem(headlineContent = { Text(narrator.nameAr) }, supportingContent = { Text(reader.nameAr) }, modifier = Modifier.clickable { authority = narrator.id })
                                }
                            }
                        } else if (searchScope == QiraatSearchScope.CATEGORY && searchCategory == null) {
                            items(filterUsulCategories(model.usulCategories, query), key = { "category-${it.code}" }) { category ->
                                ListItem(headlineContent = { Text(category.categoryAr) }, trailingContent = { Text(category.count.toString()) }, modifier = Modifier.clickable { searchCategory = category.code })
                            }
                        } else items(results, key = { "${it.page}-${it.surah}-${it.ayah}-${it.token}" }) { result ->
                            ListItem(
                                headlineContent = { Text(result.displayText.ifEmpty { "موضع قراءة" }) },
                                supportingContent = { Text("صفحة ${result.page} · ${result.surah}:${result.ayah}") },
                                modifier = Modifier.clickable { onNavigate(result.page) }
                            )
                        }
                    }
                }
                2 -> MutoonTabContent(model)
                else -> {
                    val loadedReferences by produceState(initialValue = model.referencesOrNull, model) {
                        if (value == null) value = model.awaitReferences()
                    }
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        val refStore = loadedReferences
                        if (refStore == null) {
                            CircularProgressIndicator()
                        } else {
                            Text(
                                "${refStore.count} شاهدًا مرتبطًا بمواضع الفرش\nتظهر الشواهد داخل بطاقة الكلمة.",
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }
}

fun hexColor(value: String): Color = runCatching { Color(android.graphics.Color.parseColor(value)) }.getOrDefault(Color.Gray)
