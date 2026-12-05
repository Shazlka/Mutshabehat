package com.shazlka.qiraat.core

import com.shazlka.qiraat.reading.ArabicDigits

/**
 * Pure model behind QiraatLegendDialog — exact port of iOS `QiraatLegendSheet.swift`.
 */
enum class QiraatLegendMark(val rowId: String, val shapeWords: String) {
    SOLID_LINE("mark-solid", "خط متصل تحت الكلمة"),
    SEGMENTED_LINE("mark-segmented", "خط مقسَّم إلى أجزاء متساوية تحت الكلمة"),
    PERFORMANCE_LINE("mark-performance", "خط متصل تحت الكلمة، لون الأداء"),
    UNRESOLVED_LINE("mark-unresolved", "خط متصل رمادي تحت الكلمة"),
    DOTTED_LINE("mark-dotted", "خط منقّط تحت الكلمة"),
    FAMILY_DOT("mark-family", "نقطة مملوءة أعلى يسار الكلمة"),
    IMALAH_FILLED("mark-imalah", "نقطة مملوءة أسفل يسار الكلمة"),
    IMALAH_RING("mark-taqlil", "حلقة أسفل يسار الكلمة"),
    RULING_WORD("mark-ruling-word", "نص الكلمة ملوّن بلا خط تحتها");

    companion object {
        fun of(style: VariantStyle): QiraatLegendMark = when (style) {
            VariantStyle.Unresolved -> UNRESOLVED_LINE
            VariantStyle.Performance -> PERFORMANCE_LINE
            is VariantStyle.Single -> SOLID_LINE
            is VariantStyle.MultiReader -> SEGMENTED_LINE
        }

        fun drawn(marks: WordMarks, catalog: QiraatCatalog): List<QiraatLegendMark> = buildList {
            when (val underline = marks.underline) {
                is QiraatUnderline.Solid -> add(
                    when (underline.color) {
                        catalog.performanceColor -> PERFORMANCE_LINE
                        catalog.unresolvedColor -> UNRESOLVED_LINE
                        else -> SOLID_LINE
                    },
                )
                is QiraatUnderline.Segments -> add(SEGMENTED_LINE)
                null -> add(RULING_WORD)
            }
            if (marks.dottedUnderline != null) add(DOTTED_LINE)
            if (marks.familyDotColor != null) add(FAMILY_DOT)
            marks.imalahDot?.let { add(if (it.filled) IMALAH_FILLED else IMALAH_RING) }
        }
    }
}

enum class QiraatLegendGroup { MARKS, READERS, USUL }

data class QiraatLegendCategory(
    val code: String,
    val nameAr: String,
    val color: String,
) {
    val id: String get() = "$code|$color"
}

data class QiraatLegendSampleWord(
    val text: String,
    val surah: Int,
    val ayah: Int,
    val colors: List<String> = emptyList(),
    val textColor: String? = null,
)

data class QiraatLegendEntry(
    val id: String,
    val group: QiraatLegendGroup,
    val mark: QiraatLegendMark,
    val colors: List<String>,
    val textColor: String?,
    val title: String,
    val explanation: String,
    val isNarrator: Boolean,
    val sampleWord: String? = null,
) {
    fun withSample(sample: QiraatLegendSampleWord?): QiraatLegendEntry {
        if (sample == null) return this
        val place = "${ArabicDigits.formatWhole(sample.surah.toLong())}:${ArabicDigits.formatWhole(sample.ayah.toLong())}"
        return copy(
            sampleWord = sample.text,
            colors = if (sample.colors.isNotEmpty()) sample.colors else colors,
            textColor = if (sample.colors.isNotEmpty()) sample.textColor else textColor,
            explanation = "$explanation مثال في المصحف: $place",
        )
    }

    val accessibilityLabel: String get() = "${mark.shapeWords}. $title. $explanation"
}

data class QiraatLegendScanResult(
    val categories: List<QiraatLegendCategory>,
    val sampleWords: Map<String, QiraatLegendSampleWord>,
)

