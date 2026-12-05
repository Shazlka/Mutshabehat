package com.shazlka.qiraat.mutshabehat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shazlka.qiraat.reader.ReaderViewModel
import com.shazlka.qiraat.reading.ArabicDigits
import com.shazlka.qiraat.search.advancedSurahMetadata
import com.shazlka.qiraat.settings.AppLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun MutshabehatLibraryContent(
    model: ReaderViewModel,
    onClose: () -> Unit,
    onOpenAyah: (Int, Set<String>) -> Unit,
) {
    var groups by remember { mutableStateOf(emptyList<PersonalGroup>()) }
    var surahs by remember { mutableStateOf(emptyList<String>()) }
    var query by remember { mutableStateOf("") }
    var selectedSurah by remember { mutableStateOf<String?>(null) }
    var favoritesOnly by remember { mutableStateOf(false) }
    var magazine by remember { mutableStateOf(true) }
    var selected by remember { mutableStateOf<PersonalGroup?>(null) }
    var editing by remember { mutableStateOf<PersonalGroup?>(null) }
    var creating by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    // Held here so the feed keeps its place while a detail page or the editor is open.
    val feedState = rememberLazyListState()

    LaunchedEffect(query, selectedSurah, revision) {
        if (query.isNotEmpty()) delay(250)
        val loaded = withContext(Dispatchers.IO) {
            val filtered = model.mutshabehatStore.groups(query, selectedSurah)
            val allSurahs = model.mutshabehatStore.groups().flatMap { group -> group.verses.map(PersonalVerse::surah) }
                .filter(String::isNotBlank).distinct().sorted()
            filtered to allSurahs
        }
        groups = loaded.first
        surahs = loaded.second
        selected?.let { current ->
            val fresh = withContext(Dispatchers.IO) { model.mutshabehatStore.group(current.id) }
            if (selected?.id == current.id) selected = fresh
        }
    }

    /** Opens the editor on the stored copy, never on a card that may be a favourite toggle behind. */
    fun edit(group: PersonalGroup) {
        scope.launch { editing = withContext(Dispatchers.IO) { model.mutshabehatStore.group(group.id) } }
    }

    fun toggleFavorite(group: PersonalGroup) {
        scope.launch {
            withContext(Dispatchers.IO) { model.mutshabehatStore.toggleFavorite(group.id) }
            revision += 1
        }
    }

    if (editing != null || creating) {
        MutshabehatGroupEditor(
            model = model,
            original = editing,
            onCancel = { editing = null; creating = false },
            onSaved = { editing = null; creating = false; revision += 1 },
            onDeleted = { editing = null; selected = null; revision += 1 },
        )
        return
    }

    selected?.let { group ->
        BackHandler { selected = null }
        PersonalGroupDetail(
            model = model,
            group = group,
            onBack = { selected = null },
            onEdit = { edit(group) },
            onToggleFavorite = { toggleFavorite(group) },
            onClose = onClose,
            onOpenAyah = onOpenAyah,
        )
        return
    }

    val visibleGroups = filterPersonalGroups(groups, favoritesOnly)
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose, modifier = Modifier.testTag("close-mutshabehat-button")) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "عودة للمصحف") }
            Text("المتشابهات", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { magazine = !magazine }) { Text(if (magazine) "قائمة" else "مجلة") }
            Button(onClick = { creating = true }, modifier = Modifier.testTag("add-mutshabehat-group-button")) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("إضافة")
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = if (query.isEmpty()) null else {
                    { IconButton(onClick = { query = "" }) { Icon(Icons.Default.Clear, contentDescription = "مسح البحث") } }
                },
                placeholder = { Text("بحث في المجموعات أو الآيات...") },
            )
            SurahFilterMenu(surahs, selectedSurah) { selectedSurah = it }
            IconButton(
                onClick = { favoritesOnly = !favoritesOnly },
                modifier = Modifier.semantics { this.selected = favoritesOnly },
            ) {
                Icon(
                    if (favoritesOnly) Icons.Filled.Star else Icons.Outlined.StarBorder,
                    contentDescription = "المفضلة فقط",
                    tint = if (favoritesOnly) favoriteColor() else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        HorizontalDivider()
        MutshabehatColorLegend(Modifier.fillMaxWidth())

        if (visibleGroups.isEmpty()) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Text("لا توجد مجموعات تطابق البحث", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(if (magazine) "${visibleGroups.size} مجموعة في عرض المجلة" else "${visibleGroups.size} مجموعة", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.weight(1f))
                    Text(if (magazine) "عرض مجلّاتي" else "عرض القائمة", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
                if (magazine) {
                    MagazineFeed(
                        groups = visibleGroups,
                        onSelect = { selected = it },
                        state = feedState,
                        onEdit = ::edit,
                        onToggleFavorite = ::toggleFavorite,
                        language = model.language,
                    )
                } else {
                    LazyColumn(
                        state = feedState,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(visibleGroups, key = PersonalGroup::id) { group ->
                            MagazineGroupCard(group, MagazineCardSize.COMPACT, { selected = group }, { edit(group) }, { toggleFavorite(group) }, model.language)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SurahFilterMenu(surahs: List<String>, selected: String?, onSelect: (String?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }) {
            Text(selected ?: "السورة", maxLines = 1)
            Icon(Icons.Default.ExpandMore, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text("كل السور") }, onClick = { onSelect(null); expanded = false })
            surahs.forEach { surah ->
                DropdownMenuItem(text = { Text(surah) }, onClick = { onSelect(surah); expanded = false })
            }
        }
    }
}

@Composable
private fun MagazineFeed(
    groups: List<PersonalGroup>,
    state: LazyListState,
    onSelect: (PersonalGroup) -> Unit,
    onEdit: (PersonalGroup) -> Unit,
    onToggleFavorite: (PersonalGroup) -> Unit,
    language: AppLanguage = AppLanguage.ARABIC,
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        state = state,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        buildMagazineBlocks(groups).forEach { block ->
            when (block) {
                is MagazineBlock.Hero -> item("hero-${block.item.id}") {
                    MagazineGroupCard(block.item, MagazineCardSize.HERO, { onSelect(block.item) }, { onEdit(block.item) }, { onToggleFavorite(block.item) }, language)
                }
                is MagazineBlock.Single -> item("single-${block.item.id}") {
                    MagazineGroupCard(block.item, MagazineCardSize.HERO, { onSelect(block.item) }, { onEdit(block.item) }, { onToggleFavorite(block.item) }, language)
                }
                is MagazineBlock.Pair -> item("pair-${block.first.id}-${block.second.id}") {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.weight(1f)) { MagazineGroupCard(block.first, MagazineCardSize.TALL, { onSelect(block.first) }, { onEdit(block.first) }, { onToggleFavorite(block.first) }, language) }
                        Box(Modifier.weight(1f)) { MagazineGroupCard(block.second, MagazineCardSize.TALL, { onSelect(block.second) }, { onEdit(block.second) }, { onToggleFavorite(block.second) }, language) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MagazineGroupCard(
    group: PersonalGroup,
    size: MagazineCardSize,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onToggleFavorite: () -> Unit,
    language: AppLanguage = AppLanguage.ARABIC,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val color = groupAccent(group)
    val surahs = group.verses.map(PersonalVerse::surah).filter(String::isNotBlank).distinct()
    Box {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(min = if (size == MagazineCardSize.TALL) 190.dp else 0.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(color.copy(alpha = 0.08f))
                .border(1.dp, color.copy(alpha = 0.30f), RoundedCornerShape(14.dp))
                .combinedClickable(onClick = onSelect, onLongClick = { menuExpanded = true })
                .semantics {
                    val favLabel = if (group.favorite) "إزالة من المفضلة" else "إضافة إلى المفضلة"
                    customActions = listOf(CustomAccessibilityAction(favLabel) { onToggleFavorite(); true })
                }
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(surahs.joinToString(" • "), color = color, fontSize = if (size == MagazineCardSize.COMPACT) 11.sp else 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(50)) {
                    Text("${group.verses.size} مواضع", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                }
                IconButton(onClick = onToggleFavorite) {
                    Icon(if (group.favorite) Icons.Filled.Star else Icons.Outlined.StarBorder, contentDescription = if (group.favorite) "إزالة من المفضلة" else "إضافة إلى المفضلة", tint = if (group.favorite) favoriteColor() else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(group.title, fontWeight = FontWeight.Bold, fontSize = if (size == MagazineCardSize.HERO) 18.sp else 15.sp, maxLines = if (size == MagazineCardSize.COMPACT) 2 else 3, overflow = TextOverflow.Ellipsis)
            group.verses.firstOrNull()?.let { verse -> ColoredVerseText(verse.parts, maxLines = if (size == MagazineCardSize.HERO) 3 else 2, language = language) }
            Row {
                if (group.verses.size > 1) Text("+ ${group.verses.size - 1} مواضع أخرى", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = color.copy(alpha = 0.8f), modifier = Modifier.size(16.dp))
            }
        }
        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
            DropdownMenuItem(text = { Text("عرض كامل التفاصيل") }, leadingIcon = { Icon(Icons.Default.OpenInFull, null) }, onClick = { menuExpanded = false; onSelect() })
            DropdownMenuItem(text = { Text("تعديل المجموعة") }, leadingIcon = { Icon(Icons.Default.Edit, null) }, onClick = { menuExpanded = false; onEdit() })
            DropdownMenuItem(text = { Text(if (group.favorite) "إزالة من المفضلة" else "إضافة إلى المفضلة") }, leadingIcon = { Icon(Icons.Outlined.StarBorder, null) }, onClick = { menuExpanded = false; onToggleFavorite() })
        }
    }
}

@Composable
private fun PersonalGroupDetail(
    model: ReaderViewModel,
    group: PersonalGroup,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onToggleFavorite: () -> Unit,
    onClose: () -> Unit,
    onOpenAyah: (Int, Set<String>) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val color = groupAccent(group)
    val surahs = group.verses.map(PersonalVerse::surah).filter(String::isNotBlank).distinct()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") }
            Text(group.title.ifBlank { "تفاصيل المتشابهة" }, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = onEdit) { Icon(Icons.Default.Edit, null); Text("تعديل") }
            TextButton(onClick = onClose) { Text("المصحف", fontWeight = FontWeight.Bold) }
        }
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Column(
                    Modifier.fillMaxWidth().background(color.copy(alpha = 0.12f), RoundedCornerShape(18.dp)).border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(18.dp)).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(surahs.joinToString(" • "), color = color, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(50)) { Text("${group.verses.size} مواضع", fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) }
                        IconButton(onClick = onToggleFavorite) { Icon(if (group.favorite) Icons.Filled.Star else Icons.Outlined.StarBorder, if (group.favorite) "إزالة من المفضلة" else "إضافة إلى المفضلة", tint = if (group.favorite) favoriteColor() else MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    Text(group.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    group.note?.takeIf(String::isNotBlank)?.let { note ->
                        Row(
                            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), RoundedCornerShape(10.dp)).padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Default.Description, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(note, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            item { Text("المواضع والآيات المتشابهة", fontWeight = FontWeight.Bold) }
            items(group.verses.sortedBy(PersonalVerse::sortOrder), key = PersonalVerse::id) { verse ->
                ElevatedCard(onClick = {
                    surahNumberFor(verse.surah, model.surahNames, advancedSurahMetadata.mapValues { it.value.name })?.let { surah ->
                        scope.launch { model.pageOf(surah, verse.ayah)?.let { onOpenAyah(it, emptySet()) } }
                    }
                }) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.MenuBook, null, tint = color)
                            Spacer(Modifier.width(6.dp))
                            Text("${verse.surah} - آية ${ArabicDigits.formatWhole(verse.ayah.toLong())}", color = color, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            verse.label?.takeIf(String::isNotBlank)?.let { Text(it, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 3.dp)) }
                        }
                        HorizontalDivider()
                        ColoredVerseText(verse.parts, language = model.language)
                    }
                }
            }
        }
    }
}
