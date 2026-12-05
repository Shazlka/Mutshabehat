package com.shazlka.qiraat.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shazlka.qiraat.core.*
import com.shazlka.qiraat.ui.QiraatBottomSheet
import com.shazlka.qiraat.ui.SheetDetent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal const val MUTOON_SEARCH_DEBOUNCE_MILLIS = 250L
private val MatnSymbolRed = Color(0xFFDC2626)

private data class OpenMatnVerse(
    val work: QiraatMatn,
    val chapterTitle: String,
    val verse: MatnVerse,
    val siblings: List<MatnVerse>,
)

/**
 * Exact port of iOS `MutoonView.swift`:
 * - Cross-book search with 250 ms debounce across الشاطبية، الدرة، طيبة النشر (QRT-055)
 * - Book -> Chapters -> Chapter Verses navigation with no 500-verse cap (QRT-051)
 * - Red symbols toggle (`mutoon-symbols-toggle`) and inline symbol key (`mutoon-symbols-key`) (QRT-053)
 * - Inline highlighted tappable symbols + `MatnSymbolCard` + authority pills (QRT-054)
 */
@Composable
fun MutoonTabContent(model: ReaderViewModel) {
    val loadedMatnLibrary by produceState(initialValue = model.matnLibraryOrNull, model) {
        if (value == null) value = model.awaitMatnLibrary()
    }
    val library = loadedMatnLibrary
    if (library == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    if (library.isEmpty) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp)
                .testTag("mutoon-empty"),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("المتون غير مضمّنة في هذه النسخة", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "تُضاف المتون عند بناء التطبيق من نسختك من الكتب.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    val catalog = model.qiraatStore.catalog
    val showsSymbols = model.showsMutoonSymbols
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<MatnSearchHit>>(emptyList()) }
    var hitsQuery by remember { mutableStateOf("") }
    var selectedWork by remember { mutableStateOf<QiraatMatn?>(null) }
    var selectedChapterIndex by remember { mutableStateOf<Int?>(null) }
    var openVerse by remember { mutableStateOf<OpenMatnVerse?>(null) }
    var shownSymbol by remember { mutableStateOf<MatnSymbolAnnotation?>(null) }

    LaunchedEffect(query, library) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            hits = emptyList()
            hitsQuery = ""
            return@LaunchedEffect
        }
        delay(MUTOON_SEARCH_DEBOUNCE_MILLIS)
        val found = withContext(Dispatchers.Default) { library.search(trimmed) }
        if (query.trim() == trimmed) {
            hits = found
            hitsQuery = trimmed
        }
    }

    BackHandler(enabled = selectedChapterIndex != null || selectedWork != null) {
        if (selectedChapterIndex != null) selectedChapterIndex = null
        else selectedWork = null
    }

    Column(Modifier.fillMaxSize()) {
        // Top bar: navigation breadcrumb (when inside book/chapter) + symbols toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (selectedWork != null && query.isBlank()) {
                val activeWork = library.work(selectedWork!!)
                val activeChapter = selectedChapterIndex?.let { activeWork?.chapters?.getOrNull(it) }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    IconButton(
                        onClick = {
                            if (selectedChapterIndex != null) selectedChapterIndex = null
                            else selectedWork = null
                        },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                    Text(
                        text = activeChapter?.title ?: activeWork?.title ?: selectedWork!!.labelAr,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Spacer(Modifier.weight(1f))
            }

            if (library.hasSymbols) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .clickable { model.updateShowsMutoonSymbols(!showsSymbols) }
                        .padding(horizontal = 4.dp)
                        .testTag("mutoon-symbols-toggle"),
                ) {
                    Text(
                        text = "تمييز الرموز",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Switch(
                        checked = showsSymbols,
                        onCheckedChange = model::updateShowsMutoonSymbols,
                    )
                }
            }
        }

        // Cross-book search field (root level; typing searches all 3 books with 250 ms debounce)
        if (selectedWork == null || query.isNotBlank()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("ابحث في المتون أو اكتب رقم البيت") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(
                            onClick = { query = "" },
                            modifier = Modifier.testTag("mutoon-search-clear"),
                        ) {
                            Icon(Icons.Default.Clear, contentDescription = "مسح البحث")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .testTag("mutoon-search-field"),
            )
        }

        val showSymbolKeyAtRoot = showsSymbols && library.hasSymbols && selectedWork == null
        if (showSymbolKeyAtRoot) {
            MatnSymbolKey(Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        }

        val trimmedQuery = query.trim()
        when {
            trimmedQuery.isNotEmpty() -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (hits.isEmpty() && hitsQuery == trimmedQuery) {
                        item("empty") {
                            Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                                Text("لا نتائج", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    } else {
                        items(hits, key = { "${it.work.serialName}-${it.verse.number}" }) { hit ->
                            MatnVerseCard(
                                work = hit.work,
                                chapterTitle = hit.chapter,
                                verse = hit.verse,
                                marks = library.symbols(hit.work, hit.verse.number),
                                sharh = library.sharh(hit.work, hit.verse.number),
                                catalog = catalog,
                                showsSymbols = showsSymbols,
                                onTapSymbol = { shownSymbol = it },
                                onTapVerse = {
                                    openVerse = OpenMatnVerse(hit.work, hit.chapter, hit.verse, listOf(hit.verse))
                                },
                                modifier = Modifier.testTag("mutoon-search-result"),
                            )
                        }
                    }
                }
            }

            selectedWork == null -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 4.dp),
                ) {
                    items(library.works, key = { it.work.serialName }) { work ->
                        ListItem(
                            headlineContent = { Text(work.title, fontWeight = FontWeight.Bold) },
                            supportingContent = {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(work.author, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("${arabicDigitsText(work.verseCount)} بيتًا", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            },
                            trailingContent = { Icon(Icons.Default.ChevronLeft, contentDescription = null) },
                            modifier = Modifier
                                .clickable {
                                    selectedWork = work.work
                                    selectedChapterIndex = null
                                }
                                .testTag("mutoon-work-${work.work.serialName}"),
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                    }
                }
            }

            selectedChapterIndex == null -> {
                val work = library.work(selectedWork!!)
                if (work != null) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 4.dp),
                    ) {
                        itemsIndexed(work.chapters, key = { idx, _ -> "ch-$idx" }) { index, chapter ->
                            val first = chapter.verses.firstOrNull()
                            val last = chapter.verses.lastOrNull()
                            ListItem(
                                headlineContent = { Text(chapter.title) },
                                supportingContent = if (first != null && last != null) {
                                    { Text("الأبيات ${arabicDigitsText(first.number)}–${arabicDigitsText(last.number)}", fontSize = 12.sp) }
                                } else null,
                                trailingContent = { Icon(Icons.Default.ChevronLeft, contentDescription = null) },
                                modifier = Modifier
                                    .clickable { selectedChapterIndex = index }
                                    .testTag("mutoon-chapter-$index"),
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                        }
                    }
                }
            }

            else -> {
                val workKey = selectedWork!!
                val chapter = library.work(workKey)?.chapters?.getOrNull(selectedChapterIndex!!)
                if (chapter != null) {
                    val chapterHasSymbols = remember(chapter, library, workKey) {
                        chapter.verses.any { library.symbols(workKey, it.number).isNotEmpty() }
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (showsSymbols && chapterHasSymbols) {
                            item("symbol-key") {
                                MatnSymbolKey(Modifier.padding(vertical = 4.dp))
                            }
                        }
                        items(chapter.verses, key = { it.number }) { verse ->
                            MatnVerseCard(
                                work = workKey,
                                chapterTitle = null,
                                verse = verse,
                                marks = library.symbols(workKey, verse.number),
                                sharh = library.sharh(workKey, verse.number),
                                catalog = catalog,
                                showsSymbols = showsSymbols,
                                onTapSymbol = { shownSymbol = it },
                                onTapVerse = {
                                    openVerse = OpenMatnVerse(workKey, chapter.title, verse, chapter.verses)
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    openVerse?.let { opened ->
        MatnVerseDetailSheet(
            work = opened.work,
            chapterTitle = opened.chapterTitle,
            allVerses = opened.siblings,
            initialVerse = opened.verse,
            library = library,
            catalog = catalog,
            showsSymbols = showsSymbols,
            onTapSymbol = { shownSymbol = it },
            onDismiss = { openVerse = null },
        )
    }

    shownSymbol?.let { mark ->
        MatnSymbolCardSheet(
            mark = mark,
            catalog = catalog,
            onDismiss = { shownSymbol = null },
        )
    }
}

@Composable
private fun MatnSymbolKey(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = "الأحمر: رمز قارئ أو راوٍ — اضغط لمعرفة المقصود" }
            .testTag("mutoon-symbols-key"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(MatnSymbolRed, CircleShape),
        )
        Text(
            text = "الأحمر: رمز قارئ أو راوٍ — اضغط لمعرفة المقصود",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MatnVerseCard(
    work: QiraatMatn,
    chapterTitle: String?,
    verse: MatnVerse,
    marks: List<MatnSymbolAnnotation>,
    sharh: Pair<MatnWorkSharh, MatnSharhEntry>?,
    catalog: QiraatCatalog?,
    showsSymbols: Boolean,
    onTapSymbol: (MatnSymbolAnnotation) -> Unit,
    onTapVerse: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val visibleMarks = if (showsSymbols) marks else emptyList()
    val readingIds = remember(visibleMarks) { visibleMarks.flatMap { it.readingIds }.distinct().sorted() }
    val pills = remember(readingIds, catalog) { MatnSymbols.authorityPills(readingIds, catalog) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onTapVerse),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, QiraatThemeColors.cardStroke),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 1. Classification line
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(work.labelAr, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = QiraatThemeColors.mushafBrown)
                if (!chapterTitle.isNullOrBlank()) {
                    Text("·", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = chapterTitle,
                        fontSize = 12.sp,
                        color = QiraatThemeColors.mushafBrown,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Text("·", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    text = "البيت ${arabicDigitsText(verse.number)}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = QiraatThemeColors.mushafBrown,
                    modifier = Modifier.testTag("mutoon-verse-${verse.number}"),
                )
                Spacer(Modifier.weight(1f))
                verse.printedPage?.takeIf { it.isNotBlank() }?.let { page ->
                    Text(
                        text = "ص ${arabicDigitsInString(page)}",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 2. Verse lines with inline red / colored tappable symbols
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                verse.lines.forEachIndexed { index, line ->
                    val lineMarks = visibleMarks.filter { it.line == index }
                    MatnLineText(
                        line = line,
                        marks = lineMarks,
                        onTapSymbol = onTapSymbol,
                        onTapLine = onTapVerse,
                        modifier = Modifier.testTag("mutoon-line-${verse.number}-$index"),
                    )
                }
            }

            // 3. Authority pills
            if (pills.isNotEmpty()) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .testTag("mutoon-verse-readers-${verse.number}"),
                ) {
                    Text(
                        text = "القراء والرواة:",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = QiraatThemeColors.mushafBrown,
                    )
                    MatnAuthorityPillsRow(pills)
                }
            }

            // 4. Sharh indicator & action row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp)
                    .testTag("mutoon-verse-action-${verse.number}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (sharh != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.MenuBook,
                            contentDescription = null,
                            tint = QiraatThemeColors.mushafBrown,
                            modifier = Modifier.size(14.dp),
                        )
                        Text("الشرح متاح", fontSize = 11.sp, color = QiraatThemeColors.mushafBrown)
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "عرض البيت والشرح",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = QiraatThemeColors.mushafBrown,
                    )
                    Icon(
                        imageVector = Icons.Default.ChevronLeft,
                        contentDescription = null,
                        tint = QiraatThemeColors.mushafBrown,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MatnLineText(
    line: String,
    marks: List<MatnSymbolAnnotation>,
    onTapSymbol: (MatnSymbolAnnotation) -> Unit,
    onTapLine: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val spans = remember(line, marks) { MatnLibrary.resolveSymbolSpans(line, marks) }
    val annotated = remember(line, spans) {
        buildAnnotatedString {
            append(line)
            for (span in spans) {
                val color = if (span.mark.isAssignment) hexColor(span.mark.assignmentColorHex) else MatnSymbolRed
                addStyle(
                    style = SpanStyle(
                        color = color,
                        fontWeight = FontWeight.Bold,
                        textDecoration = if (span.mark.isAssignment) TextDecoration.Underline else TextDecoration.None,
                    ),
                    start = span.utf16Start,
                    end = span.utf16End,
                )
            }
        }
    }
    var layoutResult by remember(line) { mutableStateOf<TextLayoutResult?>(null) }

    Text(
        text = annotated,
        fontFamily = FontFamily.Serif,
        fontSize = 17.sp,
        lineHeight = 28.sp,
        color = MaterialTheme.colorScheme.onSurface,
        onTextLayout = { layoutResult = it },
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(spans, onTapSymbol, onTapLine) {
                detectTapGestures { offset ->
                    val layout = layoutResult
                    val hit = if (layout != null && spans.isNotEmpty()) {
                        val pos = layout.getOffsetForPosition(offset)
                        spans.firstOrNull { pos in it.utf16Start until it.utf16End }
                            ?: spans.firstOrNull { span ->
                                (span.utf16Start until span.utf16End).any { i ->
                                    runCatching { layout.getBoundingBox(i).inflate(8f).contains(offset) }.getOrDefault(false)
                                }
                            }
                    } else null
                    if (hit != null) onTapSymbol(hit.mark) else onTapLine?.invoke()
                }
            },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MatnAuthorityPillsRow(pills: List<AuthorityPill>) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        pills.forEach { pill ->
            val color = hexColor(pill.color)
            Surface(
                shape = CircleShape,
                color = color.copy(alpha = 0.10f),
                border = BorderStroke(1.dp, color.copy(alpha = 0.55f)),
                modifier = Modifier.clearAndSetSemantics { contentDescription = pill.name },
            ) {
                Row(
                    modifier = Modifier.padding(start = 4.dp, end = 9.dp, top = 3.dp, bottom = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .background(color, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(pill.initial, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                    Text(pill.name, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MatnVerseDetailSheet(
    work: QiraatMatn,
    chapterTitle: String,
    allVerses: List<MatnVerse>,
    initialVerse: MatnVerse,
    library: MatnLibrary,
    catalog: QiraatCatalog?,
    showsSymbols: Boolean,
    onTapSymbol: (MatnSymbolAnnotation) -> Unit,
    onDismiss: () -> Unit,
) {
    var currentVerse by remember(initialVerse) { mutableStateOf(initialVerse) }
    val currentIndex = allVerses.indexOfFirst { it.number == currentVerse.number }
    val marks = if (showsSymbols) library.symbols(work, currentVerse.number) else emptyList()
    val sharh = library.sharh(work, currentVerse.number)
    val readingIds = remember(marks) { marks.flatMap { it.readingIds }.distinct().sorted() }
    val pills = remember(readingIds, catalog) { MatnSymbols.authorityPills(readingIds, catalog) }

    fun step(direction: SwipeStep) {
        val target = allVerses.getOrNull(currentIndex + if (direction == SwipeStep.NEXT) 1 else -1) ?: return
        if (currentIndex >= 0) currentVerse = target
    }

    QiraatBottomSheet(onDismiss, detents = setOf(SheetDetent.MEDIUM, SheetDetent.LARGE)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("mutoon-verse-sheet"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${work.labelAr} · البيت ${arabicDigitsText(currentVerse.number)}",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("mutoon-verse-sheet-close"),
                    ) {
                        Text("إغلاق", color = QiraatThemeColors.mushafBrown)
                    }
                }

                val scroll = remember(currentVerse) { androidx.compose.foundation.ScrollState(0) }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalSwipe { dx, dy -> SwipeNavigation.verse(dx, dy)?.let(::step) }
                        .verticalScroll(scroll)
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (allVerses.size > 1) {
                        StepNavigator(
                            previousLabel = "البيت السابق",
                            nextLabel = "البيت التالي",
                            position = "البيت ${arabicDigitsText(currentVerse.number)} من ${arabicDigitsText(allVerses.size)}",
                            hasPrevious = currentIndex > 0,
                            hasNext = currentIndex >= 0 && currentIndex < allVerses.lastIndex,
                            previousTag = "mutoon-verse-sheet-prev",
                            nextTag = "mutoon-verse-sheet-next",
                            onPrevious = { step(SwipeStep.PREVIOUS) },
                            onNext = { step(SwipeStep.NEXT) },
                        )
                    }

                    // Verse card
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        border = BorderStroke(1.dp, QiraatThemeColors.cardStroke),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(chapterTitle, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = QiraatThemeColors.mushafBrown)
                            currentVerse.lines.forEachIndexed { index, line ->
                                MatnLineText(
                                    line = line,
                                    marks = marks.filter { it.line == index },
                                    onTapSymbol = onTapSymbol,
                                )
                            }
                            if (pills.isNotEmpty()) {
                                Text("القراء والرواة:", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = QiraatThemeColors.mushafBrown)
                                MatnAuthorityPillsRow(pills)
                            }
                        }
                    }

                    // Sharh card
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        border = BorderStroke(1.dp, QiraatThemeColors.cardStroke),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(Icons.Default.MenuBook, contentDescription = null, tint = QiraatThemeColors.mushafBrown, modifier = Modifier.size(16.dp))
                                Text(
                                    text = sharh?.first?.title ?: if (work == QiraatMatn.DURRAH) "الدرة المضية" else "الشرح",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = QiraatThemeColors.mushafBrown,
                                )
                                val author = sharh?.first?.author?.takeIf { it.isNotBlank() }
                                if (author != null) {
                                    Text("· $author", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                } else {
                                    Spacer(Modifier.weight(1f))
                                }
                                sharh?.second?.pages?.takeIf { it.isNotEmpty() }?.let { pages ->
                                    Text("ص ${arabicDigitsInString(pages.joinToString("، "))}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                            val sharhText = sharh?.second?.text?.takeIf { it.isNotBlank() }
                            if (sharhText != null) {
                                Text(
                                    text = sharhText,
                                    fontSize = 15.sp,
                                    lineHeight = 25.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.testTag("mutoon-verse-sheet-sharh-text"),
                                )
                            } else {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.testTag("mutoon-verse-sheet-sharh-empty"),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                                        Text("لا يتوفر شرح لهذا البيت في المرجع المضمّن", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (work == QiraatMatn.DURRAH) {
                                        Text(
                                            "منظومة الدرة تعتمد أصولها على الشاطبية وفرشها على ما خالف أصله، ولم يُضمَّن لها شرح مستقل في التطبيق حالياً.",
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Symbols breakdown (tappable rows opening MatnSymbolCard)
                    if (marks.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            border = BorderStroke(1.dp, QiraatThemeColors.cardStroke),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "الرموز والدلالات في هذا البيت",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = QiraatThemeColors.mushafBrown,
                                )
                                marks.forEach { mark ->
                                    val markColor = if (mark.isAssignment) hexColor(mark.assignmentColorHex) else MatnSymbolRed
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onTapSymbol(mark) },
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Text(
                                                text = mark.text,
                                                fontFamily = FontFamily.Serif,
                                                fontSize = 20.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = markColor,
                                                modifier = Modifier.widthIn(min = 28.dp),
                                            )
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                            ) {
                                                Text(
                                                    text = mark.namesAr(catalog),
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                )
                                                mark.symbolDefinition?.readerAr?.let { reader ->
                                                    Text("القارئ: $reader", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                                if (mark.note.isNotBlank()) {
                                                    Text(mark.note, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                            }
                                            Icon(Icons.Default.ChevronLeft, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MatnSymbolCardSheet(
    mark: MatnSymbolAnnotation,
    catalog: QiraatCatalog?,
    onDismiss: () -> Unit,
) {
    val markColor = if (mark.isAssignment) hexColor(mark.assignmentColorHex) else MatnSymbolRed
    val kindLabel = when {
        mark.isAssignment -> "تعيين على الكلمة"
        mark.kind == MatnSymbolKind.READER -> "رمز قارئ"
        mark.kind == MatnSymbolKind.NARRATOR -> "رمز راوٍ"
        else -> "رمز جماعي"
    }

    QiraatBottomSheet(onDismiss, detents = setOf(SheetDetent.MEDIUM, SheetDetent.LARGE)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
                    .testTag("mutoon-symbol-card"),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = mark.work.labelAr,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("mutoon-symbol-done"),
                    ) {
                        Text("تم", fontWeight = FontWeight.Bold)
                    }
                }

                // Header section
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = mark.text,
                                fontFamily = FontFamily.Serif,
                                fontSize = 32.sp,
                                fontWeight = FontWeight.Bold,
                                color = markColor,
                                modifier = Modifier.testTag("mutoon-symbol-text"),
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(kindLabel, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = mark.namesAr(catalog),
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.testTag("mutoon-symbol-names"),
                                )
                            }
                        }
                        mark.symbolDefinition?.readerAr?.let { reader ->
                            SymbolDetailRow(
                                title = "القارئ",
                                value = reader,
                                modifier = Modifier.testTag("mutoon-symbol-reader"),
                            )
                        }
                    }
                }

                // Metadata section
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (mark.note.isNotBlank()) {
                            SymbolDetailRow("الدلالة هنا", mark.note)
                        }
                        mark.symbolDefinition?.let { def ->
                            SymbolDetailRow("القاعدة", "من البيت ${def.definedIn} في ${mark.work.labelAr}")
                        }
                        if (mark.source.isNotBlank()) {
                            SymbolDetailRow("المصدر", mark.source)
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("الحالة", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            when {
                                mark.isAssignment -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Default.Edit, contentDescription = null, tint = QiraatThemeColors.progressGreen, modifier = Modifier.size(16.dp))
                                    Text("عُيّن يدويًا من محرر المتون", color = QiraatThemeColors.progressGreen, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                }
                                mark.method == MatnSymbolMethod.HAND -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Default.Verified, contentDescription = null, tint = QiraatThemeColors.progressGreen, modifier = Modifier.size(16.dp))
                                    Text("محقَّق من الشرح", color = QiraatThemeColors.progressGreen, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                }
                                else -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = QiraatThemeColors.progressGreen, modifier = Modifier.size(16.dp))
                                        Text("مطابق لقول الشارح (آليًّا)", color = QiraatThemeColors.progressGreen, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                    }
                                    Text(
                                        "مجموع ما تدل عليه الرموز في هذا الموضع هو القرّاء الذين سمّاهم الشارح للبيت نفسه.",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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

@Composable
private fun SymbolDetailRow(
    title: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}

private fun arabicDigitsText(value: Int): String =
    com.shazlka.qiraat.reading.ArabicDigits.formatWhole(value.toLong())

private fun arabicDigitsInString(text: String): String = buildString {
    text.forEach { ch ->
        if (ch in '0'..'9') append(('٠'.code + (ch - '0')).toChar()) else append(ch)
    }
}
