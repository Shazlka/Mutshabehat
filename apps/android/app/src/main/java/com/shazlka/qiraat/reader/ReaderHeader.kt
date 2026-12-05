package com.shazlka.qiraat.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shazlka.qiraat.core.PageMetadata
import com.shazlka.qiraat.core.QiraatCatalog
import com.shazlka.qiraat.core.QiraatFilter
import com.shazlka.qiraat.core.filterName
import com.shazlka.qiraat.memorization.MemorizationPageProgress
import com.shazlka.qiraat.memorization.MemorizationStatus
import com.shazlka.qiraat.reading.ArabicDigits
import com.shazlka.qiraat.settings.AppLanguage
import com.shazlka.qiraat.ui.TokenColor
import com.shazlka.qiraat.ui.Tokens

internal data class ReaderHeaderSection(val juz: String, val hizb: String, val quarter: Int, val description: String)

internal fun readerHeaderTitle(names: List<String>, language: AppLanguage): String =
    names.joinToString(" · ") { name ->
        if (language == AppLanguage.ENGLISH) "Surah ${name.replace("سورة ", "")}"
        else if (name.startsWith("سورة")) name else "سورة $name"
    }

internal fun readerHeaderSection(metadata: PageMetadata, language: AppLanguage): ReaderHeaderSection {
    val quarter = metadata.rubInHizb
    val juz = metadata.juz
    val hizb = metadata.hizb
    return if (language == AppLanguage.ENGLISH) {
        ReaderHeaderSection("Juz $juz", "Hizb $hizb", quarter, "Juz $juz, Hizb $hizb, quarter $quarter of 4")
    } else {
        val juzText = "جزء ${headerDigits(juz)}"
        val hizbText = "حزب ${headerDigits(hizb)}"
        ReaderHeaderSection(juzText, hizbText, quarter, "$juzText، $hizbText، الربع ${headerDigits(quarter)} من ٤")
    }
}

internal fun headerDigits(value: Int): String = ArabicDigits.formatWhole(value.toLong())

internal data class ReaderHeaderFilter(val shortName: String, val fullName: String, val colorHex: String?)

internal fun QiraatCatalog.readerHeaderFilter(filter: QiraatFilter): ReaderHeaderFilter? = when (filter) {
    QiraatFilter.All -> null
    is QiraatFilter.Reader -> reader(filter.id)?.let {
        ReaderHeaderFilter(it.nameArShort, filterName(filter), it.color)
    } ?: ReaderHeaderFilter(filter.id, filter.id, null)
    is QiraatFilter.Reading -> narrator(filter.id)?.let {
        val fullName = filterName(filter)
        ReaderHeaderFilter(fullName.removePrefix("الراوي "), fullName, it.color)
    } ?: ReaderHeaderFilter(filter.id, filter.id, null)
}

internal enum class HeaderMark { FULL, LABELED, MINIMAL }

internal enum class HeaderFit(
    val mark: HeaderMark,
    val stacked: Boolean = false,
    val percent: Boolean = true,
    val fontScaleCap: Float = 1.35f,
) {
    FULL(HeaderMark.FULL),
    LABELED(HeaderMark.LABELED),
    STACKED(HeaderMark.LABELED, stacked = true),
    RING(HeaderMark.LABELED, stacked = true, percent = false),
    MINIMAL(HeaderMark.MINIMAL, stacked = true, percent = false),
    STANDARD_TEXT(HeaderMark.MINIMAL, stacked = true, percent = false, fontScaleCap = 1f),
    TIGHT(HeaderMark.MINIMAL, stacked = true, percent = false, fontScaleCap = 1f),
}

internal fun headerRemainingWidth(width: Int, fixedWidth: Int, gaps: Int): Int =
    (width - fixedWidth - gaps).coerceAtLeast(0)

internal fun headerFilterBudget(available: Int, target: Int): Int =
    maxOf(available - target, minOf(available, target))

