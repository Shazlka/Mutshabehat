package com.shazlka.qiraat.mutshabehat

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.shazlka.qiraat.ui.Tokens
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shazlka.qiraat.reader.rememberUthmanicFont
import com.shazlka.qiraat.settings.AppLanguage

internal enum class PartLine { NONE, SOLID, DASHED, DOTTED }

internal data class PartVisualStyle(
    val title: String,
    val light: Color,
    val dark: Color,
    val lightBackground: Color,
    val line: PartLine,
    val spokenKindAr: String? = null,
    val spokenKindEn: String? = null,
) {
    fun foreground(isDark: Boolean) = if (isDark) dark else light
    /** Dark mode tints the light-mode ink at 35%, as iOS `MutshabehatPartStyle.background`. */
    fun background(isDark: Boolean) = if (isDark) light.copy(alpha = 0.35f) else lightBackground
    /** Spoken kind for TalkBack, matching iOS `MutshabehatPartStyle.spokenKind`; null for shared/blank. */
    fun spokenKind(language: AppLanguage = AppLanguage.ARABIC): String? =
        if (language == AppLanguage.ENGLISH) spokenKindEn else spokenKindAr
}

private val shared = PartVisualStyle("مشترك", Color(0xFF1D6835), Color(0xFF4ADE80), Color(0xFFE0FAE4), PartLine.NONE)
private val difference = PartVisualStyle("اختلاف", Color(0xFF8A6000), Color(0xFFFACC15), Color(0xFFFFF0C5), PartLine.SOLID, "اختلاف", "difference")
private val difference2 = PartVisualStyle("اختلاف ٢", Color(0xFF6549A3), Color(0xFFC084FC), Color(0xFFF3EDFF), PartLine.SOLID, "اختلاف ٢", "difference 2")
private val difference3 = PartVisualStyle("اختلاف ٣", Color(0xFF157171), Color(0xFF2DD4BF), Color(0xFFDCF9F8), PartLine.SOLID, "اختلاف ٣", "difference 3")
private val addition = PartVisualStyle("زيادة", Color(0xFF0C60A3), Color(0xFF60A5FA), Color(0xFFDEF5FF), PartLine.DASHED, "زيادة", "addition")
private val unique = PartVisualStyle("فريد", Color(0xFFAB413E), Color(0xFFF87171), Color(0xFFFFE8E4), PartLine.DOTTED, "فريد", "unique")
private val blank = PartVisualStyle("فراغ", Color(0xFF173485), Color(0xFF93C5FD), Color(0xFFD8E8FF), PartLine.NONE)

internal val partVisualStyles = mapOf(
    "shared" to shared, "diff" to difference, "difference" to difference,
    "diff2" to difference2, "difference2" to difference2, "diff3" to difference3, "difference3" to difference3,
    "addition" to addition, "added" to addition, "unique" to unique, "removed" to unique, "blank" to blank,
)

internal fun safeGroupColor(hex: String): Color = Color(
    runCatching { AndroidColor.parseColor(hex) }.getOrDefault(AndroidColor.GRAY),
)

@Composable
internal fun isDarkSurface(): Boolean = MaterialTheme.colorScheme.surface.luminance() < 0.5f

/** The colour a group is drawn in: its own (or the stable magazine colour), adjusted to stay readable. */
@Composable
internal fun groupAccent(group: PersonalGroup): Color {
    val dark = isDarkSurface()
    val argb = safeGroupColor(magazineColorHex(group.id, group.color)).toArgb()
    return Color(readableArgb(argb, MaterialTheme.colorScheme.surface.toArgb(), dark))
}

@Composable
internal fun favoriteColor(): Color = if (isDarkSurface()) Tokens.favorite.dark else Tokens.favorite.light

private fun lineEffect(line: PartLine, unit: Float): PathEffect? = when (line) {
    PartLine.DASHED -> PathEffect.dashPathEffect(floatArrayOf(5 * unit, 3 * unit))
    PartLine.DOTTED -> PathEffect.dashPathEffect(floatArrayOf(1.5f * unit, 2.5f * unit))
    else -> null
}

