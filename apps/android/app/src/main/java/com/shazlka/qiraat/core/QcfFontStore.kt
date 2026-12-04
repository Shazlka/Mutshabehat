package com.shazlka.qiraat.core

import android.content.res.AssetManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap

/** Loads only pN.ttf for page N. Missing fonts are fatal and never substitute another page font. */
class QcfFontStore internal constructor(
    private val capacity: Int = 12,
    private val assets: AssetManager? = null,
    private val pageFontLoader: (Int) -> Typeface,
) {
    constructor(assets: AssetManager, capacity: Int = 12) : this(
        capacity,
        assets,
        { page: Int -> Typeface.createFromAsset(assets, "fonts/p$page.ttf") },
    )

    sealed class Failure(message: String) : Exception(message) {
        class Missing(page: Int, cause: Throwable? = null) : Failure("Missing or unreadable QCF font for page $page") { init { if (cause != null) initCause(cause) } }
    }

    private val fonts = object : LinkedHashMap<Int, Typeface>(capacity, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Typeface>?) = size > capacity
    }
    private val pageLocks = ConcurrentHashMap<Int, Any>()

    fun font(page: Int): Typeface {
        synchronized(fonts) {
            fonts[page]?.let { return it }
        }
        val pageLock = pageLocks.computeIfAbsent(page) { Any() }
        synchronized(pageLock) {
            synchronized(fonts) {
                fonts[page]?.let { return it }
            }
            val loaded = try {
                pageFontLoader(page)
            } catch (error: RuntimeException) {
                throw Failure.Missing(page, error)
            }
            synchronized(fonts) {
                fonts[page] = loaded
                return loaded
            }
        }
    }

    fun cachedPages(): List<Int> = synchronized(fonts) { fonts.keys.toList() }

    fun prewarm(pages: Iterable<Int>) {
        pages.filter { it in 1..MUSHAF_PAGE_COUNT }.forEach { runCatching { font(it) } }
        assets?.let { runCatching { Companion.uthmanicHafsTypeface(it) } }
    }

    /** Returns the process-wide cached Uthmanic HAFS typeface for this store's [AssetManager]. */
    fun uthmanicHafsTypeface(): Typeface {
        val assetManager = checkNotNull(assets) { "AssetManager is required to load $UTHMANIC_HAFS_ASSET_PATH" }
        return Companion.uthmanicHafsTypeface(assetManager)
    }

    /** Loads or returns the process-wide cached Uthmanic HAFS typeface on [Dispatchers.IO]. */
    suspend fun uthmanicHafsTypefaceOffMain(): Typeface {
        val assetManager = checkNotNull(assets) { "AssetManager is required to load $UTHMANIC_HAFS_ASSET_PATH" }
        return Companion.uthmanicHafsTypefaceOffMain(assetManager)
    }

    fun measureToken(glyph: String, page: Int, size: Float, paint: Paint = Paint()): Float {
        val pageFont = font(page)
        return splitToken(glyph).sumOf { piece ->
            paint.typeface = if (piece == " ") Typeface.DEFAULT else pageFont
            paint.textSize = size
            paint.measureText(piece).toDouble()
        }.toFloat()
    }

    /** Handles the 198 space-containing tokens without asking Android to font-fallback PUA glyphs.
     * In Arabic (RTL), pieces are stored in reading order (rightmost first).
     * When drawn from left to right on canvas starting at x, they are drawn in reverse visual order.
     */
    fun drawToken(canvas: Canvas, glyph: String, page: Int, x: Float, baseline: Float, paint: Paint) {
        val pageFont = font(page)
        val pieces = splitToken(glyph)
        if (pieces.size <= 1) {
            paint.typeface = pageFont
            canvas.drawText(glyph, x, baseline, paint)
            return
        }
        val widths = pieces.map { piece ->
            paint.typeface = if (piece == " ") Typeface.DEFAULT else pageFont
            paint.measureText(piece)
        }
        var cursor = x
        pieces.indices.reversed().forEach { index ->
            val piece = pieces[index]
            paint.typeface = if (piece == " ") Typeface.DEFAULT else pageFont
            canvas.drawText(piece, cursor, baseline, paint)
            cursor += widths[index]
        }
    }

    companion object {
        const val UTHMANIC_HAFS_ASSET_PATH = "fonts/uthmanic_hafs.otf"

        private val uthmanicLock = Any()

        @Volatile
        private var cachedUthmanicHafs: Typeface? = null

        @Volatile
        private var uthmanicHafsLoader: (AssetManager) -> Typeface = { assets ->
            Typeface.createFromAsset(assets, UTHMANIC_HAFS_ASSET_PATH)
        }

        /** Returns the already-cached process-wide Uthmanic HAFS typeface without I/O, or null if not yet loaded. */
        fun cachedUthmanicHafsTypeface(): Typeface? = cachedUthmanicHafs

        /**
         * Returns the process-wide cached `fonts/uthmanic_hafs.otf` [Typeface], loading it once
         * under a lock if needed. Prefer prewarming or [uthmanicHafsTypefaceOffMain] to avoid
         * asset I/O on the Main thread.
         */
        fun uthmanicHafsTypeface(assets: AssetManager): Typeface {
            cachedUthmanicHafs?.let { return it }
            return synchronized(uthmanicLock) {
                cachedUthmanicHafs ?: uthmanicHafsLoader(assets).also { cachedUthmanicHafs = it }
            }
        }

        /**
         * Returns the process-wide cached `fonts/uthmanic_hafs.otf` [Typeface], loading it on
         * [Dispatchers.IO] if it has not been cached yet.
         */
        suspend fun uthmanicHafsTypefaceOffMain(assets: AssetManager): Typeface {
            cachedUthmanicHafs?.let { return it }
            return withContext(Dispatchers.IO) {
                uthmanicHafsTypeface(assets)
            }
        }

        internal fun resetUthmanicHafsCacheForTest(
            loader: ((AssetManager) -> Typeface)? = null,
        ) {
            synchronized(uthmanicLock) {
                cachedUthmanicHafs = null
                uthmanicHafsLoader = loader ?: { assets ->
                    Typeface.createFromAsset(assets, UTHMANIC_HAFS_ASSET_PATH)
                }
            }
        }

        fun splitToken(value: String): List<String> = buildList {
            val buffer = StringBuilder()
            value.forEach { character ->
                if (character == ' ') {
                    if (buffer.isNotEmpty()) { add(buffer.toString()); buffer.clear() }
                    add(" ")
                } else buffer.append(character)
            }
            if (buffer.isNotEmpty()) add(buffer.toString())
        }

        fun neighbourhood(page: Int): IntRange {
            val safe = clampPage(page)
            return maxOf(1, safe - 2)..minOf(MUSHAF_PAGE_COUNT, safe + 4)
        }
    }
}
