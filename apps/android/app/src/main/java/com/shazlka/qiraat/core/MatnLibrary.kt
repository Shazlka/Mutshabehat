package com.shazlka.qiraat.core

import android.content.res.AssetManager
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.text.BreakIterator
import java.text.Normalizer
import java.util.Locale

@Serializable enum class QiraatMatn { @SerialName("shatibiyyah") SHATIBIYYAH, @SerialName("durrah") DURRAH, @SerialName("tayyibah") TAYYIBAH;
    val labelAr get() = when (this) { SHATIBIYYAH -> "الشاطبية"; DURRAH -> "الدرة"; TAYYIBAH -> "طيبة النشر" }
    val serialName get() = when (this) { SHATIBIYYAH -> "shatibiyyah"; DURRAH -> "durrah"; TAYYIBAH -> "tayyibah" }
    val readerIds: Set<String> get() = when (this) {
        SHATIBIYYAH -> setOf("Q01", "Q02", "Q03", "Q04", "Q05", "Q06", "Q07")
        DURRAH -> setOf("Q08", "Q09", "Q10")
        TAYYIBAH -> setOf("Q01", "Q02", "Q03", "Q04", "Q05", "Q06", "Q07", "Q08", "Q09", "Q10")
    }
    fun scope(catalog: QiraatCatalog): Set<String> {
        val readers = readerIds
        return catalog.narrators.filter { it.readerId in readers }.map { it.id }.toSet()
    }
}
@Serializable data class MatnVerse(val number: Int, val lines: List<String>, val printedPage: String? = null, val pageId: Int? = null)
@Serializable data class MatnChapter(val title: String, val farsh: Boolean, val verses: List<MatnVerse>)
@Serializable data class MatnWork(val work: QiraatMatn, val title: String, val author: String, val bookId: Int? = null, val chapters: List<MatnChapter>) { val verseCount get() = chapters.sumOf { it.verses.size } }
@Serializable private data class MatnFile(val schemaVersion: Int, val works: List<MatnWork>)
data class MatnSearchHit(val work: QiraatMatn, val chapter: String, val verse: MatnVerse)

@Serializable enum class MatnSymbolKind { @SerialName("reader") READER, @SerialName("narrator") NARRATOR, @SerialName("group") GROUP }
@Serializable enum class MatnSymbolStatus { @SerialName("extracted") EXTRACTED, @SerialName("reviewed") REVIEWED, @SerialName("verified") VERIFIED }
@Serializable enum class MatnSymbolMethod { @SerialName("hand") HAND, @SerialName("match") MATCH }
@Serializable enum class MatnSymbolOrigin { @SerialName("symbol") SYMBOL, @SerialName("assignment") ASSIGNMENT }

data class MatnSymbolDefinition(
    val work: QiraatMatn,
    val symbol: String,
    val kind: MatnSymbolKind,
    val readingIds: List<String>,
    val namesAr: String,
    val readerAr: String?,
    val definedIn: String,
) {
    val key: String get() = MatnSymbols.key(symbol)
}

object MatnSymbols {
    private data class ReaderRow(val id: String, val name: String, val first: String, val second: String)

    private val readers = listOf(
        ReaderRow("Q01", "نافع", "قالون", "ورش"),
        ReaderRow("Q02", "ابن كثير", "البزي", "قنبل"),
        ReaderRow("Q03", "أبو عمرو", "الدوري عن أبي عمرو", "السوسي"),
        ReaderRow("Q04", "ابن عامر", "هشام", "ابن ذكوان"),
        ReaderRow("Q05", "عاصم", "شعبة", "حفص"),
        ReaderRow("Q06", "حمزة", "خلف عن حمزة", "خلاد"),
        ReaderRow("Q07", "الكسائي", "أبو الحارث", "الدوري عن الكسائي"),
        ReaderRow("Q08", "أبو جعفر", "ابن وردان", "ابن جماز"),
        ReaderRow("Q09", "يعقوب", "رويس", "روح"),
        ReaderRow("Q10", "خلف العاشر", "إسحاق", "إدريس"),
    )

