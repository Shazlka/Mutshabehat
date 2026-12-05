package com.shazlka.qiraat.settings

import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.IconButton
import com.shazlka.qiraat.BuildConfig
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.shazlka.qiraat.backup.BackupSettingsScreen
import com.shazlka.qiraat.cloud.CloudAccountScreen
import com.shazlka.qiraat.cloud.CloudAccountSettingsItem
import com.shazlka.qiraat.core.QiraatFilter
import com.shazlka.qiraat.core.UsulCategory
import com.shazlka.qiraat.memorization.MemorizationHistoryScreen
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
    CLOUD_ACCOUNT,
    SURAH_BANNER,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    model: ReaderViewModel,
    onBack: () -> Unit,
    onNavigateToPage: (Int) -> Unit,
) {
    var subScreen by remember { mutableStateOf(SettingsSubScreen.NONE) }
    var showAppearanceDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showQiraatPicker by remember { mutableStateOf(false) }
    var showUsulCategoriesDialog by remember { mutableStateOf(false) }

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
        SettingsSubScreen.CLOUD_ACCOUNT -> {
            CloudAccountScreen(model) { subScreen = SettingsSubScreen.NONE }
            return
        }
        SettingsSubScreen.SURAH_BANNER -> {
            SurahBannerSettingsScreen(
                current = model.surahBannerStyle,
                onSelect = model::updateSurahBannerStyle,
                onBack = { subScreen = SettingsSubScreen.NONE },
            )
            return
        }
        SettingsSubScreen.NONE -> Unit
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "الإعدادات",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "عودة للمصحف",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
                actions = {
                    TextButton(onClick = onBack) { Text("المصحف", fontWeight = FontWeight.Bold) }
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
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Cloud Account banner card
            item {
                CloudAccountSettingsItem(
                    model = model,
                    onClick = { subScreen = SettingsSubScreen.CLOUD_ACCOUNT },
                )
            }

            // 1. Quran Reading, Khatma & Sync
            item {
                SettingsSectionHeader("قراءة القرآن والختمة والمزامنة")
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                ) {
                    Column {
                        SettingsNavRow(
                            title = "حساب المزامنة السحابية (Firebase)",
                            subtitle = "مزامنة تلقائية للختمة وسجل الحفظ بين أجهزة Android و iOS",
                            icon = Icons.Default.CloudSync,
                            iconColor = Color(0xFF1B5E20),
                            badgeColor = Color(0xFFE8F5E9),
                            onClick = { subScreen = SettingsSubScreen.CLOUD_ACCOUNT },
                        )
                        SettingsRowDivider()
                        SettingsNavRow(
                            title = "مزامنة الختمة مع تطبيق iOS",
                            subtitle = "تصدير واستيراد ودمج سجل الختمة والقراءة مع جهاز آيفون",
                            icon = Icons.Default.Sync,
                            iconColor = Color(0xFF2E7D32),
                            badgeColor = Color(0xFFE8F5E9),
                            onClick = { subScreen = SettingsSubScreen.KHATMA_SYNC },
                        )
                        SettingsRowDivider()
                        SettingsNavRow(
                            title = "إحصائيات القراءة والختمة",
                            subtitle = "متابعة الصفحات، الساعات، وسجلات الأيام",
                            icon = Icons.Default.Insights,
                            iconColor = MaterialTheme.colorScheme.primary,
                            badgeColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                            onClick = { subScreen = SettingsSubScreen.READING_STATS },
                        )
                        SettingsRowDivider()
                        SettingsNavRow(
                            title = "الفواصل والعلامات",
                            subtitle = "${model.readingTracker.bookmarkedPages.size + model.readingTracker.bookmarkedAyahs.size} فاصلة محفوظة",
                            icon = Icons.Default.Bookmark,
                            iconColor = Color(0xFFF57C00),
                            badgeColor = Color(0xFFFFF3E0),
                            onClick = { subScreen = SettingsSubScreen.BOOKMARKS },
                        )
                        SettingsRowDivider()
                        SettingsSwitchRow(
                            title = "إبقاء الشاشة مضاءة أثناء القراءة",
                            subtitle = "منع إغلاق الشاشة التلقائي في وضع التلاوة",
                            icon = Icons.Default.LightMode,
                            iconColor = Color(0xFFFBC02D),
                            badgeColor = Color(0xFFFFFDE7),
                            checked = model.keepScreenAwake,
                            onCheckedChange = { model.updateKeepScreenAwake(it) },
                        )
                        SettingsRowDivider()
                        SettingsSwitchRow(
                            title = "إخفاء الشريط السفلي تلقائيًا",
                            subtitle = "إخفاء شريط القراءة بعد ١٠ ثوانٍ تلقائيًا",
                            icon = Icons.Default.VisibilityOff,
                            iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            badgeColor = MaterialTheme.colorScheme.surfaceVariant,
                            checked = model.autoHideFooter,
                            onCheckedChange = { model.updateAutoHideFooter(it) },
                        )
                    }
                }
            }

            // 2. Ten Qira'at
            item {
                SettingsSectionHeader("القراءات العشر")
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                ) {
                    Column {
                        SettingsSwitchRow(
                            title = "تفعيل عرض القراءات",
                            subtitle = "إظهار علامات الخلافات والفرش على الآيات",
                            icon = Icons.Default.AutoStories,
                            iconColor = MaterialTheme.colorScheme.primary,
                            badgeColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                            checked = model.qiraatEnabled,
                            onCheckedChange = { model.toggleQiraatEnabled() },
                        )
                        if (model.qiraatEnabled) {
                            SettingsRowDivider()
                            val filterSubtitle = when (val filter = model.qiraatFilter) {
                                QiraatFilter.All -> "القراءات العشر كاملة"
                                is QiraatFilter.Reader ->
                                    model.qiraatStore.catalog.reader(filter.id)?.nameAr ?: filter.id
                                is QiraatFilter.Reading ->
                                    model.qiraatStore.catalog.narrator(filter.id)?.nameAr ?: filter.id
                            }
                            SettingsNavRow(
                                title = "اختيار القارئ أو الراوي",
                                subtitle = filterSubtitle,
                                icon = Icons.Default.Person,
                                iconColor = Color(0xFF00796B),
                                badgeColor = Color(0xFFE0F2F1),
                                onClick = { showQiraatPicker = true },
                            )
                            SettingsRowDivider()
                            SettingsSwitchRow(
                                title = "فرش الحروف فقط (إخفاء الأصول)",
                                subtitle = "إخفاء خلافات الأصول وإبقاء الكلمات الفرشية فقط",
                                icon = Icons.Default.FilterList,
                                iconColor = Color(0xFF5E35B1),
                                badgeColor = Color(0xFFEDE7F6),
                                checked = model.hidesUsul,
                                onCheckedChange = { model.updateHidesUsul(it) },
                            )
                            SettingsRowDivider()
                            val hiddenCount = model.hiddenUsulCategories.size
                            SettingsNavRow(
                                title = "أبواب الأصول",
                                subtitle = if (hiddenCount > 0) "$hiddenCount مخفية" else "جميع الأبواب ظاهرة",
                                icon = Icons.Default.Category,
                                iconColor = Color(0xFF0288D1),
                                badgeColor = Color(0xFFE1F5FE),
                                enabled = !model.hidesUsul,
                                onClick = { showUsulCategoriesDialog = true },
                            )
                        }
                    }
                }
            }

            // 3. Memorization
            item {
                SettingsSectionHeader("حفظ القرآن ومراجعته")
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                ) {
                    Column {
                        var bannerMark by remember { mutableStateOf(model.memorizationStore.showsBannerMark) }
                        var ayahMarker by remember { mutableStateOf(model.memorizationStore.showsAyahMarker) }
                        SettingsSwitchRow(
                            title = "حالة الحفظ في الشريط العلوي",
                            subtitle = "عرض نسبة الحفظ للصفحة في شريط العنوان",
                            icon = Icons.Default.Flag,
                            iconColor = Color(0xFFD81B60),
                            badgeColor = Color(0xFFFCE4EC),
                            checked = bannerMark,
                            onCheckedChange = {
                                bannerMark = it
                                model.memorizationStore.updateBannerMark(it)
                            },
                        )
                        SettingsRowDivider()
                        SettingsSwitchRow(
                            title = "علامات الحفظ على المصحف",
                            subtitle = "تلوين الآيات المحفوظة والمتقنة على الصفحة",
                            icon = Icons.Default.School,
                            iconColor = Color(0xFF388E3C),
                            badgeColor = Color(0xFFE8F5E9),
                            checked = ayahMarker,
                            onCheckedChange = {
                                ayahMarker = it
                                model.memorizationStore.updateAyahMarker(it)
                            },
                        )
                        SettingsRowDivider()
                        SettingsNavRow(
                            title = "سجل تغييرات الحفظ",
                            subtitle = "عرض التحديثات والمراجعات السابقة مع إمكانية التراجع",
                            icon = Icons.Default.History,
                            iconColor = Color(0xFF5D4037),
                            badgeColor = Color(0xFFEFEBE9),
                            onClick = { subScreen = SettingsSubScreen.MEMORIZATION_HISTORY },
                        )
                    }
                }
            }

            // 4. Preferences (Appearance & Language)
            item {
                SettingsSectionHeader("التفضيلات والمظهر")
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                ) {
                    Column {
                        SettingsNavRow(
                            title = "المظهر ونمط الألوان",
                            subtitle = model.appearance.titleAr,
                            icon = Icons.Default.Palette,
                            iconColor = Color(0xFF8E24AA),
                            badgeColor = Color(0xFFF3E5F5),
                            onClick = { showAppearanceDialog = true },
                        )
                        SettingsRowDivider()
                        SettingsNavRow(
                            title = "شكل ترويسة السورة",
                            subtitle = model.surahBannerStyle.titleAr,
                            icon = Icons.Default.AutoStories,
                            iconColor = Color(0xFF8A6212),
                            badgeColor = Color(0xFFFFF4D8),
                            onClick = { subScreen = SettingsSubScreen.SURAH_BANNER },
                        )
                        SettingsRowDivider()
                        SettingsNavRow(
                            title = "لغة التطبيق",
                            subtitle = model.language.title,
                            icon = Icons.Default.Translate,
                            iconColor = Color(0xFF1976D2),
                            badgeColor = Color(0xFFE3F2FD),
                            onClick = { showLanguageDialog = true },
                        )
                    }
                }
            }

            // 5. Backup & Restore
            item {
                SettingsSectionHeader("النسخ الاحتياطي والاستعادة")
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                ) {
                    Column {
                        SettingsNavRow(
                            title = "النسخ الاحتياطي المحلي (JSON)",
                            subtitle = "تصدير أو استيراد ملف حفظ القرآن بصيغة متوافقة",
                            icon = Icons.Default.Backup,
                            iconColor = Color(0xFF0097A7),
                            badgeColor = Color(0xFFE0F7FA),
                            onClick = { subScreen = SettingsSubScreen.BACKUP },
                        )
                    }
                }
            }

            // 6. About
            item {
                SettingsSectionHeader("معلومات التطبيق")
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                ) {
                    Column {
                        Row(
                            modifier = Modifier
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
                            Text(
                                text = "\u2066${BuildConfig.VERSION_NAME}\u2069",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (showAppearanceDialog) {
        AppearanceSelectionDialog(
            current = model.appearance,
            onSelect = {
                model.updateAppearance(it)
                showAppearanceDialog = false
            },
            onDismiss = { showAppearanceDialog = false },
        )
    }

    if (showLanguageDialog) {
        LanguageSelectionDialog(
            current = model.language,
            onSelect = {
                model.updateLanguage(it)
                showLanguageDialog = false
            },
            onDismiss = { showLanguageDialog = false },
        )
    }

    if (showQiraatPicker) {
        QiraatPickerDialog(
            model = model,
            onDismiss = { showQiraatPicker = false },
        )
    }

    if (showUsulCategoriesDialog) {
        UsulCategoriesDialog(
            categories = model.usulCategories,
            hiddenCategories = model.hiddenUsulCategories,
            onToggleCategory = { code, hide ->
                val current = model.hiddenUsulCategories.toMutableSet()
                if (hide) current.add(code) else current.remove(code)
                model.updateHiddenUsulCategories(current)
            },
            onDismiss = { showUsulCategoriesDialog = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SurahBannerSettingsScreen(
    current: SurahBannerStyle,
    onSelect: (SurahBannerStyle) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("شكل ترويسة السورة", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "عودة للإعدادات",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(SurahBannerStyle.entries.size) { index ->
                val option = SurahBannerStyle.entries[index]
                ElevatedCard(
                    modifier = Modifier
                        .fillMaxWidth()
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
                                text = option.titleAr,
                                modifier = Modifier.weight(1f),
                                fontWeight = if (current == option) FontWeight.Bold else FontWeight.Medium,
                            )
                            if (current == option) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "محدد",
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
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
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
            imageVector = Icons.AutoMirrored.Filled.ArrowForwardIos,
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
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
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
                color = MaterialTheme.colorScheme.onSurface,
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

@Composable
private fun AppearanceSelectionDialog(
    current: MushafAppearance,
    onSelect: (MushafAppearance) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("اختيار المظهر ونمط الألوان", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MushafAppearance.entries.forEach { appearance ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = current == appearance,
                                onClick = { onSelect(appearance) },
                            )
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = current == appearance,
                            onClick = { onSelect(appearance) },
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "${appearance.titleAr} (${appearance.titleEn})",
                            fontWeight = if (current == appearance) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("إغلاق") }
        },
    )
}

@Composable
private fun LanguageSelectionDialog(
    current: AppLanguage,
    onSelect: (AppLanguage) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("اختيار اللغة", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                AppLanguage.entries.forEach { lang ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = current == lang,
                                onClick = { onSelect(lang) },
                            )
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = current == lang,
                            onClick = { onSelect(lang) },
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = lang.title,
                            fontWeight = if (current == lang) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("إغلاق") }
        },
    )
}

@Composable
private fun UsulCategoriesDialog(
    categories: List<UsulCategory>,
    hiddenCategories: Set<String>,
    onToggleCategory: (String, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("أبواب الأصول", fontWeight = FontWeight.Bold) },
        text = {
            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 350.dp)) {
                items(categories.size) { index ->
                    val cat = categories[index]
                    val isHidden = cat.code in hiddenCategories
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = cat.categoryAr,
                            fontSize = 15.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Checkbox(
                            checked = !isHidden,
                            onCheckedChange = { visible -> onToggleCategory(cat.code, !visible) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("تم") }
        },
    )
}
