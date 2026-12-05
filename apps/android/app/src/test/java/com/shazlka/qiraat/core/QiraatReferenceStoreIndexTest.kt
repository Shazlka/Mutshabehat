package com.shazlka.qiraat.core

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class QiraatReferenceStoreIndexTest {
    @Serializable
    private data class RawReferenceFile(val schemaVersion: Int, val entries: List<QiraatReference>)

    /** The iOS rules: id first, key unless performance-only, ordered by work then verse (QiraatReferences.swift). */
    private fun expectedReferences(entries: List<QiraatReference>, variant: QiraatVariant): List<QiraatReference> {
        val byId = entries.filter { it.variantId == variant.id }
        val byKey = if (variant.isPerformanceOnly) emptyList() else
            entries.filter { it.variantKey == QiraatReferenceStore.key(variant) && it !in byId }
        return (byId + byKey).sortedWith(compareBy({ it.work.ordinal }, { it.verse ?: Int.MAX_VALUE }))
    }

    @Test
    fun syntheticIndexedLookupMatchesLinearScanAndPreservesOrderWithoutDuplicates() {
        val rawJson = """
            {
              "schemaVersion": 1,
              "entries": [
                {
                  "variantId": "v-only-key",
                  "variantKey": "1:4:1-1:مَلِكِ",
                  "work": "shatibiyyah",
                  "verse": 108,
                  "lines": ["line-0"],
                  "side": "complement",
                  "readingIds": ["Q05"],
                  "status": "extracted"
                },
                {
                  "variantId": "v-match",
                  "variantKey": "99:99:1-1:other",
                  "work": "durrah",
                  "verse": 10,
                  "lines": ["line-1"],
                  "side": "complement",
                  "readingIds": ["Q09"],
                  "status": "extracted"
                },
                {
                  "variantId": "v-match",
                  "variantKey": "1:4:1-1:مَلِكِ",
                  "work": "tayyibah",
                  "verse": 112,
                  "lines": ["line-2"],
                  "side": "complement",
                  "readingIds": ["Q10"],
                  "status": "extracted"
                },
                {
                  "variantId": null,
                  "variantKey": "1:4:1-1:مَلِكِ",
                  "work": "shatibiyyah",
                  "verse": 109,
                  "lines": ["line-3"],
                  "side": "complement",
                  "readingIds": ["Q07"],
                  "status": "extracted"
                },
                {
                  "variantId": "v-unrelated",
                  "variantKey": "2:2:1-1:لَا",
                  "work": "durrah",
                  "verse": 20,
                  "lines": ["line-4"],
                  "side": "complement",
                  "readingIds": ["Q01"],
                  "status": "extracted"
                }
              ]
            }
        """.trimIndent()

        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        val rawEntries = json.decodeFromString<RawReferenceFile>(rawJson).entries
        val store = QiraatReferenceStore.fromReader { rawJson }

        assertEquals(rawEntries.size, store.count)

        val variantsToCheck = listOf(
            // Matches entry 0 (key), entry 1 (id), entry 2 (both -> must not duplicate), entry 3 (key, null id)
            QiraatVariant(id = "v-match", surah = 1, ayah = 4, startToken = 1, endToken = 1, variantText = "مَلِكِ"),
            // Matches entry 1 & 2 by id only
            QiraatVariant(id = "v-match", surah = 3, ayah = 1, startToken = 1, endToken = 1, variantText = "الم"),
            // Matches entry 0, 2, 3 by key only
            QiraatVariant(id = "v-missing", surah = 1, ayah = 4, startToken = 1, endToken = 1, variantText = "مَلِكِ"),
            // Matches entry 4 by both id and key
            QiraatVariant(id = "v-unrelated", surah = 2, ayah = 2, startToken = 1, endToken = 1, variantText = "لَا"),
            // Matches nothing
            QiraatVariant(id = "v-none", surah = 114, ayah = 6, startToken = 1, endToken = 1, variantText = "none"),
        )

        for (variant in variantsToCheck) {
            val expected = expectedReferences(rawEntries, variant)
            val actual = store.references(variant)
            assertEquals("Indexed lookup mismatch for ${variant.id}", expected, actual)
        }

        // Empty / invalid schema returns empty store cleanly
        assertEquals(0, QiraatReferenceStore.empty().count)
        assertEquals(0, QiraatReferenceStore.fromReader { """{"schemaVersion":99,"entries":[]}""" }.count)
    }

    @Test
    fun bundledReferencesIndexedLookupMatchesLinearScanAcrossSamplePages() {
        val assets = ApplicationProvider.getApplicationContext<Context>().assets
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        val rawText = assets.open("qiraat_references/references.json").bufferedReader().use { it.readText() }
        val rawEntries = json.decodeFromString<RawReferenceFile>(rawText).entries
        val store = QiraatReferenceStore.fromAssets(assets)
        val qiraatStore = QiraatStore.fromAssets(assets)

        assertEquals(rawEntries.size, store.count)
        assertTrue("Expected bundled references to be non-empty", store.count > 0)

        var checkedVariants = 0
        var matchedVariants = 0
        for (pageNumber in listOf(1, 2, 50, 604)) {
            val variants = qiraatStore.page(pageNumber)?.variants.orEmpty()
            for (variant in variants) {
                checkedVariants++
                val expected = expectedReferences(rawEntries, variant)
                val actual = store.references(variant)
                if (expected.isNotEmpty()) matchedVariants++
                assertEquals(
                    "Reference mismatch on page $pageNumber for variant ${variant.id}",
                    expected,
                    actual,
                )
            }
        }
        assertTrue("Expected to verify variants across sample pages", checkedVariants > 0)
        assertTrue("Expected at least some variants to have references", matchedVariants > 0)
        qiraatStore.close()
    }

    @Test
    fun matnLibrarySymbolValidationPreservesVerifiedSymbolsAndRejectsInvalidOnes() {
        val mutoonJson = """
            {
              "schemaVersion": 1,
              "works": [
                {
                  "work": "shatibiyyah",
                  "title": "الشاطبية",
                  "author": "الشاطبي",
                  "chapters": [
                    {
                      "title": "أم القرآن",
                      "farsh": true,
                      "verses": [
                        { "number": 108, "lines": ["وَمَالِكِ يَوْمِ الدِّينِ", "وَعَنْدَ سِرَاطٍ"] }
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val symbolsJson = """
            {
              "schemaVersion": 1,
              "annotations": [
                {
                  "work": "shatibiyyah", "verse": 108, "line": 0, "start": 0, "end": 1,
                  "text": "وَ", "symbol": "و", "kind": "reader", "readingIds": ["Q01"], "status": "verified"
                },
                {
                  "work": "shatibiyyah", "verse": 108, "line": 0, "start": 0, "end": 1,
                  "text": "وَ", "symbol": "و", "kind": "reader", "readingIds": ["Q01"], "status": "reviewed"
                },
                {
                  "work": "shatibiyyah", "verse": 108, "line": 0, "start": 0, "end": 1,
                  "text": "X", "symbol": "X", "kind": "reader", "readingIds": ["Q01"], "status": "verified"
                }
              ]
            }
        """.trimIndent()

        val library = MatnLibrary.fromReader { name ->
            when (name) {
                "mutoon.json" -> mutoonJson
                "mutoon-symbols.json" -> symbolsJson
                else -> """{"schemaVersion":1,"commentaries":{}}"""
            }
        }

        val marks = library.symbols(QiraatMatn.SHATIBIYYAH, 108)
        assertEquals(1, marks.size)
        assertEquals("وَ", marks.single().text)
        assertTrue(MatnLibrary.empty().isEmpty)
    }
}
