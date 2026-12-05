package com.shazlka.qiraat.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shazlka.qiraat.core.MushafPage
import com.shazlka.qiraat.core.QiraatFilter
import com.shazlka.qiraat.memorization.MemorizationPageProgress
import com.shazlka.qiraat.memorization.MemorizationStatus
import com.shazlka.qiraat.reading.ArabicDigits

@Composable
internal fun ReaderHeader(
    page: MushafPage?,
    pageNumber: Int,
    khatmaPercent: Double,
    qiraatEnabled: Boolean,
    qiraatFilter: QiraatFilter,
    filterName: String,
    filterColor: Color,
    isBookmarked: Boolean,
    memorizationProgress: MemorizationPageProgress?,
    onToggleBookmark: () -> Unit,
    onOpenIndex: () -> Unit,
    onOpenStatistics: () -> Unit,
    onOpenQiraatPicker: () -> Unit,
    onOpenMemorization: () -> Unit,
    onTapHeader: () -> Unit,
) {
    val sourceDensity = LocalDensity.current
    val title = page?.metadata?.surahNames?.joinToString(" · ") ?: "قراءات"
    BoxWithConstraints(Modifier.fillMaxWidth().height(52.dp)) {
        val variant = readerHeaderVariant(
            widthDp = maxWidth.value,
            fontScale = sourceDensity.fontScale,
            surahTitleLength = title.length,
            hasMemorizationMark = memorizationProgress != null,
            hasQiraatFilter = qiraatEnabled && qiraatFilter != QiraatFilter.All,
        )
        val cappedScale = cappedReaderFontScale(sourceDensity.fontScale, variant.usesLargeTextCap)
        CompositionLocalProvider(
            LocalDensity provides Density(sourceDensity.density, cappedScale),
        ) {
            ReaderHeaderRow(
                variant = variant,
                page = page,
                pageNumber = pageNumber,
                title = title,
                khatmaPercent = khatmaPercent,
                qiraatEnabled = qiraatEnabled,
                qiraatFilter = qiraatFilter,
                filterName = filterName,
                filterColor = filterColor,
                isBookmarked = isBookmarked,
                memorizationProgress = memorizationProgress,
                onToggleBookmark = onToggleBookmark,
                onOpenIndex = onOpenIndex,
                onOpenStatistics = onOpenStatistics,
                onOpenQiraatPicker = onOpenQiraatPicker,
                onOpenMemorization = onOpenMemorization,
                onTapHeader = onTapHeader,
            )
        }
    }
}

private const val LONG_TITLE_LENGTH = 14