object QiraatLegend {
    const val IMALAH_CATEGORY = "IMALAH_TAQLIL"
    private val usulMarks = setOf(
        QiraatLegendMark.DOTTED_LINE,
        QiraatLegendMark.FAMILY_DOT,
        QiraatLegendMark.IMALAH_FILLED,
        QiraatLegendMark.IMALAH_RING,
        QiraatLegendMark.RULING_WORD,
    )

    fun entries(
        catalog: QiraatCatalog,
        usulCategories: List<QiraatLegendCategory> = emptyList(),
        sampleWords: Map<String, QiraatLegendSampleWord> = emptyMap(),
        hidesUsul: Boolean = false,
    ): List<QiraatLegendEntry> {
        val readers = catalog.readers.sortedBy { it.sortOrder }
        val familyColor = usulCategories.firstOrNull()?.color ?: catalog.multiReaderColor
        val imalahColor = usulCategories.firstOrNull { it.code == IMALAH_CATEGORY }?.color ?: familyColor
        val rows = mutableListOf<QiraatLegendEntry>()

        rows += QiraatLegendEntry(
            id = "mark-solid",
            group = QiraatLegendGroup.MARKS,
            mark = QiraatLegendMark.SOLID_LINE,
            colors = readers.firstOrNull()?.let { listOf(it.color) }.orEmpty(),
            textColor = readers.firstOrNull()?.color,
            title = "خط متصل تحت الكلمة",
            explanation = "قارئ أو راوٍ واحد على الكلمة. الألوان في القسم التالي.",
            isNarrator = false,
        )
        rows += QiraatLegendEntry(
            id = "mark-segmented",
            group = QiraatLegendGroup.MARKS,
            mark = QiraatLegendMark.SEGMENTED_LINE,
            colors = readers.take(3).map { it.color },
            textColor = catalog.multiReaderColor,
            title = "خط مقسَّم",
            explanation = "أكثر من إمام على الكلمة: قطعة متساوية لكل إمام بترتيب القرّاء، والنص بلون مشترك.",
            isNarrator = false,
        )
        rows += QiraatLegendEntry(
            id = "mark-performance",
            group = QiraatLegendGroup.MARKS,
            mark = QiraatLegendMark.PERFORMANCE_LINE,
            colors = listOf(catalog.performanceColor),
            textColor = catalog.performanceColor,
            title = "خط بلون الأداء",
            explanation = "الاختلاف في طريقة القراءة فقط، والرسم كما هو في المصحف.",
            isNarrator = false,
        )
        rows += QiraatLegendEntry(
            id = "mark-unresolved",
            group = QiraatLegendGroup.MARKS,
            mark = QiraatLegendMark.UNRESOLVED_LINE,
            colors = listOf(catalog.unresolvedColor),
            textColor = catalog.unresolvedColor,
            title = "خط رمادي",
            explanation = "القارئ غير معروف بعد في بيانات الكلمة، فلا يُنسب الخط إلى أحد.",
            isNarrator = false,
        )
        rows += QiraatLegendEntry(
            id = "mark-dotted",
            group = QiraatLegendGroup.MARKS,
            mark = QiraatLegendMark.DOTTED_LINE,
            colors = listOf(familyColor),
            textColor = null,
            title = "خط منقّط تحت الكلمة",
            explanation = "ذو وجهين: لقارئ أو راوٍ وجه ثانٍ جائز («بخلف عنه»)، بلونه، وبلون الباب في الأصول.",
            isNarrator = false,
        )
        rows += QiraatLegendEntry(
            id = "mark-family",
            group = QiraatLegendGroup.MARKS,
            mark = QiraatLegendMark.FAMILY_DOT,
            colors = listOf(familyColor),
            textColor = null,
            title = "نقطة أعلى يسار الكلمة",
            explanation = "أكثر من باب من أبواب الأصول على الكلمة، بلون أول حكم عليها.",
            isNarrator = false,
        )
        rows += QiraatLegendEntry(
            id = "mark-imalah",
            group = QiraatLegendGroup.MARKS,
            mark = QiraatLegendMark.IMALAH_FILLED,
            colors = listOf(imalahColor),
            textColor = null,
            title = "نقطة مملوءة أسفل يسار الكلمة",
            explanation = "إمالة في باب الممال والمقلل، بلون هذا الباب.",
            isNarrator = false,
        )
        rows += QiraatLegendEntry(
            id = "mark-taqlil",
            group = QiraatLegendGroup.MARKS,
            mark = QiraatLegendMark.IMALAH_RING,
            colors = listOf(imalahColor),
            textColor = null,
            title = "حلقة أسفل يسار الكلمة",
            explanation = "تقليل بلا إمالة في باب الممال والمقلل، بلون هذا الباب.",
            isNarrator = false,
        )
        rows += QiraatLegendEntry(
            id = "mark-ruling-word",
            group = QiraatLegendGroup.MARKS,
            mark = QiraatLegendMark.RULING_WORD,
            colors = listOf(familyColor),
            textColor = familyColor,
            title = "كلمة بلون الباب",
            explanation = "حكم من أبواب الأصول بلا اختلاف في الرسم: يلوّن نص الكلمة بلا خط تحتها.",
            isNarrator = false,
        )

        for (reader in readers) {
            rows += QiraatLegendEntry(
                id = "reader-${reader.id}",
                group = QiraatLegendGroup.READERS,
                mark = QiraatLegendMark.SOLID_LINE,
                colors = listOf(reader.color),
                textColor = reader.color,
                title = "الإمام ${reader.nameArShort}",
                explanation = "يُلوَّن الخط ونص الكلمة بلونه إذا ذُكر راوياه معًا، أو قطعةً من الخط المقسَّم.",
                isNarrator = false,
            )
            for (narrator in catalog.narrators(reader.id)) {
                rows += QiraatLegendEntry(
                    id = "narrator-${narrator.id}",
                    group = QiraatLegendGroup.READERS,
                    mark = QiraatLegendMark.SOLID_LINE,
                    colors = listOf(narrator.color),
                    textColor = narrator.color,
                    title = "الراوي ${narrator.nameAr}",
                    explanation = "يُلوَّن بلونه إذا ذُكر وحده دون زميله من الإمام نفسه.",
                    isNarrator = true,
                )
            }
        }

        if (hidesUsul) {
            return rows
                .filterNot { it.group == QiraatLegendGroup.MARKS && it.mark in usulMarks }
                .map { it.withSample(sampleWords[it.id]) }
        }

        for (category in usulCategories) {
            rows += QiraatLegendEntry(
                id = "usul-${category.id}",
                group = QiraatLegendGroup.USUL,
                mark = QiraatLegendMark.RULING_WORD,
                colors = listOf(category.color),
                textColor = category.color,
                title = category.nameAr,
                explanation = "حكم أصولي على الكلمة: يلوّن نصها إن لم يكن فيها اختلاف قراءة، وتُرسم به النقطة والخط المنقّط.",
                isNarrator = false,
            )
        }
        return rows.map { it.withSample(sampleWords[it.id]) }
    }