@Composable
internal fun MutshabehatColorLegend(modifier: Modifier = Modifier) {
    val keys = listOf("shared", "diff", "diff2", "diff3", "addition", "unique")
    val dark = isDarkSurface()
    Row(
        modifier
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("الألوان:", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
        keys.forEach { key ->
            val style = partVisualStyles.getValue(key)
            val ink = style.foreground(dark)
            Text(
                style.title,
                color = ink,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .background(style.background(dark), RoundedCornerShape(5.dp))
                    .padding(horizontal = 7.dp, vertical = 3.dp)
                    .drawBehind {
                        if (style.line != PartLine.NONE) {
                            drawLine(ink, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx(), pathEffect = lineEffect(style.line, 1.dp.toPx()))
                        }
                    },
            )
        }
    }
}

/**
 * The spoken form of a diff, matching iOS `ArabicDiffAccessibility`: each differing part is followed by its kind
 * (`"…، اختلاف"` / `"…, difference"`), while shared, normal and blank parts are read as plain text.
 */
internal object ArabicDiffAccessibility {
    fun label(parts: List<PersonalPart>, language: AppLanguage = AppLanguage.ARABIC): String =
        parts.sortedBy(PersonalPart::sortOrder).mapNotNull { part ->
            val text = part.text.trim()
            if (text.isEmpty()) return@mapNotNull null
            val kind = partVisualStyles[part.type]?.spokenKind(language) ?: return@mapNotNull text
            if (language == AppLanguage.ENGLISH) "$text, $kind" else "$text، $kind"
        }.joinToString(" ")
}

/** Ayah text in the reader's Uthmanic font, coloured by part kind with the iOS non-colour underlines and TalkBack diff label. */
@Composable
internal fun ColoredVerseText(
    parts: List<PersonalPart>,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    language: AppLanguage = AppLanguage.ARABIC,
) {
    val uthmanicFont = rememberUthmanicFont()
    val onSurface = MaterialTheme.colorScheme.onSurface
    val dark = isDarkSurface()
    val sortedParts = parts.sortedBy(PersonalPart::sortOrder)
    val spokenLabel = remember(sortedParts, language) { ArabicDiffAccessibility.label(sortedParts, language) }
    val underlines = mutableListOf<Triple<IntRange, Color, PartLine>>()
    val text = buildAnnotatedString {
        sortedParts.forEachIndexed { index, part ->
            val style = partVisualStyles[part.type]
            val start = length
            pushStyle(SpanStyle(color = style?.foreground(dark) ?: onSurface, background = style?.background(dark) ?: Color.Transparent))
            append(part.text)
            pop()
            if (style != null && style.line != PartLine.NONE && length > start) {
                underlines += Triple(start until length, style.foreground(dark), style.line)
            }
            val next = sortedParts.getOrNull(index + 1)
            if (next != null && !part.text.endsWith(" ") && !next.text.startsWith(" ")) append(" ")
        }
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        // Clear the child Text's raw semantics so TalkBack reads the diff-annotated label once without duplicating the plain ayah.
        Box(
            modifier = modifier.clearAndSetSemantics {
                contentDescription = spokenLabel
            },
        ) {
            Text(
                text = text,
                modifier = Modifier.drawBehind {
                    val result = layout ?: return@drawBehind
                    underlines.forEach { (range, color, line) -> drawUnderline(result, range, color, line) }
                },
                fontFamily = uthmanicFont,
                fontSize = 23.sp,
                lineHeight = 36.sp,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { layout = it },
            )
        }
    }
}

private fun DrawScope.drawUnderline(layout: TextLayoutResult, range: IntRange, color: Color, line: PartLine) {
    val length = layout.layoutInput.text.length
    for (row in 0 until layout.lineCount) {
        val first = maxOf(range.first, layout.getLineStart(row))
        val end = minOf(range.last + 1, layout.getLineEnd(row, visibleEnd = true), length)
        if (first >= end) continue
        var left = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        for (offset in first until end) {
            val box = layout.getBoundingBox(offset)
            left = minOf(left, box.left)
            right = maxOf(right, box.right)
        }
        val y = layout.getLineBottom(row) - 2.dp.toPx()
        drawLine(color, Offset(left, y), Offset(right, y), 1.dp.toPx(), pathEffect = lineEffect(line, 1.dp.toPx()))
    }
}