@Composable
private fun ReaderHeaderRow(
    variant: ReaderHeaderVariant,
    page: MushafPage?,
    pageNumber: Int,
    title: String,
    khatmaPercent: Double,
    qiraatEnabled: Boolean,
    qiraatFilter: QiraatFilter,
    filterName: String,
    filterColor: Color,
    isBookmarked: Boolean,
    memorizationProgress: MemorizationPageProgress?,
    onToggleBookmark: () -> Unit,
    onOpenIndex: () -> Unit,
    onOpenStatistics: () -> Unit,
    onOpenQiraatPicker: () -> Unit,
    onOpenMemorization: () -> Unit,
    onTapHeader: () -> Unit,
) {
    val tight = variant.tight
    Row(
        modifier = Modifier.fillMaxSize().clickable(onClick = onTapHeader)
            .padding(horizontal = if (tight) 8.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (tight) 5.dp else 8.dp),
    ) {
        Text(
            text = ArabicDigits.formatWhole(pageNumber.toLong()),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        val titleStyle = TextStyle(
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
        )
        val titleModifier = Modifier.weight(1f).clickable(onClick = onOpenIndex)
        // On narrow rows a long title wraps instead of shrinking until it cannot be read.
        if (variant.memorizationForm == MemorizationMarkForm.MINIMAL && title.length > LONG_TITLE_LENGTH) {
            Text(title, titleModifier, style = titleStyle.copy(fontSize = 12.sp, lineHeight = 17.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        } else {
            ShrinkToFitText(text = title, modifier = titleModifier, style = titleStyle)
        }

        memorizationProgress?.let {
            MemorizationMark(it, variant.memorizationForm, onOpenMemorization)
        }
        if (qiraatEnabled && qiraatFilter != QiraatFilter.All) {
            QiraatFilterChip(
                name = filterName.removePrefix("الإمام ").removePrefix("الراوي "),
                color = filterColor,
                tight = tight,
                onClick = onOpenQiraatPicker,
            )
        }
        KhatmaChip(khatmaPercent, variant.showsKhatmaPercent, onOpenStatistics)

        page?.metadata?.let { metadata ->
            ReaderSection(
                juz = metadata.juz,
                hizb = metadata.hizb,
                quarter = metadata.rubInHizb,
                stacked = variant.stacksSection,
            )
        }
        IconButton(onClick = onToggleBookmark, modifier = Modifier.size(if (tight) 28.dp else 32.dp)) {
            Text(
                text = if (isBookmarked) "★" else "☆",
                fontSize = 18.sp,
                color = if (isBookmarked) Color(0xFFD69C00) else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ReaderSection(juz: Int, hizb: Int, quarter: Int, stacked: Boolean) {
    val color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
    val juzText = "الجزء ${ArabicDigits.formatWhole(juz.toLong())}"
    val hizbText = "الحزب ${ArabicDigits.formatWhole(hizb.toLong())}"
    if (stacked) {
        Column(horizontalAlignment = Alignment.Start, verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(juzText, color = color, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                RubDisc(quarter = quarter, tint = color, diameter = 14.dp)
                Text(hizbText, color = color, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(juzText, color = color, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            RubDisc(quarter = quarter, tint = color, diameter = 14.dp)
            Text(hizbText, color = color, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
private fun MemorizationMark(
    progress: MemorizationPageProgress,
    form: MemorizationMarkForm,
    onClick: () -> Unit,
) {
    val color = memorizationColor(progress.state)
    Surface(
        onClick = onClick,
        modifier = Modifier.heightIn(min = 44.dp),
        shape = RoundedCornerShape(22.dp),
        color = color.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.55f)),
    ) {
        when (form) {
            MemorizationMarkForm.FULL -> Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(memorizationShape(progress.state), color = color, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(memorizationShortLabel(progress.state), color = color, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                }
                MemorizationMixBar(progress, 64.dp)
            }
            MemorizationMarkForm.LABELED -> Column(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(memorizationShape(progress.state), color = color, fontWeight = FontWeight.Bold, fontSize = 13.sp, lineHeight = 15.sp)
                Text(memorizationShortLabel(progress.state), color = color, fontWeight = FontWeight.SemiBold, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 1)
            }
            MemorizationMarkForm.MINIMAL -> Column(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(memorizationShape(progress.state), color = color, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                MemorizationMixBar(progress, 36.dp)
            }
        }
    }
}

@Composable
private fun MemorizationMixBar(progress: MemorizationPageProgress, width: Dp) {
    Row(Modifier.width(width).height(3.dp)) {
        MemorizationStatus.entries.forEach { status ->
            val fraction = (progress.mix.fractions[status] ?: 0.0).coerceAtLeast(0.0).toFloat()
            if (fraction > 0f) Surface(Modifier.weight(fraction), color = memorizationColor(status)) {}
        }
    }
}

@Composable
private fun QiraatFilterChip(name: String, color: Color, tight: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.heightIn(min = 44.dp).widthIn(max = if (tight) 72.dp else 130.dp),
        shape = RoundedCornerShape(22.dp),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.55f)),
    ) {
        ShrinkToFitText(
            text = name,
            modifier = Modifier.padding(horizontal = if (tight) 7.dp else 12.dp, vertical = 7.dp),
            style = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 12.sp, fontWeight = FontWeight.Bold),
        )
    }
}

@Composable
private fun KhatmaChip(percent: Double, showsPercent: Boolean, onClick: () -> Unit) {
    val fraction = (percent / 100.0).coerceIn(0.0, 1.0)
    val tint = progressColor(fraction)
    Surface(
        onClick = onClick,
        modifier = Modifier.heightIn(min = 44.dp),
        shape = RoundedCornerShape(22.dp),
        color = tint.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.55f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = if (showsPercent) 10.dp else 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            KhatmaRing(fraction, tint)
            if (showsPercent) {
                Text(
                    text = "${ArabicDigits.formatWhole((fraction * 100).toInt().toLong())}٪",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun RubDisc(quarter: Int, tint: Color, diameter: Dp) {
    Canvas(Modifier.size(diameter)) {
        val strokeWidth = 1.3.dp.toPx()
        val radius = (size.minDimension - strokeWidth) / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        drawCircle(tint, radius, center, style = Stroke(strokeWidth))
        drawArc(
            color = tint,
            startAngle = -90f,
            sweepAngle = rubSweepAngle(quarter),
            useCenter = true,
            topLeft = Offset(center.x - radius, center.y - radius),
            size = Size(radius * 2f, radius * 2f),
        )
    }
}

@Composable
private fun KhatmaRing(fraction: Double, tint: Color) {
    Canvas(Modifier.size(28.dp)) {
        val strokeWidth = 4.dp.toPx()
        val radius = (size.minDimension - strokeWidth) / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        drawCircle(tint.copy(alpha = 0.22f), radius, center, style = Stroke(strokeWidth))
        drawArc(
            color = tint,
            startAngle = -90f,
            sweepAngle = khatmaSweepAngle(fraction),
            useCenter = false,
            topLeft = Offset(center.x - radius, center.y - radius),
            size = Size(radius * 2f, radius * 2f),
            style = Stroke(strokeWidth, cap = StrokeCap.Round),
        )
    }
}

@Composable
private fun ShrinkToFitText(text: String, modifier: Modifier = Modifier, style: TextStyle) {
    Layout(modifier = modifier, content = { Text(text, style = style, maxLines = 1, softWrap = false) }) { measurables, constraints ->
        val placeable = measurables.single().measure(constraints.copy(minWidth = 0, maxWidth = Int.MAX_VALUE))
        val width = constraints.maxWidth.coerceAtLeast(constraints.minWidth)
        val height = placeable.height.coerceIn(constraints.minHeight, constraints.maxHeight)
        val scale = minOf(1f, width.toFloat() / placeable.width.coerceAtLeast(1), height.toFloat() / placeable.height.coerceAtLeast(1))
        layout(width, height) {
            placeable.placeWithLayer(0, (height - placeable.height) / 2) {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0.5f)
            }
        }
    }
}

internal fun progressHue(fraction: Double): Float = 129.6f * fraction.coerceIn(0.0, 1.0).toFloat()

internal fun progressColor(fraction: Double): Color = Color.hsv(progressHue(fraction), 0.88f, 0.80f)

private fun memorizationShape(status: MemorizationStatus): String = when (status) {
    MemorizationStatus.MASTERED -> "✓✓"
    MemorizationStatus.MEMORIZED_WITH_ERRORS -> "!"
    MemorizationStatus.NEEDS_MUSHAF -> "◐"
    MemorizationStatus.NOT_MEMORIZED -> "○"
}

private fun memorizationShortLabel(status: MemorizationStatus): String = when (status) {
    MemorizationStatus.MEMORIZED_WITH_ERRORS -> "مع أخطاء"
    else -> status.titleAr
}

@Composable
private fun memorizationColor(status: MemorizationStatus): Color {
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    return when (status) {
        MemorizationStatus.MASTERED -> if (dark) Color(0xFF6BBD8F) else Color(0xFF1A6B4A)
        MemorizationStatus.MEMORIZED_WITH_ERRORS -> if (dark) Color(0xFFE0B259) else Color(0xFF804F05)
        MemorizationStatus.NEEDS_MUSHAF -> if (dark) Color(0xFF9EB0C2) else Color(0xFF54697A)
        MemorizationStatus.NOT_MEMORIZED -> if (dark) Color(0xFF9E9E9E) else Color(0xFF5C5C5C)
    }
}