    const val SHARED_COLOR_HEX = "#3F6212"

    val fallbackColors: Map<String, String> = mapOf(
        "Q01" to "#2563EB", "Q02" to "#7C3AED", "Q03" to "#059669", "Q04" to "#D97706", "Q05" to "#DC2626",
        "Q06" to "#4F46E5", "Q07" to "#0D9488", "Q08" to "#9333EA", "Q09" to "#0284C7", "Q10" to "#E11D48",
    )

    fun authorityPills(authorityIds: List<String>, catalog: QiraatCatalog? = null): List<AuthorityPill> {
        if (catalog != null) return rollupAuthorityPills(authorityIds, catalog)
        val narratorsByReader = mutableMapOf<String, MutableSet<String>>()
        val explicitReaders = mutableSetOf<String>()
        for (id in authorityIds) {
            if (id.isEmpty()) continue
            if ('-' in id) {
                narratorsByReader.getOrPut(id.substringBefore('-')) { mutableSetOf() }.add(id)
            } else {
                explicitReaders.add(id)
            }
        }
        return buildList {
            for (r in readers) {
                val present = narratorsByReader[r.id].orEmpty()
                val color = fallbackColors[r.id] ?: "#7C3AED"
                if (r.id in explicitReaders || present.size >= 2) {
                    add(AuthorityPill(r.id, "الإمام ${r.name}", color, AuthorityPill.Kind.READER))
                } else {
                    if ("${r.id}-R01" in present) add(AuthorityPill("${r.id}-R01", "الراوي ${r.first}", color, AuthorityPill.Kind.NARRATOR))
                    if ("${r.id}-R02" in present) add(AuthorityPill("${r.id}-R02", "الراوي ${r.second}", color, AuthorityPill.Kind.NARRATOR))
                }
            }
        }
    }

    private fun letters(work: QiraatMatn, triples: List<Pair<Int, String>>, definedIn: String): List<MatnSymbolDefinition> =
        triples.flatMap { (readerIdx, letters) ->
            val r = readers[readerIdx]
            val l = letters.map { it.toString() }
            listOf(
                MatnSymbolDefinition(work, l[0], MatnSymbolKind.READER, listOf(r.id), r.name, null, definedIn),
                MatnSymbolDefinition(work, l[1], MatnSymbolKind.NARRATOR, listOf("${r.id}-R01"), r.first, r.name, definedIn),
                MatnSymbolDefinition(work, l[2], MatnSymbolKind.NARRATOR, listOf("${r.id}-R02"), r.second, r.name, definedIn),
            )
        }

    private fun group(work: QiraatMatn, symbol: String, ids: List<String>, names: String, verses: String) =
        MatnSymbolDefinition(work, symbol, MatnSymbolKind.GROUP, ids, names, null, verses)

