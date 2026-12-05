package com.shazlka.qiraat.reader

import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.memorization.BatchPlan
import com.shazlka.qiraat.memorization.MemorizationSelection
import com.shazlka.qiraat.memorization.MemorizationStatus
import com.shazlka.qiraat.memorization.MemorizationStore

/** What a long press on an ayah does: it closes a stored range, otherwise it opens the ayah's options. */
sealed interface AyahLongPress {
    data class Options(val ayah: AyahKey) : AyahLongPress
    data class Range(val from: AyahKey, val to: AyahKey) : AyahLongPress

    companion object {
        fun route(rangeStart: AyahKey?, pressed: AyahKey): AyahLongPress =
            if (rangeStart == null) Options(pressed) else Range(rangeStart, pressed)
    }
}

/** The ayah sheet's two changes, through the memorization store's own plan / apply. Null: nothing would change. */
object AyahMemorizationActions {
    fun statusPlan(store: MemorizationStore, ayah: AyahKey, label: String, status: MemorizationStatus): BatchPlan? =
        store.plan(single(ayah), label, status).takeIf { it.changes.isNotEmpty() }

    /** «قيد الحفظ»: the flag only; the ayah keeps its status. */
    fun learningPlan(store: MemorizationStore, ayah: AyahKey, label: String, learning: Boolean): BatchPlan? =
        store.plan(single(ayah), label, store.status(ayah), learning).takeIf { it.changes.isNotEmpty() }

    private fun single(ayah: AyahKey) = MemorizationSelection.AyahRange(ayah.surah, ayah.ayah, ayah.ayah)
}
