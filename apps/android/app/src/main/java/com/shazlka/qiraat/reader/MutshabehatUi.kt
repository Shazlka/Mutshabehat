package com.shazlka.qiraat.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shazlka.qiraat.mutshabehat.*
import com.shazlka.qiraat.search.advancedSurahMetadata
import com.shazlka.qiraat.ui.TokenColor
import com.shazlka.qiraat.ui.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

/** The iOS system colours the Mutashabihat screens are drawn in; semantic colours come from [Tokens]. */
private class MutPalette(val dark: Boolean) {
    private fun pick(light: Long, darkValue: Long) = Color(if (dark) darkValue else light)
    val background = pick(0xFFFFFFFF, 0xFF000000)
    val secondaryBackground = pick(0xFFF2F2F7, 0xFF1C1C1E)
    val groupedBackground = pick(0xFFF2F2F7, 0xFF000000)
    val card = pick(0xFFFFFFFF, 0xFF1C1C1E)
    val label = pick(0xFF000000, 0xFFFFFFFF)
    val secondaryLabel = pick(0x993C3C43, 0x99EBEBF5)
    val fill = pick(0x1F767680, 0x3D767680)
    val separator = pick(0x4A3C3C43, 0x99545458)
    val accent = pick(0xFF007AFF, 0xFF0A84FF)
    fun token(color: TokenColor) = if (dark) color.dark else color.light
    fun group(group: PersonalGroup) = rgb(readableRgb(magazineBaseColor(group.id, group.color), dark))
    fun ink(style: PartStyle) = rgb(if (dark) style.darkInk else style.lightInk)
    fun partFill(style: PartStyle) = if (dark) rgb(style.darkFill).copy(alpha = 0.35f) else rgb(style.lightFill)
}

private fun rgb(value: Int) = Color(0xFF000000.toInt() or value)

@Composable private fun mutPalette(): MutPalette {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return remember(dark) { MutPalette(dark) }
}

