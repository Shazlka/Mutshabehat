package com.shazlka.qiraat.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.shazlka.qiraat.core.QiraatStore
import com.shazlka.qiraat.core.QiraatUsulCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale

/** Mirrors the layout for the chosen app language, like iOS. */
@Composable
internal fun SettingsDirection(language: AppLanguage, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalLayoutDirection provides if (language == AppLanguage.ENGLISH) LayoutDirection.Ltr else LayoutDirection.Rtl,
        content = content,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsListScreen(
    title: String,
    language: AppLanguage,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: LazyListScope.() -> Unit,
) {
    BackHandler(onBack = onBack)
    SettingsDirection(language) {
        Scaffold(
            modifier = modifier,
            topBar = {
                TopAppBar(
                    title = { Text(title, fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = language.pick("عودة للإعدادات", "Back to Settings"),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                )
            },
        ) { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                content = content,
            )
        }
    }
}

@Composable
private fun CheckmarkRow(title: String, tag: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, modifier = Modifier.weight(1f))
        if (selected) Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    }
    HorizontalDivider()
}

@Composable
internal fun ThemeSettingsScreen(
    current: MushafAppearance,
    language: AppLanguage,
    onSelect: (MushafAppearance) -> Unit,
    onBack: () -> Unit,
) {
    SettingsListScreen(language.pick("المظهر", "Appearance"), language, onBack) {
        items(settingsThemeOrder) { option ->
            CheckmarkRow(option.settingsTitle(language), "theme-${option.code}", current == option) { onSelect(option) }
        }
    }
}

@Composable
internal fun LanguageSettingsScreen(
    current: AppLanguage,
    onSelect: (AppLanguage) -> Unit,
    onBack: () -> Unit,
) {
    SettingsListScreen(current.pick("اللغة", "Language"), current, onBack) {
        items(AppLanguage.entries) { option ->
            CheckmarkRow(option.settingsTitle(current), "language-${option.code}", current == option) { onSelect(option) }
        }
    }
}

@Composable
private fun UsulToggleRow(
    title: String,
    tag: String,
    checked: Boolean,
    dot: Color? = null,
    bold: Boolean = false,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 52.dp)
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot != null) Box(Modifier.size(10.dp).background(dot, CircleShape))
        Text(title, modifier = Modifier.weight(1f), fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal)
        Switch(checked = checked, onCheckedChange = null)
    }
    HorizontalDivider()
}

/** One switch per أصول باب: off hides that باب's marks, cards, search results, key row and index entries. */
@Composable
internal fun UsulCategoriesSettingsScreen(
    hidden: Set<String>,
    language: AppLanguage,
    onSetCategory: (String, Boolean) -> Unit,
    onSetAll: (List<String>, Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    // A separate, unfiltered store: the reader's own store omits hidden categories, which must stay listed here.
    val categories by produceState<List<QiraatUsulCategory>?>(initialValue = null) {
        value = withContext(Dispatchers.IO) {
            val collator = Collator.getInstance(Locale("ar"))
            runCatching { QiraatStore.fromAssets(context.assets).use { it.usulCategories() } }
                .getOrDefault(emptyList())
                .sortedWith { a, b -> collator.compare(a.nameAr, b.nameAr) }
        }
    }
    SettingsListScreen(language.pick("أبواب الأصول", "Usul categories"), language, onBack) {
        val found = categories
        if (found == null) {
            item {
                Row(
                    modifier = Modifier.padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(
                        language.pick("جارٍ تحميل الأبواب…", "Loading categories…"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else if (found.isEmpty()) {
            item {
                Text(
                    language.pick("لا توجد أبواب أصول في البيانات المثبّتة.", "No Usul categories in the installed data."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            item {
                UsulToggleRow(
                    title = language.pick("كل الأبواب", "All categories"),
                    tag = "qiraat-usul-toggle-all",
                    checked = found.any { it.code !in hidden },
                    bold = true,
                ) { shown -> onSetAll(found.map { it.code }, shown) }
            }
            items(found, key = { it.code }) { category ->
                UsulToggleRow(
                    title = category.nameAr,
                    tag = "qiraat-usul-toggle-${category.code}",
                    checked = category.code !in hidden,
                    dot = runCatching { Color(android.graphics.Color.parseColor(category.color)) }.getOrDefault(Color.Gray),
                ) { shown -> onSetCategory(category.code, shown) }
            }
        }
        item {
            Text(
                text = language.pick(
                    "أغلق البابَ لإخفاء علاماته وبطاقاته ونتائج البحث عنه. خيار «فرش فقط» يخفي الأبواب كلها.",
                    "Turn a category off to hide its marks, cards and search results. \"Farsh only\" hides all of them.",
                ),
                modifier = Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun AcknowledgementsScreen(language: AppLanguage, onBack: () -> Unit) {
    SettingsListScreen(
        title = language.pick("شكر وتراخيص", "Acknowledgements & Licenses"),
        language = language,
        onBack = onBack,
        modifier = Modifier.testTag("acknowledgements-view"),
    ) {
        item {
            Text(
                language.pick("المصادر والشكر", "Sources and acknowledgements"),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        items(acknowledgementItems) { (ar, en) ->
            Text(language.pick(ar, en), modifier = Modifier.padding(vertical = 10.dp))
            HorizontalDivider()
        }
    }
}
