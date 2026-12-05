package com.shazlka.qiraat.core

import java.util.stream.IntStream
import android.content.res.AssetManager
import kotlinx.serialization.json.Json
import java.io.Closeable
import java.util.LinkedHashMap

data class QiraatUsulCategory(val code: String, val nameAr: String, val color: String)

/** Offline loader for the same catalog/page JSON snapshot used by iOS. */
class QiraatStore private constructor(
    private val readText: (String) -> String,
    capacity: Int = 16,
) : Closeable {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    val catalog: QiraatCatalog = json.decodeFromString(readText("catalog.json"))
    private val pages = object : LinkedHashMap<Int, QiraatPageData>(capacity, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, QiraatPageData>?) = size > capacity
    }
    @Volatile var hidesUsul = false
    @Volatile var hiddenUsulCategories: Set<String> = emptySet()

    @Synchronized
    fun page(number: Int): QiraatPageData? {
        if (number !in 1..MUSHAF_PAGE_COUNT) return null
        val raw = pages[number] ?: decode(number)?.also { if (it.pageNumber == number) pages[number] = it } ?: return null
        return visible(raw)
    }

    /** Every page, decoded once and in parallel without going through the small page cache; for whole-Mushaf indexes. */
    fun allPages(): List<QiraatPageData> {
        val loaded = arrayOfNulls<QiraatPageData>(MUSHAF_PAGE_COUNT)
        IntStream.rangeClosed(1, MUSHAF_PAGE_COUNT).parallel().forEach { loaded[it - 1] = decode(it)?.let(::visible) }
        return loaded.filterNotNull()
    }

    private fun decode(number: Int): QiraatPageData? = runCatching {
        json.decodeFromString<QiraatPageData>(readText("page-%03d.json".format(number)))
    }.getOrNull()

    private fun visible(raw: QiraatPageData): QiraatPageData {
        val hidden = hiddenUsulCategories
        if (!hidesUsul && hidden.isEmpty()) return raw
        return raw.copy(rulings = if (hidesUsul) emptyList() else raw.rulings.filterNot { it.category in hidden })
    }

    fun usulCategories(): List<QiraatUsulCategory> {
        val seen = linkedMapOf<String, QiraatUsulCategory>()
        for (number in 1..MUSHAF_PAGE_COUNT) page(number)?.rulings?.filter { it.wordAnchored }?.forEach {
            seen.putIfAbsent(it.category, QiraatUsulCategory(it.category, it.categoryAr, it.color))
        }
        return seen.values.toList()
    }

    override fun close() = synchronized(this) { pages.clear() }

    companion object {
        fun fromAssets(assets: AssetManager, root: String = "qiraat") = QiraatStore(
            readText = { name -> assets.open("$root/$name").bufferedReader().use { it.readText() } },
        )
        fun fromReader(reader: (String) -> String, capacity: Int = 16) = QiraatStore(reader, capacity)
    }
}

class QiraatPreferences(private val preferences: android.content.SharedPreferences) {
    var enabled: Boolean
        get() = preferences.getBoolean("qiraat.enabled", true)
        set(value) { preferences.edit().putBoolean("qiraat.enabled", value).apply() }
    var filter: QiraatFilter
        get() = QiraatFilter.fromStorage(preferences.getString("qiraat.filter", "all") ?: "all") ?: QiraatFilter.All
        set(value) { preferences.edit().putString("qiraat.filter", value.storageValue()).apply() }
    var hidesUsul: Boolean
        get() = preferences.getBoolean("qiraat.farsh-only", false)
        set(value) { preferences.edit().putBoolean("qiraat.farsh-only", value).apply() }
    var hiddenCategories: Set<String>
        get() = preferences.getStringSet("qiraat.hidden-usul", emptySet())?.toSet().orEmpty()
        set(value) { preferences.edit().putStringSet("qiraat.hidden-usul", value).apply() }
    var firstUseHintDismissed: Boolean
        get() = preferences.getBoolean(FIRST_USE_HINT_KEY, false)
        set(value) { preferences.edit().putBoolean(FIRST_USE_HINT_KEY, value).apply() }
    var showSubcategory: Boolean
        get() = preferences.getBoolean(SHOW_SUBCATEGORY_KEY, false)
        set(value) { preferences.edit().putBoolean(SHOW_SUBCATEGORY_KEY, value).apply() }
    var showsMutoonSymbols: Boolean
        get() = preferences.getBoolean(MUTOON_SYMBOLS_KEY, true)
        set(value) { preferences.edit().putBoolean(MUTOON_SYMBOLS_KEY, value).apply() }

    companion object {
        const val FIRST_USE_HINT_KEY = "qiraat:first-use-hint:v1"
        const val SHOW_SUBCATEGORY_KEY = "mushaf1441:qiraat-show-subcategory:v1"
        const val MUTOON_SYMBOLS_KEY = "mutoon:symbols:v1"
    }
}