@Composable
fun MutshabehatLibraryScreen(model: ReaderViewModel, onClose: () -> Unit, onOpenAyah: (Int, Set<String>) -> Unit) {
    val scope = rememberCoroutineScope()
    val palette = mutPalette()
    var groups by remember { mutableStateOf<List<PersonalGroup>?>(null) }
    var surahs by remember { mutableStateOf(emptyList<String>()) }
    var query by remember { mutableStateOf("") }
    var surah by remember { mutableStateOf("") }
    var favoritesOnly by remember { mutableStateOf(false) }
    var magazine by remember { mutableStateOf(true) }
    var selected by remember { mutableStateOf<PersonalGroup?>(null) }
    var editing by remember { mutableStateOf<PersonalGroup?>(null) }
    var creating by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    LaunchedEffect(query, surah, revision) { groups = withContext(Dispatchers.IO) { model.mutshabehatStore.groups(query, surah) } }
    LaunchedEffect(revision) {
        surahs = withContext(Dispatchers.IO) { model.mutshabehatStore.surahNames() }
        selected?.id?.let { id -> selected = withContext(Dispatchers.IO) { model.mutshabehatStore.group(id) } }
    }
    fun toggleFavorite(group: PersonalGroup) {
        scope.launch { withContext(Dispatchers.IO) { model.mutshabehatStore.toggleFavorite(group.id) }; revision++ }
    }

    if (editing != null || creating) {
        GroupEditorScreen(model, editing, onCancel = { editing = null; creating = false }, onSaved = { editing = null; creating = false; revision++ }, onDeleted = { editing = null; selected = null; revision++ })
        return
    }
    selected?.let { group ->
        BackHandler { selected = null }
        GroupDetailScreen(model, group, palette, onBack = { selected = null }, onEdit = { editing = group }, onToggleFavorite = { toggleFavorite(group) }, onOpenAyah = onOpenAyah)
        return
    }

    Column(Modifier.fillMaxSize().background(palette.background)) {
        TopBar("المتشابهات", palette, leading = { Pill("إغلاق", palette, Modifier.testTag("close-mutshabehat-button"), onClick = onClose) }) {
            Pill("إضافة", palette, Modifier.testTag("add-mutshabehat-group-button"), Icons.Filled.Add) { creating = true }
        }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SearchField(query, { query = it }, palette, Modifier.weight(1f))
            SurahMenu(surah, surahs, palette) { surah = it }
            Box(
                Modifier.size(Tokens.MIN_HIT_TARGET_DP.dp).clip(RoundedCornerShape(10.dp)).background(palette.secondaryBackground)
                    .clickable { favoritesOnly = !favoritesOnly }
                    .semantics { contentDescription = "المفضلة فقط"; this.selected = favoritesOnly },
                contentAlignment = Alignment.Center,
            ) { Icon(if (favoritesOnly) Icons.Filled.Star else Icons.Outlined.StarOutline, null, tint = if (favoritesOnly) palette.token(Tokens.favorite) else palette.secondaryLabel) }
        }
        HorizontalDivider(thickness = 0.5.dp, color = palette.separator)
        ColorLegend(palette)

        val loaded = groups ?: return@Column
        val filtered = visibleGroups(loaded, favoritesOnly)
        if (filtered.isEmpty()) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(Icons.Filled.FindInPage, null, Modifier.size(40.dp), tint = palette.secondaryLabel)
                Spacer(Modifier.height(12.dp))
                Text("لا توجد مجموعات تطابق البحث", color = palette.secondaryLabel)
            }
        } else LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item(key = "header") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("${filtered.size} مجموعة في عرض ${if (magazine) "المجلة" else "القائمة"}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.secondaryLabel)
                    Spacer(Modifier.weight(1f))
                    // Android also offers a plain list: the iOS «عرض مجلّاتي» capsule switches between the two.
                    Row(Modifier.clip(CircleShape).background(palette.accent.copy(alpha = 0.12f)).clickable { magazine = !magazine }.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (magazine) Icons.AutoMirrored.Filled.MenuBook else Icons.Filled.ViewAgenda, null, Modifier.size(13.dp), tint = palette.accent)
                        Spacer(Modifier.width(4.dp))
                        Text(if (magazine) "عرض مجلّاتي" else "عرض قائمة", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = palette.accent)
                    }
                }
            }
            val card: @Composable (PersonalGroup, CardSize, Modifier) -> Unit = { group, size, modifier ->
                GroupCard(group, size, palette, modifier, onOpen = { selected = group }, onEdit = { editing = group }, onToggleFavorite = { toggleFavorite(group) })
            }
            if (magazine) items(magazineBlocks(filtered), key = { block -> when (block) { is MagazineBlock.Hero -> block.item.id; is MagazineBlock.Pair -> block.first.id } }) { block ->
                when (block) {
                    is MagazineBlock.Hero -> card(block.item, CardSize.HERO, Modifier.fillMaxWidth())
                    is MagazineBlock.Pair -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                        card(block.first, CardSize.TALL, Modifier.weight(1f)); card(block.second, CardSize.TALL, Modifier.weight(1f))
                    }
                }
            } else items(filtered, key = { it.id }) { group -> card(group, CardSize.COMPACT, Modifier.fillMaxWidth()) }
        }
    }
}

@Composable private fun TopBar(title: String, palette: MutPalette, leading: @Composable () -> Unit, trailing: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        leading()
        Text(title, Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = palette.label, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing()
    }
}

@Composable private fun Pill(text: String?, palette: MutPalette, modifier: Modifier = Modifier, icon: ImageVector? = null, description: String? = null, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = modifier.heightIn(min = Tokens.MIN_HIT_TARGET_DP.dp).widthIn(min = Tokens.MIN_HIT_TARGET_DP.dp), shape = CircleShape, color = palette.card, border = BorderStroke(0.5.dp, palette.separator), shadowElevation = 1.dp) {
        Row(Modifier.padding(horizontal = if (text == null) 10.dp else 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            icon?.let { Icon(it, description, Modifier.size(20.dp), tint = palette.label) }
            if (icon != null && text != null) Spacer(Modifier.width(4.dp))
            text?.let { Text(it, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = palette.label) }
        }
    }
}

