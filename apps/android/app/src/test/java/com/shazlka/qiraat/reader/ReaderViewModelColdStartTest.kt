package com.shazlka.qiraat.reader

import android.app.Application
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows

@RunWith(RobolectricTestRunner::class)
class ReaderViewModelColdStartTest {

    @Test
    fun coldStartReachesReadyWithCriticalFieldsAndResolvesDeferredStoresWithoutCrashing() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        val viewModelStore = ViewModelStore()
        try {
            val model = ViewModelProvider(
                viewModelStore,
                ViewModelProvider.AndroidViewModelFactory.getInstance(application),
            )[ReaderViewModel::class.java]

            val deadlineNs = System.nanoTime() + 15_000_000_000L
            while (model.state is ReaderState.Loading && System.nanoTime() < deadlineNs) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(20)
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val ready = model.state
            assertTrue("Expected ReaderState.Ready but got $ready", ready is ReaderState.Ready)
            assertEquals(1, (ready as ReaderState.Ready).initialPage)

            // Critical set must be initialized before Ready
            assertNotNull(model.database)
            assertEquals(114, model.surahs.size)
            assertEquals(30, model.juzStartPages.size)
            assertTrue(model.qiraatStore.catalog.readers.isNotEmpty())
            assertTrue(model.quranIndex.ayatOnPage(1).isNotEmpty())
            assertNotNull(model.readingDb)
            assertNotNull(model.readingTracker)
            assertNotNull(model.memorizationDb)
            assertNotNull(model.memorizationStore)

            // Deferred stores/services may still be loading right after Ready, but accessing them must wait cleanly and never crash.
            val references = model.references
            assertTrue("Expected bundled QiraatReferenceStore to load", references.count > 0)
            assertSame(references, model.referencesOrNull)
            assertSame(references, runBlocking { model.awaitReferences() })

            val matnLibrary = model.matnLibrary
            assertTrue("Expected bundled MatnLibrary to load", matnLibrary.works.isNotEmpty())
            assertSame(matnLibrary, model.matnLibraryOrNull)
            assertSame(matnLibrary, runBlocking { model.awaitMatnLibrary() })

            val mutshabehatStore = model.mutshabehatStore
            assertNotNull(mutshabehatStore.groups())
            assertSame(mutshabehatStore, runBlocking { model.awaitMutshabehatStore() })

            val backupService = model.backupService
            assertSame(model.memorizationStore, backupService.memorizationStore)
            assertSame(backupService, runBlocking { model.awaitBackupService() })
        } finally {
            viewModelStore.clear()
        }
    }
}