    val shatibiyyah: List<MatnSymbolDefinition> =
        letters(QiraatMatn.SHATIBIYYAH, listOf(0 to "أبج", 1 to "دهز", 2 to "حطي", 3 to "كلم", 4 to "نصع", 5 to "فضق", 6 to "رست"), "٤٥–٤٦") + listOf(
            group(QiraatMatn.SHATIBIYYAH, "ث", listOf("Q05", "Q06", "Q07"), "الكوفيون: عاصم وحمزة والكسائي", "٤٩"),
            group(QiraatMatn.SHATIBIYYAH, "خ", listOf("Q02", "Q03", "Q04", "Q05", "Q06", "Q07"), "السبعة غير نافع", "٤٩–٥٠"),
            group(QiraatMatn.SHATIBIYYAH, "ذ", listOf("Q04", "Q05", "Q06", "Q07"), "الكوفيون وابن عامر", "٥٠"),
            group(QiraatMatn.SHATIBIYYAH, "ظ", listOf("Q02", "Q05", "Q06", "Q07"), "الكوفيون وابن كثير", "٥١"),
            group(QiraatMatn.SHATIBIYYAH, "غ", listOf("Q03", "Q05", "Q06", "Q07"), "الكوفيون وأبو عمرو", "٥١"),
            group(QiraatMatn.SHATIBIYYAH, "ش", listOf("Q06", "Q07"), "حمزة والكسائي", "٥٢"),
            group(QiraatMatn.SHATIBIYYAH, "صحبة", listOf("Q06", "Q07", "Q05-R01"), "حمزة والكسائي وشعبة", "٥٢"),
            group(QiraatMatn.SHATIBIYYAH, "صحاب", listOf("Q06", "Q07", "Q05-R02"), "حمزة والكسائي وحفص", "٥٣"),
            group(QiraatMatn.SHATIBIYYAH, "عم", listOf("Q01", "Q04"), "نافع وابن عامر", "٥٣"),
            group(QiraatMatn.SHATIBIYYAH, "سما", listOf("Q01", "Q02", "Q03"), "نافع وابن كثير وأبو عمرو", "٥٣–٥٤"),
            group(QiraatMatn.SHATIBIYYAH, "حق", listOf("Q02", "Q03"), "ابن كثير وأبو عمرو", "٥٤"),
            group(QiraatMatn.SHATIBIYYAH, "نفر", listOf("Q02", "Q03", "Q04"), "ابن كثير وأبو عمرو وابن عامر", "٥٤"),
            group(QiraatMatn.SHATIBIYYAH, "حرمي", listOf("Q01", "Q02"), "نافع وابن كثير", "٥٥"),
            group(QiraatMatn.SHATIBIYYAH, "حصن", listOf("Q01", "Q05", "Q06", "Q07"), "نافع والكوفيون", "٥٥"),
        )

    val durrah: List<MatnSymbolDefinition> =
        letters(QiraatMatn.DURRAH, listOf(7 to "أبج", 8 to "حطي", 9 to "فضق"), "٥–٨")

    val tayyibah: List<MatnSymbolDefinition> =
        letters(QiraatMatn.TAYYIBAH, listOf(0 to "أبج", 1 to "دهز", 2 to "حطي", 3 to "كلم", 4 to "نصع", 5 to "فضق", 6 to "رست", 7 to "ثخذ", 8 to "ظغش"), "٣٦–٣٨") + listOf(
            group(QiraatMatn.TAYYIBAH, "كفى", listOf("Q05", "Q06", "Q07", "Q10"), "الكوفيون: عاصم وحمزة والكسائي وخلف العاشر", "٤٢"),
            group(QiraatMatn.TAYYIBAH, "شفا", listOf("Q06", "Q07", "Q10"), "حمزة والكسائي وخلف العاشر", "٤٢"),
            group(QiraatMatn.TAYYIBAH, "صحب", listOf("Q06", "Q07", "Q10", "Q05-R02"), "حمزة والكسائي وخلف العاشر وحفص", "٤٣"),
            group(QiraatMatn.TAYYIBAH, "صحبة", listOf("Q06", "Q07", "Q10", "Q05-R01"), "حمزة والكسائي وخلف العاشر وشعبة", "٤٣"),
            group(QiraatMatn.TAYYIBAH, "صفا", listOf("Q10", "Q05-R01"), "خلف العاشر وشعبة", "٤٣–٤٤"),
            group(QiraatMatn.TAYYIBAH, "فتى", listOf("Q06", "Q10"), "حمزة وخلف العاشر", "٤٤"),
            group(QiraatMatn.TAYYIBAH, "رضى", listOf("Q06", "Q07"), "حمزة والكسائي", "٤٤"),
            group(QiraatMatn.TAYYIBAH, "روى", listOf("Q07", "Q10"), "الكسائي وخلف العاشر", "٤٥"),
            group(QiraatMatn.TAYYIBAH, "ثوى", listOf("Q08", "Q09"), "أبو جعفر ويعقوب", "٤٥"),
            group(QiraatMatn.TAYYIBAH, "مدا", listOf("Q01", "Q08"), "المدنيان: نافع وأبو جعفر", "٤٦"),
            group(QiraatMatn.TAYYIBAH, "حما", listOf("Q03", "Q09"), "البصريان: أبو عمرو ويعقوب", "٤٦"),
            group(QiraatMatn.TAYYIBAH, "سما", listOf("Q01", "Q08", "Q02", "Q03", "Q09"), "نافع وأبو جعفر وابن كثير وأبو عمرو ويعقوب", "٤٦"),
            group(QiraatMatn.TAYYIBAH, "حق", listOf("Q02", "Q03", "Q09"), "ابن كثير وأبو عمرو ويعقوب", "٤٧"),
            group(QiraatMatn.TAYYIBAH, "حرم", listOf("Q01", "Q08", "Q02"), "نافع وأبو جعفر وابن كثير", "٤٧"),
            group(QiraatMatn.TAYYIBAH, "عم", listOf("Q01", "Q08", "Q04"), "نافع وأبو جعفر وابن عامر", "٤٧"),
            group(QiraatMatn.TAYYIBAH, "حبر", listOf("Q02", "Q03"), "ابن كثير وأبو عمرو", "٤٨"),
            group(QiraatMatn.TAYYIBAH, "كنز", listOf("Q05", "Q06", "Q07", "Q10", "Q04"), "الكوفيون وابن عامر", "٤٨"),
        )