@Composable private fun SearchField(query: String, onChange: (String) -> Unit, palette: MutPalette, modifier: Modifier) {
    Row(modifier.heightIn(min = Tokens.MIN_HIT_TARGET_DP.dp).clip(RoundedCornerShape(10.dp)).background(palette.secondaryBackground).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Search, null, Modifier.size(20.dp), tint = palette.secondaryLabel)
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            query, onChange, Modifier.weight(1f), singleLine = true,
            textStyle = TextStyle(fontSize = 17.sp, color = palette.label, textDirection = TextDirection.Rtl),
            decorationBox = { field ->
                if (query.isEmpty()) Text("بحث في المجموعات أو الآيات...", fontSize = 17.sp, color = palette.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                field()
            },
        )
        if (query.isNotEmpty()) Icon(Icons.Filled.Cancel, "مسح البحث", Modifier.size(20.dp).clickable { onChange("") }, tint = palette.secondaryLabel)
    }
}

@Composable private fun SurahMenu(selected: String, surahs: List<String>, palette: MutPalette, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.heightIn(min = Tokens.MIN_HIT_TARGET_DP.dp).clip(RoundedCornerShape(10.dp)).background(palette.secondaryBackground).clickable { open = true }.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(selected.ifEmpty { "السورة" }, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = palette.accent, maxLines = 1)
            Spacer(Modifier.width(4.dp))
            Icon(Icons.Filled.KeyboardArrowDown, null, Modifier.size(16.dp), tint = palette.accent)
        }
        DropdownMenu(open, { open = false }, Modifier.heightIn(max = 420.dp)) {
            (listOf("") + surahs).forEach { name ->
                DropdownMenuItem(text = { Text(name.ifEmpty { "كل السور" }) }, onClick = { onSelect(name); open = false })
            }
        }
    }
}

@Composable private fun ColorLegend(palette: MutPalette) {
    Row(Modifier.fillMaxWidth().background(palette.secondaryBackground.copy(alpha = 0.55f)).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("الألوان:", Modifier.padding(start = 4.dp), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = palette.secondaryLabel)
        PartStyle.legend.forEach { style ->
            var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
            Box(Modifier.clip(RoundedCornerShape(5.dp)).background(palette.partFill(style)).padding(horizontal = 7.dp, vertical = 3.dp)) {
                Text(
                    style.title, Modifier.partUnderlines({ layout }, listOf(DiffRun(0, style.title.length, style)), palette, 2.dp),
                    fontSize = 11.sp, fontWeight = FontWeight.Bold, color = palette.ink(style), onTextLayout = { layout = it },
                )
            }
        }
    }
}

/** The non-colour cue under a differing part: solid, dashed (addition) or dotted (unique), line by line. */
private fun Modifier.partUnderlines(layout: () -> TextLayoutResult?, runs: List<DiffRun>, palette: MutPalette, below: Dp) = drawWithContent {
    drawContent()
    val result = layout() ?: return@drawWithContent
    val width = 1.dp.toPx()
    runs.filter { it.style.underline != PartUnderline.NONE }.forEach { run ->
        for (line in 0 until result.lineCount) {
            val start = max(run.start, result.getLineStart(line))
            val end = min(run.end, result.getLineEnd(line, visibleEnd = true))
            if (start >= end) continue
            val boxes = (start until end).map(result::getBoundingBox)
            val y = result.getLineBaseline(line) + below.toPx()
            val effect = when (run.style.underline) {
                PartUnderline.DASH -> PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
                PartUnderline.DOT -> PathEffect.dashPathEffect(floatArrayOf(width, 3.dp.toPx()))
                else -> null
            }
            drawLine(palette.ink(run.style), Offset(boxes.minOf { it.left }, y), Offset(boxes.maxOf { it.right }, y), width, StrokeCap.Butt, effect)
        }
    }
}

