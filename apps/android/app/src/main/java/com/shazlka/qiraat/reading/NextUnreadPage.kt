package com.shazlka.qiraat.reading

import android.content.Context
import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.core.MushafDatabase
import com.shazlka.qiraat.core.Surah
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where tapping a surah goes: the page of its first unread ayah, else its first page (iOS `nextUnreadPage`). */
suspend fun ReadingTracker.nextUnreadPage(context: Context, surah: Surah): Int = withContext(Dispatchers.IO) {
    runCatching {
        val ayah = nextUnreadAyah(surah.number, surah.ayahCount)
        if (ayah <= 1) {
            null
        } else {
            MushafDatabase.open(MushafDatabase.installBundledDatabase(context)).use { it.pageOf(AyahKey(surah.number, ayah)) }
        }
    }.getOrNull() ?: surah.firstPage
}