    fun definitions(work: QiraatMatn): List<MatnSymbolDefinition> = when (work) {
        QiraatMatn.SHATIBIYYAH -> shatibiyyah
        QiraatMatn.DURRAH -> durrah
        QiraatMatn.TAYYIBAH -> tayyibah
    }

    private val byKey: Map<QiraatMatn, Map<String, MatnSymbolDefinition>> = QiraatMatn.entries.associateWith { work ->
        buildMap {
            for (def in definitions(work)) putIfAbsent(def.key, def)
        }
    }

    fun definition(work: QiraatMatn, symbol: String): MatnSymbolDefinition? {
        byKey[work]?.get(key(symbol))?.let { return it }
        val targetWordKey = wordKey(symbol)
        return definitions(work).firstOrNull { it.key.length > 1 && wordKey(it.symbol) == targetWordKey }
    }

    fun wordKey(text: String): String {
        var letters = key(text)
        fun dropAlef() {
            if (letters.length > 2 && letters.endsWith("ا")) letters = letters.dropLast(1)
        }
        dropAlef()
        if (letters.length > 1 && letters.endsWith("ي")) letters = letters.dropLast(1) + "ا"
        dropAlef()
        return letters
    }

    fun key(text: String): String = buildString {
        text.forEach { ch ->
            when (ch.code) {
                0x0623, 0x0625, 0x0622, 0x0671 -> append('ا')
                0x0649 -> append('ي')
                0x0629 -> append('ه')
                0x0640, in 0x064B..0x065F, 0x0670, in 0x06D6..0x06ED -> Unit
                else -> if (!ch.isWhitespace()) append(ch)
            }
        }
    }
}

@Serializable data class MatnSymbolAnnotation(
    val work: QiraatMatn, val verse: Int, val line: Int, val start: Int, val end: Int, val text: String,
    val symbol: String, val kind: MatnSymbolKind, val readingIds: List<String>, val note: String = "",
    val source: String = "", val status: MatnSymbolStatus,
    val method: MatnSymbolMethod = MatnSymbolMethod.HAND,
    val origin: MatnSymbolOrigin = MatnSymbolOrigin.SYMBOL,
) {
    val id: String get() = "${work.serialName}-$verse-$line-$start"
    val isAssignment: Boolean get() = origin == MatnSymbolOrigin.ASSIGNMENT
    val definition: MatnSymbolDefinition? get() = MatnSymbols.definition(work, symbol)
    val symbolDefinition: MatnSymbolDefinition? get() = if (isAssignment) null else definition

    fun namesAr(catalog: QiraatCatalog? = null): String {
        if (!isAssignment) definition?.let { return it.namesAr }
        return MatnSymbols.authorityPills(readingIds, catalog).joinToString("، ") { it.name }
    }

    val assignmentColorHex: String
        get() {
            val pills = MatnSymbols.authorityPills(readingIds)
            return if (pills.size == 1) pills[0].color else MatnSymbols.SHARED_COLOR_HEX
        }
}