    fun sampleWords(pages: Iterable<QiraatPageData>, catalog: QiraatCatalog): Map<String, QiraatLegendSampleWord> {
        val collector = SampleWordCollector(catalog)
        for (page in pages) collector.add(page)
        return collector.words()
    }

    fun usulCategories(pages: Iterable<QiraatPageData>): List<QiraatLegendCategory> {
        val seen = LinkedHashSet<QiraatLegendCategory>()
        for (page in pages) {
            for (ruling in page.rulings) {
                if (ruling.wordAnchored) {
                    seen.add(QiraatLegendCategory(ruling.category, ruling.categoryAr, ruling.color))
                }
            }
        }
        return seen.toList()
    }

    fun scan(store: QiraatStore): QiraatLegendScanResult {
        val pages = store.allPages()
        val collector = SampleWordCollector(store.catalog)
        val seen = LinkedHashSet<QiraatLegendCategory>()
        for (page in pages) {
            collector.add(page)
            for (ruling in page.rulings) {
                if (ruling.wordAnchored) {
                    seen.add(QiraatLegendCategory(ruling.category, ruling.categoryAr, ruling.color))
                }
            }
        }
        return QiraatLegendScanResult(seen.toList(), collector.words())
    }
}

private val QiraatRuling.isSingleWord: Boolean
    get() = startToken == endToken && (endAyah ?: ayah) == ayah

