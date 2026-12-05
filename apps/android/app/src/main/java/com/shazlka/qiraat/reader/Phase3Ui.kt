package com.shazlka.qiraat.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shazlka.qiraat.mutshabehat.*
import com.shazlka.qiraat.search.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class AppTab(val title: String, val glyph: String) {
    READER("المصحف", "۞"),
    MUTSHABEHAT("المتشابهات", "م"),
    MEMORIZATION("الحفظ", "ح"),
    SEARCH("البحث", "⌕"),
    SETTINGS("الإعدادات", "⚙"),
    READING_STATS("إحصائيات القراءة", "📊")
}

@Composable
fun FooterNavigation(selected: AppTab, onSelect: (AppTab) -> Unit) {
    NavigationBar(tonalElevation = 7.dp) {
        AppTab.entries.forEach { tab -> NavigationBarItem(
            selected = selected == tab, onClick = { onSelect(tab) },
            icon = { Text(tab.glyph, fontSize = 20.sp, fontWeight = FontWeight.Bold) }, label = { Text(tab.title) },
        ) }
    }
}

@Composable
fun MutshabehatLibraryScreen(model: ReaderViewModel, onClose: () -> Unit, onOpenAyah: (Int, Set<String>) -> Unit) {
    MutshabehatLibraryContent(model, onClose, onOpenAyah)
}

