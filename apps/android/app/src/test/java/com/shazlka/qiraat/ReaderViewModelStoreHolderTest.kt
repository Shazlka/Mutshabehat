package com.shazlka.qiraat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class ReaderViewModelStoreHolderTest {
    @Test
    fun retainsCurrentAccountAndClearsPreviousAccount() {
        val holderStore = ViewModelStore()
        var clearedModels = 0
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                TrackingViewModel { clearedModels++ } as T
        }

        try {
            val holderProvider = ViewModelProvider(
                holderStore,
                ViewModelProvider.NewInstanceFactory(),
            )
            val holder = holderProvider[ReaderViewModelStoreHolder::class.java]
            val firstOwner = holder.ownerFor("reader-first")
            val firstModel = ViewModelProvider(firstOwner, factory)[TrackingViewModel::class.java]

            val recreatedHolder = holderProvider[ReaderViewModelStoreHolder::class.java]
            val retainedOwner = recreatedHolder.ownerFor("reader-first")
            val retainedModel = ViewModelProvider(retainedOwner, factory)[TrackingViewModel::class.java]

            assertSame(holder, recreatedHolder)
            assertSame(firstOwner, retainedOwner)
            assertSame(firstModel, retainedModel)
            assertEquals(0, clearedModels)

            val secondOwner = holder.ownerFor("reader-second")
            val secondModel = ViewModelProvider(secondOwner, factory)[TrackingViewModel::class.java]

            assertNotSame(firstOwner, secondOwner)
            assertNotSame(firstModel, secondModel)
            assertEquals(1, clearedModels)
        } finally {
            holderStore.clear()
        }

        assertEquals(2, clearedModels)
    }

    private class TrackingViewModel(
        private val onClear: () -> Unit,
    ) : ViewModel() {
        override fun onCleared() {
            onClear()
        }
    }
}