/** iOS `ArabicDiffView`: the Uthmani verse with each part in its kind's colour, wash and underline. */
@Composable private fun ArabicDiffText(parts: List<PersonalPart>, maxLines: Int = Int.MAX_VALUE) {
    val palette = mutPalette()
    val diff = remember(parts) { diffText(parts) }
    val scale = LocalDensity.current.fontScale
    val size = min(23f * scale, 40f) / scale
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val spoken = remember(parts) { spokenDiff(parts) }
    Text(
        buildAnnotatedString {
            append(diff.text)
            diff.runs.forEach { addStyle(SpanStyle(color = palette.ink(it.style), background = palette.partFill(it.style)), it.start, it.end) }
        },
        Modifier.fillMaxWidth().partUnderlines({ layout }, diff.runs, palette, 9.dp).semantics { contentDescription = spoken },
        style = TextStyle(color = palette.label, fontFamily = rememberUthmanicFont(), fontSize = size.sp, lineHeight = (size * 2.05f).sp, textDirection = TextDirection.Rtl),
        maxLines = maxLines, overflow = TextOverflow.Ellipsis, onTextLayout = { layout = it },
    )
}

private enum class CardSize { HERO, TALL, COMPACT }

@Composable private fun CountCapsule(count: Int, palette: MutPalette, large: Boolean = false) {
    Text(
        "$count مواضع",
        Modifier.clip(CircleShape).background(palette.fill).padding(horizontal = if (large) 10.dp else 6.dp, vertical = if (large) 4.dp else 2.dp),
        fontSize = if (large) 12.sp else 11.sp, fontWeight = if (large) FontWeight.Bold else FontWeight.SemiBold,
        color = if (large) palette.label else palette.secondaryLabel,
    )
}

@Composable private fun FavoriteStar(favorite: Boolean, palette: MutPalette, size: Dp, toggle: () -> Unit) {
    Box(Modifier.size(32.dp).clip(CircleShape).clickable(onClick = toggle).semantics { this.selected = favorite }, contentAlignment = Alignment.Center) {
        Icon(
            if (favorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
            if (favorite) "إزالة من المفضلة" else "إضافة إلى المفضلة",
            Modifier.size(size), tint = if (favorite) palette.token(Tokens.favorite) else palette.secondaryLabel,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun GroupCard(group: PersonalGroup, size: CardSize, palette: MutPalette, modifier: Modifier, onOpen: () -> Unit, onEdit: () -> Unit, onToggleFavorite: () -> Unit) {
    val color = palette.group(group)
    val shape = RoundedCornerShape(14.dp)
    val favoriteTitle = if (group.favorite) "إزالة من المفضلة" else "إضافة إلى المفضلة"
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        Column(
            Modifier.fillMaxWidth().clip(shape).background(color.copy(alpha = 0.08f)).border(1.dp, color.copy(alpha = 0.30f), shape)
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true })
                .semantics { customActions = listOf(CustomAccessibilityAction(favoriteTitle) { onToggleFavorite(); true }) }
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(surahLine(group), Modifier.weight(1f), fontSize = if (size == CardSize.COMPACT) 11.sp else 12.sp, fontWeight = FontWeight.Bold, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
                CountCapsule(group.verses.size, palette)
                FavoriteStar(group.favorite, palette, 17.dp, onToggleFavorite)
            }
            Text(group.title, fontSize = if (size == CardSize.HERO) 17.sp else 15.sp, fontWeight = FontWeight.Bold, color = palette.label, maxLines = if (size == CardSize.COMPACT) 2 else 3, overflow = TextOverflow.Ellipsis)
            group.verses.firstOrNull()?.let { ArabicDiffText(it.parts, if (size == CardSize.HERO) 3 else 2) }
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                if (group.verses.size > 1) Text("+ ${group.verses.size - 1} مواضع أخرى", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = palette.secondaryLabel)
                Spacer(Modifier.weight(1f))
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(16.dp), tint = color.copy(alpha = 0.8f))
            }
        }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem(text = { Text("عرض كامل التفاصيل") }, onClick = { menu = false; onOpen() })
            DropdownMenuItem(text = { Text("تعديل المجموعة") }, onClick = { menu = false; onEdit() })
            DropdownMenuItem(text = { Text(favoriteTitle) }, onClick = { menu = false; onToggleFavorite() })
        }
    }
}

