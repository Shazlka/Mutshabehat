package com.shazlka.qiraat.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.shazlka.qiraat.BuildConfig
import com.shazlka.qiraat.backup.BackupSettingsScreen
import com.shazlka.qiraat.cloud.CloudAccountScreen
import com.shazlka.qiraat.cloud.CloudAccountSettingsItem
import com.shazlka.qiraat.memorization.MemorizationHistoryScreen
import com.shazlka.qiraat.mutshabehat.MutshabehatDatabaseScreen
import com.shazlka.qiraat.reader.QiraatPickerDialog
import com.shazlka.qiraat.reader.ReaderViewModel
import com.shazlka.qiraat.reader.SurahBannerPreviewView
import com.shazlka.qiraat.reader.SurahBannerRenderer
import com.shazlka.qiraat.reader.SurahBannerStyle
import com.shazlka.qiraat.reading.BookmarksScreen
import com.shazlka.qiraat.reading.KhatmaStatsScreen
import com.shazlka.qiraat.reading.KhatmaSyncScreen

private enum class SettingsSubScreen {
    NONE,
    READING_STATS,
    BOOKMARKS,
    KHATMA_SYNC,
    MEMORIZATION_HISTORY,
    BACKUP,
    MUTSHABEHAT_DATABASE,
    CLOUD_ACCOUNT,
    SURAH_BANNER,
    THEME,
    LANGUAGE,
    USUL_CATEGORIES,
    ACKNOWLEDGEMENTS,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    model: ReaderViewModel,
    onBack: () -> Unit,
    onNavigateToPage: (Int) -> Unit,
) {
    var subScreen by remember { mutableStateOf(SettingsSubScreen.NONE) }
    var showQiraatPicker by remember { mutableStateOf(false) }
    val language = model.language
    val uriHandler = LocalUriHandler.current

    when (subScreen) {
        SettingsSubScreen.READING_STATS -> {
            KhatmaStatsScreen(
                tracker = model.readingTracker,
                surahs = model.surahs,
                surahAyahCounts = model.surahAyahCounts,
                currentPage = model.currentPageNumber,
                onNavigateToPage = { page ->
                    subScreen = SettingsSubScreen.NONE
                    onNavigateToPage(page)
                },
                onBack = { subScreen = SettingsSubScreen.NONE },
                quranIndex = model.quranIndex,
            )
            return
        }
        SettingsSubScreen.BOOKMARKS -> {
            BookmarksScreen(
                tracker = model.readingTracker,
                surahNames = model.surahNames,
                onSelectBookmark = { bookmark ->
                    subScreen = SettingsSubScreen.NONE
                    onNavigateToPage(bookmark.page)
                },
                onBack = { subScreen = SettingsSubScreen.NONE },
            )
            return
        }
        SettingsSubScreen.KHATMA_SYNC -> {
            KhatmaSyncScreen(model.readingTracker) { subScreen = SettingsSubScreen.NONE }
            return
        }
        SettingsSubScreen.MEMORIZATION_HISTORY -> {
            MemorizationHistoryScreen(
                store = model.memorizationStore,
                onBack = { subScreen = SettingsSubScreen.NONE },
            )
            return
        }
        SettingsSubScreen.BACKUP -> {
            BackupSettingsScreen(
                backupService = model.backupService,
                onBack = { subScreen = SettingsSubScreen.NONE },
            )
            return
        }
        SettingsSubScreen.MUTSHABEHAT_DATABASE -> {
            MutshabehatDatabaseScreen(
                store = model.mutshabehatStore,
                language = language,
                onBack = { subScreen = SettingsSubScreen.NONE },
            )
            return
        }
        SettingsSubScreen.CLOUD_ACCOUNT -> {
            CloudAccountScreen(model) { subScreen = SettingsSubScreen.NONE }
            return
        }
        SettingsSubScreen.SURAH_BANNER -> {
            SurahBannerSettingsScreen(
                current = model.surahBannerStyle,
                language = language,
                onSelect = model::updateSurahBannerStyle,
                onBack = { subScreen = SettingsSubScreen.NONE },
            )
            return
        }
        SettingsSubScreen.THEME -> {
            ThemeSettingsScreen(
                current = model.appearance,
                language = language,
                onSelect = model::updateAppearance,
                onBack = { subScreen = SettingsSubScreen.NONE },
            )
            return
        }
        SettingsSubScreen.LANGUAGE -> {
            LanguageSettingsScreen(
                current = language,
                onSelect = model::updateLanguage,
                onBack = { subScreen = SettingsSubScreen.NONE },
            )
            return
        }
        SettingsSubScreen.USUL_CATEGORIES -> {
            UsulCategoriesSettingsScreen(
                hidden = model.hiddenUsulCategories,
                language = language,
                onSetCategory = model::setCategoryVisible,
                onSetAll = { codes, shown ->
                    val current = model.hiddenUsulCategories
                    model.updateHiddenUsulCategories(if (shown) current - codes.toSet() else current + codes)
                },
                onBack = { subScreen = SettingsSubScreen.NONE },
            )
            return
        }
        SettingsSubScreen.ACKNOWLEDGEMENTS -> {
            AcknowledgementsScreen(language) { subScreen = SettingsSubScreen.NONE }
            return
        }
        SettingsSubScreen.NONE -> Unit
    }

    // Hoisted so the switches keep their value while the row scrolls out and back.
    var bannerMark by remember { mutableStateOf(model.memorizationStore.showsBannerMark) }
    var ayahMarker by remember { mutableStateOf(model.memorizationStore.showsAyahMarker) }

    val row: @Composable (SettingsRowId) -> Unit = { rowId ->
        val tag = Modifier.testTag(rowId.id)
        when (rowId) {
            SettingsRowId.ACCOUNT -> SettingsNavRow(
                title = language.pick("الحساب والمزامنة", "Account & Sync"),
                icon = Icons.Default.AccountCircle,
                iconColor = MaterialTheme.colorScheme.primary,
                badgeColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                modifier = tag,
                onClick = { subScreen = SettingsSubScreen.CLOUD_ACCOUNT },
            )
            SettingsRowId.READING_STATISTICS -> SettingsNavRow(
                title = language.pick("إحصائيات القراءة والختمة", "Reading Statistics & Khatma"),
                icon = Icons.Default.Insights,
                iconColor = MaterialTheme.colorScheme.primary,
                badgeColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                modifier = tag,
                onClick = { subScreen = SettingsSubScreen.READING_STATS },
            )
            SettingsRowId.BOOKMARKS -> SettingsNavRow(
                title = language.pick("الفواصل والعلامات", "Bookmarks"),
                icon = Icons.Default.Bookmark,
                iconColor = Color(0xFFF57C00),
                badgeColor = Color(0xFFFFF3E0),
                modifier = tag,
                onClick = { subScreen = SettingsSubScreen.BOOKMARKS },
            )
            SettingsRowId.KEEP_SCREEN_AWAKE -> SettingsSwitchRow(
                title = language.pick("إبقاء الشاشة مضاءة أثناء القراءة", "Keep Screen Awake"),
                icon = Icons.Default.LightMode,
                iconColor = Color(0xFFFBC02D),
                badgeColor = Color(0xFFFFFDE7),
                checked = model.keepScreenAwake,
                modifier = tag,
                onCheckedChange = { model.updateKeepScreenAwake(it) },
            )
            SettingsRowId.AUTO_HIDE_FOOTER -> SettingsSwitchRow(
                title = language.pick("إخفاء الشريط السفلي تلقائيًا بعد ١٠ ثوانٍ", "Hide the footer after 10 seconds"),
                icon = Icons.Default.VisibilityOff,
                iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                badgeColor = MaterialTheme.colorScheme.surfaceVariant,
                checked = model.autoHideFooter,
                modifier = tag,
                onCheckedChange = { model.updateAutoHideFooter(it) },
            )
            SettingsRowId.QIRAAT_TOGGLE -> SettingsSwitchRow(
                title = language.pick("إظهار علامات القراءات", "Show Qira’at Marks"),
                icon = Icons.Default.AutoStories,
                iconColor = MaterialTheme.colorScheme.primary,
                badgeColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                checked = model.qiraatEnabled,
                modifier = tag,
                onCheckedChange = { model.updateQiraatEnabled(it) },
            )
            SettingsRowId.QIRAAT_PICKER -> SettingsNavRow(
                title = language.pick("اختيار القارئ أو الراوي", "Choose Reader or Narrator"),
                icon = Icons.Default.Person,
                iconColor = Color(0xFF00796B),
                badgeColor = Color(0xFFE0F2F1),
                enabled = model.qiraatEnabled,
                modifier = tag,
                onClick = { showQiraatPicker = true },
            )
            SettingsRowId.QIRAAT_HIDE_USUL -> SettingsSwitchRow(
                title = language.pick("فرش الحروف فقط (إخفاء الأصول)", "Farsh only (hide Usul)"),
                icon = Icons.Default.FilterList,
                iconColor = Color(0xFF5E35B1),
                badgeColor = Color(0xFFEDE7F6),
                checked = model.hidesUsul,
                enabled = model.qiraatEnabled,
                modifier = tag,
                onCheckedChange = { model.updateHidesUsul(it) },
            )
            SettingsRowId.QIRAAT_SHOW_SUBCATEGORY -> SettingsSwitchRow(
                title = language.pick("إظهار التصنيف الفرعي في بطاقة الفرش", "Show sub-category on Farsh cards"),
                icon = Icons.AutoMirrored.Filled.Label,
                iconColor = Color(0xFF5E35B1),
                badgeColor = Color(0xFFEDE7F6),
                checked = model.showSubcategory,
                enabled = model.qiraatEnabled,
                modifier = tag,
                onCheckedChange = { model.updateShowSubcategory(it) },
            )
            SettingsRowId.QIRAAT_USUL_CATEGORIES -> {
                val hiddenCount = model.hiddenUsulCategories.size
                SettingsNavRow(
                    title = language.pick("أبواب الأصول", "Usul categories"),
                    subtitle = if (hiddenCount > 0) language.pick("$hiddenCount مخفية", "$hiddenCount hidden") else null,
                    icon = Icons.Default.Category,
                    iconColor = Color(0xFF0288D1),
                    badgeColor = Color(0xFFE1F5FE),
                    enabled = model.qiraatEnabled && !model.hidesUsul,
                    modifier = tag,
                    onClick = { subScreen = SettingsSubScreen.USUL_CATEGORIES },
                )
            }
            SettingsRowId.THEME -> SettingsNavRow(
                title = language.pick("المظهر", "Appearance"),
                icon = Icons.Default.Palette,
                iconColor = Color(0xFF8E24AA),
                badgeColor = Color(0xFFF3E5F5),
                modifier = tag,
                onClick = { subScreen = SettingsSubScreen.THEME },
            )
            SettingsRowId.SURAH_BANNER -> SettingsNavRow(
                title = language.pick("شكل ترويسة السورة", "Surah banner"),
                icon = Icons.Default.AutoStories,
                iconColor = Color(0xFF8A6212),
                badgeColor = Color(0xFFFFF4D8),
                modifier = tag,
                onClick = { subScreen = SettingsSubScreen.SURAH_BANNER },
            )
            SettingsRowId.LANGUAGE -> SettingsNavRow(
                title = language.pick("اللغة", "Language"),
                icon = Icons.Default.Translate,
                iconColor = Color(0xFF1976D2),
                badgeColor = Color(0xFFE3F2FD),
                modifier = tag,
                onClick = { subScreen = SettingsSubScreen.LANGUAGE },
            )
            SettingsRowId.MEMO_BANNER_MARK -> SettingsSwitchRow(
                title = language.pick("إظهار حالة الحفظ في الشريط العلوي", "Show page status in the top banner"),
                icon = Icons.Default.Flag,
                iconColor = Color(0xFFD81B60),
                badgeColor = Color(0xFFFCE4EC),
                checked = bannerMark,
                modifier = tag,
                onCheckedChange = {
                    bannerMark = it
                    model.memorizationStore.updateBannerMark(it)
                },
            )
            SettingsRowId.MEMO_AYAH_MARKER -> SettingsSwitchRow(
                title = language.pick("إظهار حالة الحفظ على المصحف", "Show memorization marks on the Mushaf"),
                icon = Icons.Default.School,
                iconColor = Color(0xFF388E3C),
                badgeColor = Color(0xFFE8F5E9),
                checked = ayahMarker,
                modifier = tag,
                onCheckedChange = {
                    ayahMarker = it
                    model.memorizationStore.updateAyahMarker(it)
                },
            )
            SettingsRowId.PRIVACY_POLICY -> SettingsNavRow(
                title = language.pick("سياسة الخصوصية", "Privacy Policy"),
                icon = Icons.Default.PrivacyTip,
                iconColor = Color(0xFF455A64),
                badgeColor = Color(0xFFECEFF1),
                trailingIcon = Icons.AutoMirrored.Filled.OpenInNew,
                modifier = tag,
                // No browser installed: stay on Settings instead of crashing.
                onClick = { runCatching { uriHandler.openUri(LegalLinks.privacyPolicy(language)) } },
            )
            SettingsRowId.SUPPORT -> SettingsNavRow(
                title = language.pick("الدعم", "Support"),
                icon = Icons.AutoMirrored.Filled.HelpOutline,
                iconColor = Color(0xFF455A64),
                badgeColor = Color(0xFFECEFF1),
                trailingIcon = Icons.AutoMirrored.Filled.OpenInNew,
                modifier = tag,
                onClick = { runCatching { uriHandler.openUri(LegalLinks.support(language)) } },
            )
            SettingsRowId.ACKNOWLEDGEMENTS -> SettingsNavRow(
                title = language.pick("شكر وتراخيص", "Acknowledgements & Licenses"),
                icon = Icons.AutoMirrored.Filled.MenuBook,
                iconColor = Color(0xFF455A64),
                badgeColor = Color(0xFFECEFF1),
                modifier = tag,
                onClick = { subScreen = SettingsSubScreen.ACKNOWLEDGEMENTS },
            )
            SettingsRowId.APP_VERSION -> Row(
                modifier = tag
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {}
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = language.pick("الإصدار", "Version"),
                    modifier = Modifier.weight(1f),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                )
                Text(
                    text = LegalLinks.appVersion(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SettingsRowId.ANDROID_CLOUD_CARD -> CloudAccountSettingsItem(
                model = model,
                onClick = { subScreen = SettingsSubScreen.CLOUD_ACCOUNT },
            )
            SettingsRowId.ANDROID_CLOUD_ACCOUNT -> SettingsNavRow(
                title = "حساب المزامنة السحابية (Firebase)",
                subtitle = "مزامنة تلقائية للختمة وسجل الحفظ بين أجهزة Android و iOS",
                icon = Icons.Default.CloudSync,
                iconColor = Color(0xFF1B5E20),
                badgeColor = Color(0xFFE8F5E9),
                modifier = tag,
                onClick = { subScreen = SettingsSubScreen.CLOUD_ACCOUNT },
            )
            SettingsRowId.ANDROID_KHATMA_SYNC -> SettingsNavRow(
                title = "مزامنة الختمة مع تطبيق iOS",
                subtitle = "تصدير واستيراد ودمج سجل الختمة والقراءة مع جهاز آيفون",
                icon = Icons.Default.Sync,
                iconColor = Color(0xFF2E7D32),
                badgeColor = Color(0xFFE8F5E9),
                modifier = tag,
                onClick = { subScreen = SettingsSubScreen.KHATMA_SYNC },
            )
            SettingsRowId.ANDROID_MEMORIZATION_HISTORY -> SettingsNavRow(
                title = "سجل تغييرات الحفظ",
                subtitle = "عرض التحديثات والمراجعات السابقة مع إمكانية التراجع",
                icon = Icons.Default.History,
                iconColor = Color(0xFF5D4037),
                badgeColor = Color(0xFFEFEBE9),
                modifier = tag,
                onClick = { subScreen = SettingsSubScreen.MEMORIZATION_HISTORY },
            )
            SettingsRowId.ANDROID_BACKUP -> SettingsNavRow(
                title = "النسخ الاحتياطي المحلي (JSON)",
                subtitle = "تصدير أو استيراد ملف حفظ القرآن بصيغة متوافقة",
                icon = Icons.Default.Backup,
                iconColor = Color(0xFF0097A7),
                badgeColor = Color(0xFFE0F7FA),
                modifier = tag,
                onClick = { subScreen = SettingsSubScreen.BACKUP },
            )
            SettingsRowId.ANDROID_MUTSHABEHAT_DATABASE -> SettingsNavRow(
                title = language.pick("قاعدة بيانات المتشابهات", "Mutshabehat Database"),
                subtitle = language.pick(
                    "تصدير واستيراد ودمج مجموعات المتشابهات (mutshabehat.sqlite)",
                    "Export, import and merge Mutshabehat groups (mutshabehat.sqlite)",
                ),
                icon = Icons.Default.Backup,
                iconColor = Color(0xFF1A4A6E),
                badgeColor = Color(0xFFE3EEF6),
                modifier = tag,
                onClick = { subScreen = SettingsSubScreen.MUTSHABEHAT_DATABASE },
            )
            SettingsRowId.ANDROID_APP_INFO -> Row(
                modifier = tag
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LeadingIconBadge(
                    icon = Icons.Default.Info,
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "تطبيق قراءات",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "مصحف القراءات العشر المتواترة",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    SettingsDirection(language) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = language.pick("الإعدادات", "Settings"),
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleLarge,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = language.pick("عودة للمصحف", "Back to the Mushaf"),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    },
                    actions = {
                        TextButton(onClick = onBack) { Text(language.pick("تم", "Done"), fontWeight = FontWeight.Bold) }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                )
            },
        ) { padding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(settingsSections.size) { index ->
                    val section = settingsSections[index]
                    Column {
                        section.title(language)?.let { SettingsSectionHeader(it) }
                        // The cloud card brings its own card surface, so it sits above the section card.
                        val standalone = section.rows.filter { it == SettingsRowId.ANDROID_CLOUD_CARD }
                        standalone.forEach {
                            Box(Modifier.testTag(it.id).padding(bottom = 12.dp)) { row(it) }
                        }
                        ElevatedCard(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.elevatedCardColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                            ),
                        ) {
                            Column {
                                (section.rows - standalone.toSet()).forEachIndexed { position, rowId ->
                                    if (position > 0) SettingsRowDivider()
                                    row(rowId)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showQiraatPicker) {
        QiraatPickerDialog(
            model = model,
            onDismiss = { showQiraatPicker = false },
        )
    }
}

@Composable
private fun SurahBannerSettingsScreen(
    current: SurahBannerStyle,
    language: AppLanguage,
    onSelect: (SurahBannerStyle) -> Unit,
    onBack: () -> Unit,
) {
    SettingsListScreen(language.pick("شكل ترويسة السورة", "Surah banner"), language, onBack) {
        items(SurahBannerStyle.entries.size) { index ->
            val option = SurahBannerStyle.entries[index]
            ElevatedCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .testTag("surah-banner-${option.rawValue}")
                    .selectable(selected = current == option, role = Role.RadioButton) { onSelect(option) },
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = language.pick(option.titleAr, option.titleEn),
                            modifier = Modifier.weight(1f),
                            fontWeight = if (current == option) FontWeight.Bold else FontWeight.Medium,
                        )
                        if (current == option) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = language.pick("محدد", "Selected"),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    AndroidView(
                        factory = { context -> SurahBannerPreviewView(context) },
                        update = { it.style = option },
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(SurahBannerRenderer.PREVIEW_ASPECT),
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsRowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 70.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
    )
}

@Composable
private fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        fontWeight = FontWeight.Bold,
        fontSize = 13.sp,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
    )
}

@Composable
private fun LeadingIconBadge(
    icon: ImageVector,
    containerColor: Color,
    contentColor: Color,
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .background(containerColor, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(22.dp),
            tint = contentColor,
        )
    }
}

@Composable
private fun SettingsNavRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector,
    iconColor: Color,
    badgeColor: Color,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    trailingIcon: ImageVector = Icons.AutoMirrored.Filled.ArrowForwardIos,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LeadingIconBadge(
            icon = icon,
            containerColor = badgeColor,
            contentColor = iconColor,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                },
            )
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (enabled) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                    },
                )
            }
        }
        Icon(
            imageVector = trailingIcon,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector,
    iconColor: Color,
    badgeColor: Color,
    checked: Boolean,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LeadingIconBadge(
            icon = icon,
            containerColor = badgeColor,
            contentColor = iconColor,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f),
            )
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            thumbContent = if (checked) {
                {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        modifier = Modifier.size(SwitchDefaults.IconSize),
                    )
                }
            } else {
                null
            },
        )
    }
}