/** A verified symbol's UTF-16 range inside a hemistich, resolved from grapheme offsets. */
data class MatnSymbolSpan(
    val mark: MatnSymbolAnnotation,
    val utf16Start: Int,
    val utf16End: Int,
)
@Serializable private data class SymbolFile(val schemaVersion: Int, val annotations: List<MatnSymbolAnnotation> = emptyList())

@Serializable data class MatnSharhEntry(val text: String, val pages: List<String> = emptyList())
@Serializable data class MatnWorkSharh(val title: String, val author: String, val bookId: Int? = null, val verses: Map<String, MatnSharhEntry>)
@Serializable private data class SharhFile(val schemaVersion: Int, val commentaries: Map<String, MatnWorkSharh>)

class MatnLibrary private constructor(
    val works: List<MatnWork>,
    private val symbols: Map<String, List<MatnSymbolAnnotation>>,
    private val sharh: Map<String, MatnWorkSharh>,
) {
    val isEmpty get() = works.isEmpty()
    val hasSymbols get() = symbols.isNotEmpty()
    fun work(id: QiraatMatn) = works.firstOrNull { it.work == id }
    fun verse(work: QiraatMatn, number: Int): Pair<String, MatnVerse>? = this.work(work)?.chapters?.firstNotNullOfOrNull { chapter -> chapter.verses.firstOrNull { it.number == number }?.let { chapter.title to it } }
    fun symbols(work: QiraatMatn, verse: Int) = symbols["${work.name}:$verse"].orEmpty()
    fun sharh(work: QiraatMatn, verse: Int): Pair<MatnWorkSharh, MatnSharhEntry>? = sharh[work.serialName]?.let { s -> s.verses[verse.toString()]?.let { s to it } }
    fun search(query: String, limit: Int = 200): List<MatnSearchHit> {
        val q = normalize(query)
        if (q.isBlank()) return emptyList()
        val number = query.map { if (it in '٠'..'٩') "٠١٢٣٤٥٦٧٨٩".indexOf(it).digitToChar() else it }.joinToString("").trim().toIntOrNull()
        return works.flatMap { work -> work.chapters.flatMap { chapter -> chapter.verses.mapNotNull { verse ->
            if (number == verse.number || normalize(verse.lines.joinToString(" ")).contains(q)) MatnSearchHit(work.work, chapter.title, verse) else null
        } } }.take(limit)
    }
    companion object {
        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        fun empty(): MatnLibrary = MatnLibrary(emptyList(), emptyMap(), emptyMap())
        fun fromAssets(assets: AssetManager, root: String = "qiraat_mutoon") = fromReader { name -> assets.open("$root/$name").bufferedReader().use { it.readText() } }
        fun fromReader(read: (String) -> String): MatnLibrary = runCatching {
            val file = json.decodeFromString<MatnFile>(read("mutoon.json")); require(file.schemaVersion == 1)
            val symbolRows = runCatching { json.parseToJsonElement(read("mutoon-symbols.json")).jsonObject["annotations"]?.jsonArray.orEmpty() }.getOrDefault(emptyList())
            val decodedSymbols = symbolRows.mapNotNull { runCatching { json.decodeFromJsonElement<MatnSymbolAnnotation>(it) }.getOrNull() }
            val versesByWork = buildMap<QiraatMatn, Map<Int, MatnVerse>> {
                for (w in file.works) {
                    if (w.work !in this) {
                        val byNumber = HashMap<Int, MatnVerse>()
                        for (chapter in w.chapters) {
                            for (verse in chapter.verses) {
                                byNumber.putIfAbsent(verse.number, verse)
                            }
                        }
                        put(w.work, byNumber)
                    }
                }
            }
            val graphemeCache = HashMap<String, List<String>>()
            val validSymbols = decodedSymbols.filter { mark ->
                mark.status == MatnSymbolStatus.VERIFIED && versesByWork[mark.work]?.get(mark.verse)?.lines?.getOrNull(mark.line)?.let { line ->
                    val chars = graphemeCache.getOrPut(line) { graphemes(line) }
                    mark.start >= 0 && mark.end <= chars.size && mark.start < mark.end &&
                        chars.subList(mark.start, mark.end).joinToString("") == mark.text
                } == true
            }.groupBy { "${it.work.name}:${it.verse}" }.mapValues { (_, list) -> list.sortedWith(compareBy({ it.line }, { it.start })) }
            val sharhFile = runCatching { json.decodeFromString<SharhFile>(read("mutoon-sharh.json")) }.getOrNull()
            MatnLibrary(file.works, validSymbols, sharhFile?.takeIf { it.schemaVersion == 1 }?.commentaries.orEmpty())
        }.getOrElse { empty() }

        /** Resolves grapheme-cluster offsets on [line] into UTF-16 [MatnSymbolSpan]s for Compose rendering. */
        fun resolveSymbolSpans(line: String, marks: List<MatnSymbolAnnotation>): List<MatnSymbolSpan> {
            if (marks.isEmpty() || line.isEmpty()) return emptyList()
            val boundaries = graphemeBoundaries(line)
            val count = boundaries.size - 1
            return marks.mapNotNull { mark ->
                if (mark.start < 0 || mark.end <= mark.start || mark.end > count) return@mapNotNull null
                val start = boundaries[mark.start]
                val end = boundaries[mark.end]
                if (start < end && end <= line.length) MatnSymbolSpan(mark, start, end) else null
            }.sortedBy { it.utf16Start }
        }

        internal fun create(
            works: List<MatnWork>,
            symbols: List<MatnSymbolAnnotation> = emptyList(),
            sharh: Map<String, MatnWorkSharh> = emptyMap(),
        ): MatnLibrary = MatnLibrary(
            works = works,
            symbols = symbols.groupBy { "${it.work.name}:${it.verse}" }.mapValues { (_, list) -> list.sortedWith(compareBy({ it.line }, { it.start })) },
            sharh = sharh,
        )

        private fun normalize(text: String) = foldArabic(text).replace('ى', 'ي').replace('ة', 'ه')
        private fun graphemeBoundaries(text: String): List<Int> {
            val iterator = BreakIterator.getCharacterInstance(Locale.ROOT); iterator.setText(text)
            val result = mutableListOf<Int>()
            var pos = iterator.first()
            while (pos != BreakIterator.DONE) {
                result += pos
                pos = iterator.next()
            }
            return result
        }
        private fun graphemes(text: String): List<String> {
            val boundaries = graphemeBoundaries(text)
            return (0 until (boundaries.size - 1).coerceAtLeast(0)).map { i -> text.substring(boundaries[i], boundaries[i + 1]) }
        }
    }
}