@Composable private fun GroupDetailScreen(model: ReaderViewModel, group: PersonalGroup, palette: MutPalette, onBack: () -> Unit, onEdit: () -> Unit, onToggleFavorite: () -> Unit, onOpenAyah: (Int, Set<String>) -> Unit) {
    val scope = rememberCoroutineScope()
    val color = palette.group(group)
    Column(Modifier.fillMaxSize().background(palette.groupedBackground)) {
        TopBar(group.title.ifEmpty { "تفاصيل المتشابهة" }, palette, leading = { Pill(null, palette, icon = Icons.AutoMirrored.Filled.ArrowBack, description = "رجوع", onClick = onBack) }) {
            Pill("تعديل", palette, icon = Icons.Filled.Edit, onClick = onEdit)
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                val shape = RoundedCornerShape(18.dp)
                Column(Modifier.fillMaxWidth().clip(shape).background(color.copy(alpha = 0.12f)).border(1.2.dp, color.copy(alpha = 0.35f), shape).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(surahLine(group), Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = color)
                        CountCapsule(group.verses.size, palette, large = true)
                        FavoriteStar(group.favorite, palette, 22.dp, onToggleFavorite)
                    }
                    Text(group.title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = palette.label)
                    group.note?.takeIf(String::isNotBlank)?.let { note ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(palette.fill.copy(alpha = palette.fill.alpha * 0.6f)).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Filled.Description, null, Modifier.size(18.dp), tint = palette.secondaryLabel)
                            Text(note, fontSize = 15.sp, color = palette.secondaryLabel)
                        }
                    }
                }
            }
            item { Text("المواضع والآيات المتشابهة", Modifier.padding(top = 4.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = palette.label) }
            items(group.verses, key = { it.id }) { verse ->
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(palette.card).clickable {
                        advancedSurahMetadata.values.firstOrNull { it.name == verse.surah }?.let { metadata -> scope.launch { model.pageOf(metadata.number, verse.ayah)?.let { onOpenAyah(it, emptySet()) } } }
                    }.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.AutoMirrored.Filled.MenuBook, null, Modifier.size(18.dp), tint = color)
                        Text(verseHeading(verse), Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = color)
                        verse.label?.takeIf(String::isNotEmpty)?.let {
                            Text(it, Modifier.clip(CircleShape).background(palette.fill).padding(horizontal = 8.dp, vertical = 3.dp), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = palette.label)
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = palette.separator)
                    Box(Modifier.padding(vertical = 2.dp)) { ArabicDiffText(verse.parts) }
                }
            }
        }
    }
}

private data class DraftVerse(val id: String = UUID.randomUUID().toString(), val surah: String = "", val ayah: String = "1", val text: String = "", val parts: List<PersonalPart> = emptyList(), val label: String? = null)

