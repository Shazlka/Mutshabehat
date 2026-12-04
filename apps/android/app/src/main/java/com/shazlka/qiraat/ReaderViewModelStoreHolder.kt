package com.shazlka.qiraat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner

/** Retains the active account's reader store across Activity recreation. */
internal class ReaderViewModelStoreHolder : ViewModel() {
    private var currentKey: String? = null
    private var currentOwner: ViewModelStoreOwner? = null

    fun ownerFor(key: String): ViewModelStoreOwner {
        if (currentKey != key || currentOwner == null) {
            currentOwner?.viewModelStore?.clear()
            currentKey = key
            currentOwner = StoreOwner()
        }
        return checkNotNull(currentOwner)
    }

    override fun onCleared() {
        currentOwner?.viewModelStore?.clear()
        currentOwner = null
        currentKey = null
    }

    private class StoreOwner : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }
}
