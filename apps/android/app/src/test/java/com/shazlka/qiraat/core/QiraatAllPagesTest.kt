package com.shazlka.qiraat.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** The indexes read every page once through [QiraatStore.allPages]; it must match page-by-page reads. */
class QiraatAllPagesTest {
    private val directory = File("src/main/assets/qiraat")

    @Test
    fun allPagesMatchesPageByPageReads() {
        val store = QiraatStore.fromReader(reader = { File(directory, it).readText() })
        assertEquals((1..MUSHAF_PAGE_COUNT).mapNotNull(store::page), store.allPages())
    }

    @Test
    fun allPagesAppliesHiddenUsulAndReadsEachFileOnce() {
        val reads = java.util.concurrent.ConcurrentHashMap<String, Int>()
        val store = QiraatStore.fromReader(reader = { reads.merge(it, 1, Int::plus); File(directory, it).readText() })
        store.hidesUsul = true
        assertEquals(0, store.allPages().sumOf { it.rulings.size })
        assertEquals(emptyList<String>(), reads.filterValues { it > 1 }.keys.toList())
    }
}