@Composable
internal fun ReaderHeader(
    metadata: PageMetadata?,
    pageNumber: Int,
    language: AppLanguage,
    khatmaPercent: Double,
    filter: ReaderHeaderFilter?,
    isBookmarked: Boolean,
    memorization: MemorizationPageProgress?,
    onTapHeader: () -> Unit,
    onToggleBookmark: () -> Unit,
    onOpenIndex: () -> Unit,
    onOpenStatistics: () -> Unit,
    onOpenQiraatPicker: () -> Unit,
    onOpenMemorization: () -> Unit,
) {
    val english = language == AppLanguage.ENGLISH
    val title = readerHeaderTitle(metadata?.surahNames.orEmpty(), language)
    val section = metadata?.let { readerHeaderSection(it, language) }
    val ink = MaterialTheme.colorScheme.onBackground
    val paper = MaterialTheme.colorScheme.background
    val dark = paper.luminance() < 0.5f
    val density = LocalDensity.current
    val surahFont = rememberUthmanicFont()
    val page = headerDigits(pageNumber)
    val bookmarkLabel = if (english) {
        if (isBookmarked) "Remove page bookmark" else "Bookmark page"
    } else {
        if (isBookmarked) "إزالة فاصلة الصفحة" else "إضافة فاصلة للصفحة"
    }
    val headerDirection = if (english) LayoutDirection.Ltr else LayoutDirection.Rtl

    CompositionLocalProvider(LocalLayoutDirection provides headerDirection) {
        SubcomposeLayout(
            Modifier.fillMaxWidth().height(52.dp)
                .clickable(
                    interactionSource = null,
                    indication = null,
                    onClickLabel = if (english) "Toggle reader controls" else "إظهار أو إخفاء أدوات القراءة",
                    onClick = onTapHeader,
                )
                .padding(horizontal = 16.dp),
        ) { constraints ->
            val itemConstraints = Constraints(maxHeight = constraints.maxHeight)
            val width = constraints.maxWidth
            val height = constraints.maxHeight

            // Choose the first row with room for the title at its natural width.
            for (fit in HeaderFit.entries) {
                val tight = fit == HeaderFit.TIGHT
                val outerGap = (if (tight) 6 else 10).dp.roundToPx()
                val innerGap = (if (tight) 5 else 8).dp.roundToPx()
                val spacer = (if (tight) 4 else 8).dp.roundToPx()
                val textDensity = Density(density.density, density.fontScale.coerceAtMost(fit.fontScaleCap))
                val row = subcompose(fit) {
                    CompositionLocalProvider(LocalDensity provides textDensity) {
                        Box {
                            HeaderText(page, ink, 19, FontWeight.Bold,
                                Modifier.testTag("reading-page-number").clearAndSetSemantics {
                                    contentDescription = (if (english) "Page " else "صفحة ") + page
                                })
                        }
                        Box {
                            if (title.isNotEmpty()) {
                                BasicText(
                                    title,
                                    modifier = Modifier.testTag("reading-surah-title").clickable(
                                        onClickLabel = if (english) "Open the index" else "فتح الفهرس",
                                        onClick = onOpenIndex,
                                    ),
                                    style = TextStyle(color = ink, fontSize = 19.sp, fontFamily = surahFont),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = if (tight) TextOverflow.Ellipsis else TextOverflow.Clip,
                                    autoSize = if (tight) TextAutoSize.StepBased(14.25.sp, 19.sp, 0.25.sp) else null,
                                )
                            }
                        }
                        Box {
                            memorization?.let { ReaderHeaderMark(it, fit.mark, english, dark, onOpenMemorization) }
                        }
                        Box {
                            filter?.let {
                                val tint = it.colorHex?.let(::hexColor) ?: Tokens.progressFill.forMode(dark)
                                HeaderCapsule(
                                    onOpenQiraatPicker, tint, headerColorMix(paper, tint, 0.25f),
                                    Modifier.widthIn(max = 130.dp).testTag("qiraat-filter-chip"),
                                    "القراءات العشر: ${it.fullName}",
                                ) {
                                    BasicText(
                                        it.shortName,
                                        modifier = Modifier.padding(horizontal = if (tight) 6.dp else 12.dp, vertical = 7.dp),
                                        style = TextStyle(color = ink, fontSize = 12.sp, fontWeight = FontWeight.Bold),
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        autoSize = TextAutoSize.StepBased(9.6.sp, 12.sp, 0.2.sp),
                                    )
                                }
                            }
                        }
                        Box { ReaderKhatmaChip(khatmaPercent, fit.percent, english, ink, paper, onOpenStatistics) }
                        Box {
                            Box(
                                Modifier.size(width = 30.dp, height = Tokens.MIN_HIT_TARGET_DP.dp)
                                    .clickable(role = Role.Button, onClick = onToggleBookmark)
                                    .semantics { contentDescription = bookmarkLabel },
                                contentAlignment = Alignment.Center,
                            ) {
                                HeaderText(
                                    if (isBookmarked) "★" else "☆",
                                    if (isBookmarked) Tokens.favorite.forMode(dark) else ink.copy(alpha = 0.75f),
                                    18, modifier = Modifier.clearAndSetSemantics {},
                                )
                            }
                        }
                        Box { section?.let { ReaderSectionLabel(it, ink.copy(alpha = 0.75f), fit.stacked) } }
                    }
                }

                val pageItem = row[0].measure(itemConstraints)
                val mark = row[2].measure(itemConstraints)
                val ring = row[4].measure(itemConstraints)
                val bookmark = row[5].measure(itemConstraints)
                val sectionItem = row[6].measure(itemConstraints)
                val innerGaps = innerGap * (1 + (if (memorization != null) 1 else 0) + (if (filter != null) 1 else 0))
                val gaps = outerGap * (if (section != null) 3 else 2) + spacer * 2 + innerGaps
                val fixedWidth = pageItem.width + mark.width + ring.width + bookmark.width + sectionItem.width
                val filterBudget = if (tight) {
                    headerFilterBudget(
                        headerRemainingWidth(width, fixedWidth, gaps),
                        Tokens.MIN_HIT_TARGET_DP.dp.roundToPx(),
                    )
                } else Constraints.Infinity
                val filterItem = row[3].measure(itemConstraints.copy(maxWidth = filterBudget))
                val titleBudget = headerRemainingWidth(width, fixedWidth + filterItem.width, gaps)
                val titleItem = row[1].measure(itemConstraints.copy(maxWidth = if (tight) titleBudget else Constraints.Infinity))
                if (!tight && (fixedWidth + filterItem.width + gaps + titleItem.width > width)) continue
                val extraSpace = titleBudget - titleItem.width

                return@SubcomposeLayout layout(width, height) {
                    var x = 0
                    fun place(item: Placeable, after: Int = 0) {
                        item.placeRelative(x, (height - item.height) / 2)
                        x += item.width + after
                    }
                    place(pageItem, outerGap)
                    place(titleItem, outerGap + spacer + extraSpace / 2)
                    if (memorization != null) place(mark, innerGap)
                    if (filter != null) place(filterItem, innerGap)
                    place(ring, innerGap)
                    place(bookmark, outerGap + spacer + extraSpace - extraSpace / 2)
                    place(sectionItem)
                }
            }
            error("Missing compact reader header")
        }
    }
}