private class SampleWordCollector(private val catalog: QiraatCatalog) {
    private data class Candidate(
        val word: QiraatLegendSampleWord,
        val verified: Boolean,
        val letters: Int,
        val order: Int,
        val rank: Int,
    )

    private data class Spot(val surah: Int, val ayah: Int, val token: Int)

    private val candidates = HashMap<String, MutableList<Candidate>>()
    private val usulKeys = mutableListOf<String>()
    private var order = 0

    fun add(page: QiraatPageData) {
        addAuthorities(page)
        addMarksAndUsul(page)
    }

    private fun put(key: String, word: QiraatLegendSampleWord, verified: Boolean, rank: Int) {
        order += 1
        candidates.getOrPut(key) { mutableListOf() }.add(
            Candidate(word, verified, bareLetters(word.text).length, order, rank),
        )
    }

    private fun addAuthorities(page: QiraatPageData) {
        for (variant in page.variants) {
            if (variant.startToken != variant.endToken || variant.hafsText == variant.variantText) continue
            val text = cleaned(variant.hafsText) ?: continue
            val word = QiraatLegendSampleWord(text, variant.surah, variant.ayah)
            val verified = isVerified(variant.verificationStatus)
            val known = variant.readingIds.filter { catalog.narrator(it) != null }.toSet()
            val exclusive = owner(variant.readingIds)
            val exclusiveKey = exclusive?.let { if (catalog.reader(it) != null) "reader-$it" else "narrator-$it" }
            if (exclusiveKey != null) put(exclusiveKey, word, verified, rank = 0)
            if (known.isEmpty()) continue
            for (id in known) {
                if ("narrator-$id" != exclusiveKey) put("narrator-$id", word, verified, rank = known.size)
            }
            for (reader in known.mapNotNull { catalog.readerId(it) }.toSet()) {
                if ("reader-$reader" != exclusiveKey) put("reader-$reader", word, verified, rank = known.size)
            }
            if (QiraatCompare.HAFS_READING_ID !in known) {
                put("narrator-${QiraatCompare.HAFS_READING_ID}", word, verified, rank = 10 + known.size)
            }
        }
    }

    private fun owner(readingIds: List<String>): String? {
        val ids = readingIds.toSet()
        if (ids.isEmpty() || !ids.all { catalog.narrator(it) != null }) return null
        if (ids.size == 1) return ids.first()
        val readers = ids.mapNotNull { catalog.readerId(it) }.toSet()
        if (readers.size != 1) return null
        val reader = readers.first()
        return if (ids == catalog.narrators(reader).map { it.id }.toSet()) reader else null
    }

    private fun addMarksAndUsul(page: QiraatPageData) {
        val marks = QiraatMarks(catalog, page)
        val anchored = page.rulings.filter { it.wordAnchored }

        val texts = HashMap<Spot, Pair<String, Boolean>>()
        val spots = mutableListOf<Spot>()
        fun note(spot: Spot, raw: String, status: String) {
            if (texts.containsKey(spot)) return
            val text = cleaned(raw) ?: return
            texts[spot] = text to isVerified(status)
            spots += spot
        }
        for (variant in page.variants) {
            if (variant.startToken == variant.endToken) {
                note(Spot(variant.surah, variant.ayah, variant.startToken), variant.hafsText, variant.verificationStatus)
            }
        }
        for (ruling in anchored) {
            if (ruling.isSingleWord) {
                note(Spot(ruling.surah, ruling.ayah, ruling.startToken), ruling.baseText, ruling.verificationStatus)
            }
        }

        for (spot in spots) {
            val allSingleVariants = marks.variants(spot.surah, spot.ayah, spot.token).all { it.startToken == it.endToken }
            val allSingleRulings = anchored.filter { it.touches(spot.surah, spot.ayah, spot.token) }.all { it.isSingleWord }
            if (!allSingleVariants || !allSingleRulings) continue
            val wordMarks = marks.wordMarks(spot.surah, spot.ayah, spot.token, QiraatFilter.All) ?: continue
            val (text, verified) = texts[spot] ?: continue
            val drawn = QiraatLegendMark.drawn(wordMarks, catalog)
            for (mark in drawn) {
                val (colors, textColor) = colours(mark, wordMarks) ?: continue
                put(
                    mark.rowId,
                    QiraatLegendSampleWord(text, spot.surah, spot.ayah, colors, textColor),
                    verified,
                    rank = drawn.size - 1,
                )
            }
        }

        for (ruling in anchored) {
            if (!ruling.isSingleWord) continue
            val text = cleaned(ruling.baseText) ?: continue
            val key = "usul-${QiraatLegendCategory(ruling.category, ruling.categoryAr, ruling.color).id}"
            if (!candidates.containsKey(key)) usulKeys += key
            put(key, QiraatLegendSampleWord(text, ruling.surah, ruling.ayah), isVerified(ruling.verificationStatus), rank = 0)
        }
    }