@Composable
fun QuranSearchScreen(model: ReaderViewModel, onResult: (AyahSearchResult) -> Unit) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(QuranSearchMode.SMART) }
    var results by remember { mutableStateOf(emptyList<AyahSearchResult>()) }
    var variantPills by remember { mutableStateOf(emptyList<String>()) }
    var selectedVariant by remember { mutableStateOf<String?>(null) }
    var searched by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }

    val displayedResults = remember(results, selectedVariant) {
        filterSearchResultsByVariant(results, selectedVariant)
    }

    fun search() {
        val requestedQuery = query
        val requestedMode = mode
        if (requestedQuery.isBlank()) return
        working = true
        scope.launch {
            val found = model.searchQuran(requestedQuery, requestedMode)
            if (query == requestedQuery && mode == requestedMode) {
                results = found
                selectedVariant = null
                variantPills = extractSearchVariantPills(found, requestedQuery)
                searched = true
                working = false
            }
        }
    }
    LaunchedEffect(query, mode) {
        if (!shouldRunLiveQuranSearch(query)) {
            results = emptyList()
            variantPills = emptyList()
            selectedVariant = null
            searched = false
            working = false
            return@LaunchedEffect
        }
        delay(QURAN_SEARCH_DEBOUNCE_MILLIS)
        working = true
        val requestedQuery = query
        val requestedMode = mode
        val found = model.searchQuran(requestedQuery, requestedMode)
        if (query == requestedQuery && mode == requestedMode) {
            results = found
            selectedVariant = null
            variantPills = extractSearchVariantPills(found, requestedQuery)
            searched = true
            working = false
        }
    }
    Column(Modifier.fillMaxSize()) {
        Text("البحث في القرآن", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp))
        Row(Modifier.padding(horizontal = 12.dp).testTag("search-mode"), horizontalArrangement = Arrangement.spacedBy(6.dp)) { QuranSearchMode.entries.forEach { item -> FilterChip(mode == item, { mode = item; if (searched) search() }, { Text(when(item) { QuranSearchMode.SMART -> "ذكي"; QuranSearchMode.EXACT -> "مطابق"; QuranSearchMode.BROAD -> "موسع" }) }) } }
        OutlinedTextField(
            query,
            { query = it },
            Modifier.fillMaxWidth().padding(12.dp).testTag("search-field"),
            singleLine = true,
            label = { Text("ابحث في القرآن الكريم…") },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Default.Clear, contentDescription = "مسح البحث")
                        }
                    }
                    TextButton(onClick = ::search, modifier = Modifier.testTag("search-submit")) { Text("بحث") }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
        )
        if (variantPills.isNotEmpty()) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
                    .testTag("search-variant-pills"),
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(variantPills, key = { it }) { pill ->
                    FilterChip(
                        selected = selectedVariant == pill,
                        onClick = { selectedVariant = if (selectedVariant == pill) null else pill },
                        label = { Text(pill) },
                        modifier = Modifier.testTag("search-variant-pill-$pill"),
                    )
                }
            }
        }
        when {
            working -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            !searched -> SearchGuide { query = it; search() }
            displayedResults.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("لا توجد نتائج — جرّب البحث الموسع أو راجع كتابة الكلمة") }
            else -> LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { Text("إجمالي الآيات في نتائج البحث: ${displayedResults.size}", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(displayedResults, key = { "${it.ayah}-${it.wordIndex}" }) { result ->
                    ElevatedCard(Modifier.fillMaxWidth().testTag("search-result-${result.ayah}").clickable { onResult(result) }) {
                        Column(Modifier.padding(14.dp)) {
                            Text("${model.surahNames[result.ayah.surah]} · ${result.ayah.ayah} · ص ${result.page}", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.height(6.dp))
                            Text(result.text, fontSize = 19.sp, lineHeight = 31.sp)
                            Text(matchLabel(result.matchType), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

internal const val QURAN_SEARCH_DEBOUNCE_MILLIS = 250L

internal fun shouldRunLiveQuranSearch(query: String): Boolean =
    QuranSearchNormalizer.canonical(query).trim().length >= 2

@Composable private fun SearchGuide(select: (String) -> Unit) {
    val guides = listOf(
        Triple("البحث بالعبارة", "\"رب العالمين\"", "الكلمات بين علامات الاقتباس تُبحث كعبارة كاملة."),
        Triple("المعاملات المنطقية", "الصلاة و الزكاة", "يعرض الآيات التي تحتوي الكلمات معاً."),
        Triple("جزء من كلمة", "*نبي*", "النجمة تحل محل أي عدد من الحروف."),
        Triple("حقول البحث", "نوع_السورة:مكية و >صلاة", "اجمع الحقول مع المشتقات."),
        Triple("المجالات والنطاقات", "رقم_السورة:[1 الى 5] و الله", "استخدم نطاقاً بدل رقم واحد."),
        Triple("التشكيل الجزئي", "آية_:بَنِيَّ", "يحافظ حقل آية_ على التشكيل الجزئي."),
        Triple("خصائص الكلمة", "{ملك،اسم}", "الجذر ثم نوع الكلمة داخل الأقواس."),
        Triple("المشتقات والجذور", ">>موسى", "> للمشتقات و >> للجذر."),
        Triple("آيات السجدة", "(سجدة:نعم)", "الخمسة عشر موضعاً."),
        Triple("آية الدين", "ك_آ:[129 الى 200]", "البحث بعدد كلمات الآية."),
    ) + listOf(
        "الآية الأكثر ذكراً لاسم الجلالة (الله)" to "(ج_آ:7) و >الله",
        "أطول آية في القرآن الكريم (آية الدَّيْن)" to "(ح_آ:[400 الى 900])",
        "أطول كلمة في القرآن الكريم" to "فأسقيناكموه",
        "السور التي عدد آياتها أكثر من 200 آية" to "آ_س:[200 الى 286] و رقم_الآية:200",
        "أول آية أمرت بالسجود" to ">سجد",
        "السور التي تحتوي على سجدة واجبة (العزائم)" to "(سجدة:نعم) و نوع_السجدة:واجبة",
        "سور القرآن مرتبة حسب ترتيب النزول" to "رقم_السورة:[1 الى 114] و رقم_الآية:1",
        "السور المدنية في القرآن الكريم" to "نوع_السورة:مدنية و رقم_الآية:1",
        "آيات التوبة والاستغفار" to "(><توب) و (><غفر)",
        "أكثر الأنبياء ذكراً في القرآن الكريم (موسى عليه السلام)" to ">>موسى",
        "نداء الأب لأبنائه (بَنِيَّ / بُنَيَّ)" to "آية_:بَنِيَّ آية_:بُنَيَّ",
        "الحروف المقطعة في أوائل السور" to "الم المص الر المر كهيعص طه طسم طس يس ص حم عسق ق ن",
        "الآيات ذات الكلمة الواحدة وليست حروفاً مقطعة" to "(ك_آ:1) وليس (الم المص الر المر كهيعص طه طسم طس يس ص حم عسق ق ن)",
        "من هم الذين لا يحبهم الله" to "\"لا يحب\"",
        "آيات التحدي والإعجاز في القرآن" to "(فأتوا و *سور*) أو (بمثل و القرآن) أو (فليأتوا و بحديث) أو (فأتوا و بكتاب)",
        "الصلاة في أوائل ما نزل من القرآن" to ">>صلاة",
        "اسم حواء لم يُذكر صراحة وإنما ذُكرت كزوج آدم" to "آدم و *زوج*",
        "الذين لا خوف عليهم ولا هم يحزنون" to "خوف و يحزنون",
        "آيات اللعن والملعونين" to ">لعن",
        "الصبر على البلاء وجزاء الصابرين" to ">>صبر",
        "صفات الذين يحبهم الله" to "يحبكم >الله و يحب وليس لا",
    ).map { Triple(it.first, it.second, "مثال من دليل البحث المتقدم") }
    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { item { Text("دليل البحث المتقدم", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }; items(guides) { guide -> OutlinedCard(Modifier.fillMaxWidth().clickable { select(guide.second) }) { Column(Modifier.padding(12.dp)) { Text(guide.first, fontWeight = FontWeight.Bold); Text(guide.second, color = MaterialTheme.colorScheme.primary); Text(guide.third, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) } } } }
}

private fun matchLabel(type: QuranSearchMatchType) = when(type) { QuranSearchMatchType.EXACT -> "مطابقة تامة"; QuranSearchMatchType.PLAIN -> "بدون تشكيل"; QuranSearchMatchType.IMLAI -> "رسم إملائي"; QuranSearchMatchType.CANONICAL -> "صيغة موحّدة"; QuranSearchMatchType.ALIAS -> "صيغة بديلة"; QuranSearchMatchType.FUZZY -> "تقريب ذكي"; QuranSearchMatchType.RASM -> "تقارب الرسم" }