@Composable
private fun HeaderText(
    text: String,
    color: Color,
    size: Int,
    weight: FontWeight = FontWeight.Normal,
    modifier: Modifier = Modifier,
) {
    Text(text, modifier, color, fontSize = size.sp, fontWeight = weight, lineHeight = (size * 1.18f).sp,
        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun ReaderSectionLabel(section: ReaderHeaderSection, ink: Color, stacked: Boolean) {
    val modifier = Modifier.testTag("reading-section-text")
        .clearAndSetSemantics { contentDescription = section.description }
    if (stacked) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
            HeaderText(section.juz, ink, 13, FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                ReaderRubDisc(section.quarter, ink)
                HeaderText(section.hizb, ink, 13, FontWeight.SemiBold)
            }
        }
    } else {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            HeaderText(section.juz, ink, 13, FontWeight.SemiBold)
            ReaderRubDisc(section.quarter, ink)
            HeaderText(section.hizb, ink, 13, FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ReaderRubDisc(quarter: Int, ink: Color) {
    Canvas(Modifier.size(14.dp)) {
        val radius = (size.minDimension - 1.3.dp.toPx()) / 2
        val diameter = radius * 2
        drawCircle(ink, radius, style = Stroke(1.3.dp.toPx()))
        drawArc(ink, -90f, quarter.coerceIn(0, 4) * 90f, true,
            topLeft = center - Offset(radius, radius), size = Size(diameter, diameter))
    }
}

@Composable
private fun ReaderKhatmaChip(
    percent: Double,
    showsPercent: Boolean,
    english: Boolean,
    ink: Color,
    paper: Color,
    onClick: () -> Unit,
) {
    val fraction = (percent / 100).coerceIn(0.0, 1.0).toFloat()
    val wholePercent = percent.coerceIn(0.0, 100.0).toInt()
    val label = if (english) "$wholePercent%" else "${headerDigits(wholePercent)}٪"
    val tint = Color.hsv(129.6f * fraction, 0.88f, 0.80f)
    val fill = headerColorMix(paper, tint, 0.14f)
    HeaderCapsule(onClick, tint, fill, Modifier.testTag("khatma-progress"),
        if (english) "Khatma $label" else "ختمة $label") {
        Row(
            Modifier.height(40.dp).padding(horizontal = if (showsPercent) 10.dp else 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Canvas(Modifier.size(28.dp)) {
                val stroke = Stroke(4.dp.toPx(), cap = StrokeCap.Round)
                val radius = (size.minDimension - stroke.width) / 2
                drawCircle(tint.copy(alpha = 0.22f), radius, style = stroke)
                drawArc(tint, -90f, 360 * fraction.coerceAtLeast(0.015f), false,
                    topLeft = center - Offset(radius, radius), size = Size(radius * 2, radius * 2), style = stroke)
            }
            if (showsPercent) HeaderText(label, headerProgressInk(tint, fill, ink), 17, FontWeight.Bold)
        }
    }
}

private fun headerColorMix(base: Color, tint: Color, amount: Float): Color = Color(
    red = base.red + (tint.red - base.red) * amount,
    green = base.green + (tint.green - base.green) * amount,
    blue = base.blue + (tint.blue - base.blue) * amount,
)

private fun headerProgressInk(tint: Color, fill: Color, ink: Color): Color {
    var text = tint
    repeat(20) {
        val foreground = text.luminance()
        val background = fill.luminance()
        val ratio = (maxOf(foreground, background) + 0.05f) / (minOf(foreground, background) + 0.05f)
        if (ratio >= 4.5f) return text
        text = headerColorMix(text, ink, 0.08f)
    }
    return text
}

@Composable
private fun HeaderCapsule(
    onClick: () -> Unit,
    tint: Color,
    fill: Color,
    modifier: Modifier,
    description: String,
    content: @Composable () -> Unit,
) {
    Box(
        modifier.height(Tokens.MIN_HIT_TARGET_DP.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.background(fill, CircleShape).border(BorderStroke(1.dp, tint.copy(alpha = 0.55f)), CircleShape)
                .clearAndSetSemantics {},
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}

private fun TokenColor.forMode(dark: Boolean): Color = if (dark) this.dark else light

// The page-status mark uses the same light/dark palette as iOS MemorizationTheme.
private val markColors = mapOf(
    MemorizationStatus.MASTERED to TokenColor(Color(0.10f, 0.42f, 0.29f), Color(0.42f, 0.74f, 0.56f)),
    MemorizationStatus.MEMORIZED_WITH_ERRORS to TokenColor(Color(0.50f, 0.31f, 0.02f), Color(0.88f, 0.70f, 0.35f)),
    MemorizationStatus.NEEDS_MUSHAF to TokenColor(Color(0.33f, 0.41f, 0.48f), Color(0.62f, 0.69f, 0.76f)),
    MemorizationStatus.NOT_MEMORIZED to TokenColor(Color(0.36f, 0.36f, 0.36f), Color(0.62f, 0.62f, 0.62f)),
)

internal fun headerMarkColor(status: MemorizationStatus, dark: Boolean): Color =
    markColors.getValue(status).forMode(dark)

internal fun headerMarkShape(status: MemorizationStatus): String = when (status) {
    MemorizationStatus.MASTERED -> "✓✓"
    MemorizationStatus.MEMORIZED_WITH_ERRORS -> "!"
    MemorizationStatus.NEEDS_MUSHAF -> "◐"
    MemorizationStatus.NOT_MEMORIZED -> "○"
}

internal fun headerMarkLabel(status: MemorizationStatus, english: Boolean, short: Boolean = false): String = when {
    status == MemorizationStatus.MEMORIZED_WITH_ERRORS && short -> if (english) "With errors" else "مع أخطاء"
    english -> status.titleEn
    status == MemorizationStatus.MEMORIZED_WITH_ERRORS -> "محفوظ مع أخطاء"
    status == MemorizationStatus.NEEDS_MUSHAF -> "يحتاج المصحف"
    else -> status.titleAr
}

@Composable
private fun ReaderHeaderMark(
    progress: MemorizationPageProgress,
    form: HeaderMark,
    english: Boolean,
    dark: Boolean,
    onClick: () -> Unit,
) {
    val tint = headerMarkColor(progress.state, dark)
    val label = headerMarkLabel(progress.state, english, short = true)
    HeaderCapsule(onClick, tint, tint.copy(alpha = 0.12f), Modifier.testTag("memo-banner-mark-${progress.page}"),
        headerPageSummary(progress, english)) {
        Column(
            Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (form == HeaderMark.LABELED) 0.dp else 2.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                HeaderText(headerMarkShape(progress.state), tint, 15, FontWeight.Bold)
                if (form == HeaderMark.FULL) HeaderText(label, tint, 12, FontWeight.SemiBold)
            }
            if (form == HeaderMark.LABELED) {
                HeaderText(label, tint, 11, FontWeight.SemiBold)
            } else {
                HeaderMixBar(progress, dark, Modifier.width(if (form == HeaderMark.FULL) 64.dp else 36.dp).height(3.dp))
            }
        }
    }
}

@Composable
internal fun HeaderMixBar(progress: MemorizationPageProgress, dark: Boolean, modifier: Modifier) {
    Row(modifier.clip(CircleShape)) {
        for (status in MemorizationStatus.entries) {
            val fraction = progress.mix.fractions[status]?.toFloat() ?: 0f
            if (fraction > 0f) {
                Box(Modifier.weight(fraction).fillMaxHeight().background(headerMarkColor(status, dark)))
            }
        }
    }
}

internal fun headerPageSummary(progress: MemorizationPageProgress, english: Boolean): String {
    val mastered = progress.mix.masteredAyahs
    val count = progress.mix.ayahCount
    val state = headerMarkLabel(progress.state, english)
    return if (english) "Page ${progress.page}, $state, $mastered of $count ayat mastered"
    else "صفحة ${headerDigits(progress.page)}، $state، ${headerDigits(mastered)} من ${headerDigits(count)} آيات متقنة"
}