sealed interface QiraatReferenceConsistency {
    data object Consistent : QiraatReferenceConsistency
    data class Mismatch(val expected: Set<String>, val named: Set<String>) : QiraatReferenceConsistency
    data object Unknown : QiraatReferenceConsistency
}

@Serializable data class QiraatReference(
    val variantId: String? = null, val variantKey: String, val work: QiraatMatn, val verse: Int? = null,
    val lines: List<String>, val symbolText: String? = null, val side: String, val readingIds: List<String>,
    val printedPage: String? = null, val sourceBookId: Int? = null, val sourceUrl: String? = null,
    val status: String, val note: String? = null,
)
@Serializable private data class ReferenceFile(val schemaVersion: Int, val entries: List<QiraatReference>)
class QiraatReferenceStore private constructor(private val entries: List<QiraatReference>) {
    private val byVariantId: Map<String, List<Int>>
    private val byVariantKey: Map<String, List<Int>>

    init {
        val idMap = HashMap<String, MutableList<Int>>(entries.size)
        val keyMap = HashMap<String, MutableList<Int>>(entries.size)
        entries.forEachIndexed { index, entry ->
            entry.variantId?.let { id -> idMap.getOrPut(id) { mutableListOf() }.add(index) }
            keyMap.getOrPut(entry.variantKey) { mutableListOf() }.add(index)
        }
        byVariantId = idMap
        byVariantKey = keyMap
    }

