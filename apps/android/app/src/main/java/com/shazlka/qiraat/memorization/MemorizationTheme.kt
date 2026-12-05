package com.shazlka.qiraat.memorization

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shazlka.qiraat.core.Surah
import com.shazlka.qiraat.ui.Tokens
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

// Look and wording of memorization, copied from the iOS `MemorizationTheme`.

internal fun memoShape(status: MemorizationStatus): String = when (status) {
    MemorizationStatus.MASTERED -> "✓✓"
    MemorizationStatus.MEMORIZED_WITH_ERRORS -> "!"
    MemorizationStatus.NEEDS_MUSHAF -> "◐"
    MemorizationStatus.NOT_MEMORIZED -> "○"
}

internal fun memoLabel(status: MemorizationStatus): String = when (status) {
    MemorizationStatus.MASTERED -> "متقن"
    MemorizationStatus.MEMORIZED_WITH_ERRORS -> "محفوظ مع أخطاء"
    MemorizationStatus.NEEDS_MUSHAF -> "يحتاج المصحف"
    MemorizationStatus.NOT_MEMORIZED -> "غير محفوظ"
}

internal fun memoStrengthLabel(strength: ReviewStrength?): String = when (strength) {
    ReviewStrength.STRONG -> "قوي"
    ReviewStrength.GOOD -> "جيد"
    ReviewStrength.NEEDS_REVIEW -> "يحتاج مراجعة"
    ReviewStrength.WEAK -> "ضعيف"
    ReviewStrength.NOT_REVIEWED, null -> "لم تتم المراجعة"
}

/** Arabic-Indic digits with thousands separators, as iOS. */
internal fun memoNumber(value: Int): String = memoArabic(String.format(Locale.US, "%,d", value))

/** One decimal for page-equivalents. */
internal fun memoDecimal(value: Double): String = memoArabic(String.format(Locale.US, "%.1f", value))

private fun memoArabic(text: String): String = text.map { ch ->
    when (ch) {
        in '0'..'9' -> (ch - '0' + 0x0660).toChar()
        ',' -> '٬'
        '.' -> '٫'
        else -> ch
    }
}.joinToString("")

internal fun memoDate(instant: Instant): String = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    .withLocale(Locale("ar")).withZone(ZoneId.systemDefault()).format(instant)

internal fun surahNames(surahs: List<Surah>): Map<Int, String> = surahs.associate { it.number to it.name }

internal fun memoSelectionLabel(selection: MemorizationSelection, names: Map<Int, String>): String {
    fun name(surah: Int) = names[surah] ?: memoNumber(surah)
    return when (selection) {
        is MemorizationSelection.Surah -> "سورة ${name(selection.number)}"
        is MemorizationSelection.AyahRange ->
            "${name(selection.surah)} ${memoNumber(minOf(selection.from, selection.to))}–${memoNumber(maxOf(selection.from, selection.to))}"
        is MemorizationSelection.PageRange ->
            if (selection.pages.first == selection.pages.last) "صفحة ${memoNumber(selection.pages.first)}"
            else "صفحات ${memoNumber(selection.pages.first)}–${memoNumber(selection.pages.last)}"
        is MemorizationSelection.Juz -> "الجزء ${memoNumber(selection.number)}"
        is MemorizationSelection.Span ->
            "${name(selection.from.surah)} ${memoNumber(selection.from.ayah)} → ${name(selection.to.surah)} ${memoNumber(selection.to.ayah)}"
        is MemorizationSelection.Ayat -> "آيات محددة"
    }
}

internal fun memoMilestone(milestone: Milestone, names: Map<Int, String>): String = when (milestone) {
    is Milestone.SurahCompleted -> "أتممت حفظ سورة ${names[milestone.surah] ?: memoNumber(milestone.surah)}"
    is Milestone.JuzCompleted -> "أتممت حفظ الجزء ${memoNumber(milestone.juz)}"
    is Milestone.Percent -> "أتممت ${memoNumber(milestone.percent)}٪ من القرآن"
    Milestone.QuranCompleted -> "أتممت حفظ القرآن الكريم"
}

@Composable
internal fun memoIsDark(): Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f

internal fun memoColor(status: MemorizationStatus, dark: Boolean): Color = when (status) {
    MemorizationStatus.MASTERED -> if (dark) Color(0xFF6BBD8F) else Color(0xFF1A6B4A)
    MemorizationStatus.MEMORIZED_WITH_ERRORS -> if (dark) Color(0xFFE0B359) else Color(0xFF804F05)
    MemorizationStatus.NEEDS_MUSHAF -> if (dark) Color(0xFF9EB0C2) else Color(0xFF54697A)
    MemorizationStatus.NOT_MEMORIZED -> if (dark) Color(0xFF9E9E9E) else Color(0xFF5C5C5C)
}

@Composable
internal fun memoColor(status: MemorizationStatus): Color = memoColor(status, memoIsDark())

@Composable
internal fun memoCaution(): Color = if (memoIsDark()) Tokens.caution.dark else Tokens.caution.light

@Composable
internal fun memoInfo(): Color = if (memoIsDark()) Tokens.info.dark else Tokens.info.light

@Composable
internal fun MemoCard(title: String?, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier, shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .06f)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (title != null) Text(title, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
    }
}

@Composable
internal fun MemoValueRow(label: String, value: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 14.sp, maxLines = 2)
        Spacer(Modifier.width(8.dp))
        Text(value, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun MemoActionRow(label: String, value: String, action: () -> Unit) {
    MemoValueRow(label, value, Modifier.heightIn(min = 44.dp).clickable(onClick = action))
}

@Composable
internal fun MemoStatusRow(status: MemorizationStatus, value: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(memoShape(status), color = memoColor(status), modifier = Modifier.width(32.dp), fontWeight = FontWeight.Bold)
        Text(memoLabel(status), Modifier.weight(1f), fontSize = 14.sp)
        Text(value, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A bar split by status share, ordered mastered to not memorized. */
@Composable
internal fun MemoMixBar(shares: Map<MemorizationStatus, Double>, height: Int, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(height.dp).clip(CircleShape)) {
        val total = shares.values.sum()
        MemorizationStatus.entries.forEach { status ->
            val share = if (total > 0) ((shares[status] ?: 0.0) / total).toFloat() else 0f
            if (share > 0f) {
                val alpha = if (status == MemorizationStatus.NOT_MEMORIZED) .35f else .9f
                Box(Modifier.weight(share).fillMaxHeight().background(memoColor(status).copy(alpha = alpha)))
            }
        }
    }
}

internal fun Map<MemorizationStatus, Int>.asShares(): Map<MemorizationStatus, Double> = mapValues { it.value.toDouble() }

@Composable
internal fun MemoScaffold(title: String, onBack: () -> Unit, backTitle: String = "رجوع", content: @Composable (PaddingValues) -> Unit) {
    Scaffold(
        topBar = {
            Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text(backTitle) }
                Text(title, Modifier.weight(1f), textAlign = TextAlign.Center, fontWeight = FontWeight.Bold, maxLines = 1)
                Spacer(Modifier.width(64.dp))
            }
        },
        content = content,
    )
}