    private fun colours(mark: QiraatLegendMark, marks: WordMarks): Pair<List<String>, String?>? = when (mark) {
        QiraatLegendMark.SOLID_LINE, QiraatLegendMark.PERFORMANCE_LINE, QiraatLegendMark.UNRESOLVED_LINE ->
            (marks.underline as? QiraatUnderline.Solid)?.let { listOf(it.color) to marks.textColor }
        QiraatLegendMark.SEGMENTED_LINE ->
            (marks.underline as? QiraatUnderline.Segments)?.let { it.colors to marks.textColor }
        QiraatLegendMark.DOTTED_LINE -> when (val dotted = marks.dottedUnderline) {
            is QiraatUnderline.Solid -> listOf(dotted.color) to null
            is QiraatUnderline.Segments -> dotted.colors to null
            null -> null
        }
        QiraatLegendMark.FAMILY_DOT -> marks.familyDotColor?.let { listOf(it) to null }
        QiraatLegendMark.IMALAH_FILLED, QiraatLegendMark.IMALAH_RING -> marks.imalahDot?.let { listOf(it.color) to null }
        QiraatLegendMark.RULING_WORD -> listOf(marks.textColor) to marks.textColor
    }

    fun words(): Map<String, QiraatLegendSampleWord> {
        val taken = HashSet<String>()
        val result = HashMap<String, QiraatLegendSampleWord>()
        fun take(key: String, exclusiveOnly: Boolean = false) {
            if (result.containsKey(key)) return
            val best = candidates[key].orEmpty()
                .filter { bareLetters(it.word.text) !in taken && (!exclusiveOnly || it.rank == 0) }
                .minWithOrNull(
                    compareBy<Candidate>(
                        { it.rank },
                        { !it.verified },
                        { kotlin.math.abs(it.letters - 5) },
                        { it.order },
                    ),
                ) ?: return
            taken += bareLetters(best.word.text)
            result[key] = best.word
        }
        val authorities = catalog.readers.sortedBy { it.sortOrder }.flatMap { reader ->
            listOf("reader-${reader.id}") + catalog.narrators(reader.id).map { "narrator-${it.id}" }
        }
        for (key in authorities) take(key, exclusiveOnly = true)
        for (key in authorities) take(key)
        for (key in usulKeys) take(key)
        for (mark in QiraatLegendMark.entries) take(mark.rowId)
        return result
    }

    companion object {
        private fun isVerified(status: String) = status == "VERIFIED" || status == "PUBLISHED"

        fun cleaned(text: String): String? {
            val kept = text.codePoints().toArray().filter { cp ->
                cp !in 0x06D6..0x06DB && cp != 0x06DE && cp != 0x06E9
            }.toMutableList()
            while (kept.isNotEmpty() && (kept.last() == 0x06E2 || kept.last() == 0x06ED)) {
                kept.removeAt(kept.lastIndex)
            }
            val word = String(kept.toIntArray(), 0, kept.size).trim()
            return if (word.isEmpty() || word.any { it.isWhitespace() }) null else word
        }

        fun bareLetters(text: String): String = buildString {
            text.forEach { ch ->
                val type = Character.getType(ch)
                if (type == Character.NON_SPACING_MARK.toInt() || ch.code == 0x0640) return@forEach
                append(if (ch.code == 0x0671) '\u0627' else ch)
            }
        }
    }
}
