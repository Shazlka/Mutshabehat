package com.shazlka.qiraat.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.memorization.BatchPlan
import com.shazlka.qiraat.memorization.MemorizationSelection
import com.shazlka.qiraat.memorization.MemorizationStatus
import com.shazlka.qiraat.memorization.MemorizationStore
import com.shazlka.qiraat.settings.AppLanguage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderPageMemorizationSheet(
    page: Int,
    store: MemorizationStore,
    surahNames: Map<Int, String>,
    language: AppLanguage,
    onDismiss: () -> Unit,
) {
    val english = language == AppLanguage.ENGLISH
    fun copy(arabic: String, englishText: String) = if (english) englishText else arabic
    fun number(value: Int) = if (english) value.toString() else headerDigits(value)
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val progress = store.pageProgress(page)
    val keys = store.index.ayatOnPage(page)
    var picking by remember(page) { mutableStateOf(false) }
    var chosen by remember(page) { mutableStateOf(emptySet<AyahKey>()) }
    var pending by remember(page) { mutableStateOf<Pair<BatchPlan, MemorizationStatus>?>(null) }
    var error by remember(page) { mutableStateOf<String?>(null) }

    fun apply(plan: BatchPlan) {
        pending = null
        runCatching { store.apply(plan) }
            .onSuccess { onDismiss() }
            .onFailure {
                error = it.localizedMessage ?: copy("تعذّر تحديث حالة الحفظ", "Could not update memorization")
            }
    }

    CompositionLocalProvider(LocalLayoutDirection provides if (english) LayoutDirection.Ltr else LayoutDirection.Rtl) {
        ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            copy("حفظ الصفحة ${number(page)}", "Page $page memorization"),
                            Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                        )
                        TextButton(onClick = onDismiss) { Text(copy("إغلاق", "Close")) }
                    }
                    Text(headerPageSummary(progress, english), Modifier.testTag("memo-page-summary"))
                    HeaderMixBar(progress, dark, Modifier.fillMaxWidth().padding(vertical = 8.dp).height(8.dp))
                    Text(
                        if (picking) copy("الحالة للآيات المحددة", "Status for the chosen ayat")
                        else copy("الصفحة كلها", "The whole page"),
                    )
                }
                items(MemorizationStatus.entries) { status ->
                    TextButton(
                        enabled = !picking || chosen.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().testTag("memo-page-status-${status.rawValue}"),
                        onClick = {
                            val selection = if (picking) MemorizationSelection.Ayat(chosen)
                            else MemorizationSelection.PageRange(page..page)
                            val plan = store.plan(selection, copy("صفحة ${number(page)}", "Page $page"), status)
                            when {
                                plan.changes.isEmpty() -> error = copy(
                                    "لا يوجد تغيير: كل هذه الآيات بهذه الحالة بالفعل.",
                                    "Nothing to change: all these ayat already have this status.",
                                )
                                store.needsConfirmation(selection, plan) -> pending = plan to status
                                else -> apply(plan)
                            }
                        },
                    ) {
                        Text(headerMarkShape(status), Modifier.width(30.dp), color = headerMarkColor(status, dark))
                        Text(headerMarkLabel(status, english), Modifier.weight(1f))
                    }
                }
                if (picking) {
                    item { Text(copy("اختر الآيات", "Choose ayat")) }
                    items(keys, key = { "${it.surah}-${it.ayah}" }) { key ->
                        fun toggle() {
                            chosen = if (key in chosen) chosen - key else chosen + key
                        }
                        Row(
                            Modifier.fillMaxWidth()
                                .testTag("memo-page-ayah-row-${key.surah}-${key.ayah}")
                                .clickable(onClick = ::toggle),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = key in chosen, onCheckedChange = { toggle() })
                            Text(
                                "${surahNames[key.surah].orEmpty()} ${number(key.ayah)}",
                                Modifier.weight(1f),
                            )
                            val status = store.status(key)
                            Text(headerMarkShape(status), color = headerMarkColor(status, dark))
                        }
                    }
                } else {
                    item {
                        TextButton(onClick = { picking = true }, modifier = Modifier.testTag("memo-page-pick")) {
                            Text(copy("تحديد آيات فقط", "Choose ayat only"))
                        }
                    }
                }
            }
        }

        pending?.let { (plan, status) ->
            val label = headerMarkLabel(status, english)
            AlertDialog(
                onDismissRequest = { pending = null },
                title = { Text(copy("تأكيد التحديث", "Confirm update")) },
                text = {
                    Text(copy(
                        "سيتم تحديث ${number(plan.changes.size)} آية إلى «$label».",
                        "${plan.changes.size} ayat will be set to “$label”.",
                    ))
                },
                confirmButton = { TextButton(onClick = { apply(plan) }) { Text(copy("تحديث", "Update")) } },
                dismissButton = { TextButton(onClick = { pending = null }) { Text(copy("إلغاء", "Cancel")) } },
            )
        }
        error?.let { message ->
            AlertDialog(
                onDismissRequest = { error = null },
                text = { Text(message) },
                confirmButton = { TextButton(onClick = { error = null }) { Text(copy("حسنًا", "OK")) } },
            )
        }
    }
}