    fun references(variant: QiraatVariant): List<QiraatReference> {
        val byId = byVariantId[variant.id]
        val byKey = if (variant.isPerformanceOnly) null else byVariantKey[key(variant)]
        val found = when {
            byId == null && byKey == null -> emptyList()
            byKey == null -> byId!!.map { entries[it] }
            byId == null -> byKey.map { entries[it] }
            else -> {
                val merged = ArrayList<QiraatReference>(byId.size + byKey.size)
                var i = 0
                var j = 0
                while (i < byId.size && j < byKey.size) {
                    val a = byId[i]
                    val b = byKey[j]
                    when {
                        a < b -> { merged.add(entries[a]); i++ }
                        b < a -> { merged.add(entries[b]); j++ }
                        else -> { merged.add(entries[a]); i++; j++ }
                    }
                }
                while (i < byId.size) merged.add(entries[byId[i++]])
                while (j < byKey.size) merged.add(entries[byKey[j++]])
                merged
            }
        }
        return found.withIndex().sortedWith(
            compareBy<IndexedValue<QiraatReference>>(
                { it.value.work.ordinal },
                { it.value.verse ?: Int.MAX_VALUE },
                { it.index },
            ),
        ).map { it.value }
    }

    /** Does the work name the same readers as the variant's own data? Both sides are cut to the work's scope. */
    fun consistency(reference: QiraatReference, variant: QiraatVariant, catalog: QiraatCatalog): QiraatReferenceConsistency {
        val scope = reference.work.scope(catalog)
        val named = mutableSetOf<String>()
        for (id in reference.readingIds) {
            if (catalog.reader(id) != null) named.addAll(catalog.narrators(id).map { it.id })
            else named.add(id)
        }
        named.retainAll(scope)
        if (named.isEmpty()) return QiraatReferenceConsistency.Unknown
        val variantSet = variant.readingIds.toSet().intersect(scope)
        val expected = if (reference.side == "variant") variantSet else scope - variantSet
        val matches = if (reference.work == QiraatMatn.DURRAH) expected.containsAll(named) else named == expected
        return if (matches) QiraatReferenceConsistency.Consistent else QiraatReferenceConsistency.Mismatch(expected, named)
    }

    val count get() = entries.size
    val isEmpty get() = entries.isEmpty()
    companion object {
        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        fun empty() = QiraatReferenceStore(emptyList())
        fun of(entries: List<QiraatReference>) = QiraatReferenceStore(entries)
        fun key(variant: QiraatVariant) =
            "${variant.surah}:${variant.ayah}:${variant.startToken}-${variant.endToken}:${Normalizer.normalize(variant.variantText, Normalizer.Form.NFC)}"
        fun fromAssets(assets: AssetManager, root: String = "qiraat_references") = fromReader { name -> assets.open("$root/$name").bufferedReader().use { it.readText() } }
        fun fromReader(read: (String) -> String) = runCatching {
            val file = json.decodeFromString<ReferenceFile>(read("references.json"))
            QiraatReferenceStore(file.entries.takeIf { file.schemaVersion == 1 }.orEmpty())
        }.getOrElse { empty() }
    }
}