@Composable private fun GroupEditorScreen(model: ReaderViewModel, original: PersonalGroup?, onCancel: () -> Unit, onSaved: () -> Unit, onDeleted: () -> Unit) {
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf(original?.title.orEmpty()) }
    var color by remember { mutableStateOf(original?.color ?: "#55b94f") }
    var note by remember { mutableStateOf(original?.note.orEmpty()) }
    var verses by remember { mutableStateOf(original?.verses?.map { DraftVerse(it.id, it.surah, "${it.ayah}", it.text, it.parts, it.label) } ?: listOf(DraftVerse())) }
    var error by remember { mutableStateOf<String?>(null) }
    fun save() {
        if (title.isBlank() || verses.none { it.text.isNotBlank() }) { error = "أدخل عنواناً وآية واحدة على الأقل"; return }
        val id = original?.id ?: UUID.randomUUID().toString()
        val stored = verses.filter { it.text.isNotBlank() }.mapIndexed { index, draft -> PersonalVerse(
            draft.id, id, draft.surah, draft.ayah.toIntOrNull() ?: 1, draft.label, index,
            draft.parts.ifEmpty { listOf(PersonalPart(type = "normal", text = draft.text)) },
        ) }
        scope.launch { withContext(Dispatchers.IO) { model.mutshabehatStore.save(PersonalGroup(id, title, color, original?.status ?: "draft", original?.favorite ?: false, original?.completed ?: false, note, original?.unote, original?.createdAt, verses = stored)) }; onSaved() }
    }
    BackHandler(onBack = onCancel)
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) { TextButton(onClick = onCancel) { Text("إلغاء") }; Text(if (original == null) "مجموعة جديدة" else "تعديل المجموعة", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f)); Button(onClick = ::save) { Text("حفظ") } }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text("العنوان") }); OutlinedTextField(color, { color = it }, Modifier.fillMaxWidth(), label = { Text("اللون المميّز") }); OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("ملاحظة") }) }
            items(verses, key = { it.id }) { verse ->
                val index = verses.indexOfFirst { it.id == verse.id }
                ElevatedCard { Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("الآية ${index + 1}", fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(verse.surah, { value -> verses = verses.toMutableList().also { it[index] = verse.copy(surah = value) } }, Modifier.weight(1f), label = { Text("السورة") })
                        OutlinedTextField(verse.ayah, { value -> verses = verses.toMutableList().also { it[index] = verse.copy(ayah = value.filter(Char::isDigit)) } }, Modifier.width(92.dp), label = { Text("رقم") })
                    }
                    OutlinedTextField(verse.text, { value -> verses = verses.toMutableList().also { it[index] = verse.copy(text = value, parts = listOf(PersonalPart(type = "normal", text = value))) } }, Modifier.fillMaxWidth(), label = { Text("نص الآية") }, minLines = 2)
                    Row { TextButton(onClick = {
                        val surah = advancedSurahMetadata.values.firstOrNull { it.name == verse.surah }?.number ?: return@TextButton
                        scope.launch { val text = model.ayahText(surah, verse.ayah.toIntOrNull() ?: 1); verses = verses.toMutableList().also { it[index] = verse.copy(text = text, parts = listOf(PersonalPart(type = "normal", text = text))) } }
                    }) { Text("جلب من المصحف") }; Spacer(Modifier.weight(1f)); if (verses.size > 1) TextButton(onClick = { verses = verses.filterNot { it.id == verse.id } }) { Text("حذف") } }
                } }
            }
            if (verses.size >= 2 && verses[0].text.isNotBlank() && verses[1].text.isNotBlank()) item {
                val pair = ArabicDiff.autoColorPair(verses[0].text, verses[1].text)
                Text("المقارنة الحية", fontWeight = FontWeight.Bold); ArabicDiffText(pair.first); ArabicDiffText(pair.second)
                TextButton(onClick = { verses = verses.toMutableList().also { it[0] = it[0].copy(parts = pair.first); it[1] = it[1].copy(parts = pair.second) } }) { Text("تطبيق التلوين على الآيتين") }
            }
            item { TextButton(onClick = { verses = verses + DraftVerse() }) { Text("+ إضافة آية") }; error?.let { Text(it, color = MaterialTheme.colorScheme.error) }; if (original != null) TextButton(onClick = { scope.launch { withContext(Dispatchers.IO) { model.mutshabehatStore.delete(original.id) }; onDeleted() } }) { Text("حذف هذه المجموعة نهائياً", color = MaterialTheme.colorScheme.error) } }
        }
    }
}
