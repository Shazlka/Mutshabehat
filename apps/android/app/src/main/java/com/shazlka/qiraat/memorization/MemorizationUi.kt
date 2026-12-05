package com.shazlka.qiraat.memorization

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shazlka.qiraat.reading.ArabicDigits
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import java.util.UUID

@Composable
fun JuzMemorizationRow(
    juzProgress: JuzProgress,
    onClick: () -> Unit,
) {
    ElevatedCard(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier.size(32.dp).background(
                    if (juzProgress.isComplete) Color(0xFF2E7D32) else MaterialTheme.colorScheme.surfaceVariant,
                    CircleShape,
                ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    ArabicDigits.formatWhole(juzProgress.juz.toLong()),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (juzProgress.isComplete) Color.White else MaterialTheme.colorScheme.onSurface,
                )
            }

            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("الجزء ${ArabicDigits.formatWhole(juzProgress.juz.toLong())}", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(ArabicDigits.percent(juzProgress.strictPercent), fontSize = 12.sp, color = Color(0xFF2E7D32))
                }
                LinearProgressIndicator(
                    progress = { (juzProgress.strictPercent / 100.0).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(5.dp),
                    color = Color(0xFF2E7D32),
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
        }
    }
}

@Composable
fun MemorizationHistoryScreen(
    store: MemorizationStore,
    onBack: () -> Unit,
) {
    var batches by remember(store.version) { mutableStateOf(store.database.batches(200, 0)) }
    var conflictBatch by remember { mutableStateOf<Pair<UUID, List<BatchRecord>>?>(null) }
    var alertMessage by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            Row(
                Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack) { Text("رجوع") }
                Text(
                    "آخر التحديثات",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.width(48.dp))
            }
        },
    ) { padding ->
        if (batches.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("لا توجد تحديثات", fontWeight = FontWeight.Bold)
                    Text("لا توجد دفعات تحديث سابقة.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
            ) {
                val zone = ZoneId.systemDefault()
                batches.groupBy { it.createdAt.atZone(zone).toLocalDate() }.forEach { (day, rows) ->
                    item(key = day.toString()) {
                        val today = LocalDate.now(zone)
                        Text(
                            when (day) {
                                today -> "اليوم"
                                today.minusDays(1) -> "أمس"
                                else -> memoDate(rows.first().createdAt)
                            },
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                        )
                    }
                    items(rows, key = { it.id }) { batch ->
                        HistoryRow(store, batch) {
                            try {
                                store.undo(batch.id, force = false)
                                batches = store.database.batches(200, 0)
                            } catch (e: MemorizationException.HasNewerChanges) {
                                conflictBatch = Pair(batch.id, e.conflicts)
                            } catch (e: Exception) {
                                alertMessage = e.message
                            }
                        }
                    }
                }
            }
        }
    }

    conflictBatch?.let { (batchId, conflicts) ->
        AlertDialog(
            onDismissRequest = { conflictBatch = null },
            title = { Text("توجد تغييرات أحدث") },
            text = {
                Text(conflicts.joinToString("\n") { it.label })
            },
            confirmButton = {
                Button(
                    onClick = {
                        try {
                            store.undo(batchId, force = true)
                            batches = store.database.batches(200, 0)
                        } catch (e: Exception) {
                            alertMessage = e.message
                        }
                        conflictBatch = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text("تراجع على أي حال") }
            },
            dismissButton = {
                TextButton(onClick = { conflictBatch = null }) { Text("إلغاء") }
            },
        )
    }

    alertMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { alertMessage = null },
            title = { Text("خطأ") },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { alertMessage = null }) { Text("حسناً") } },
        )
    }
}

@Composable
private fun HistoryRow(store: MemorizationStore, batch: BatchRecord, undo: () -> Unit) {
    val undone = batch.undoneAt != null
    val transition = remember(batch.id) { MemorizationDetailRules.dominantTransition(store.database.events(batch.id)) }
    val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale("ar"))
        .withZone(ZoneId.systemDefault()).format(batch.createdAt)
    ElevatedCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        batch.label,
                        Modifier.weight(1f, fill = false),
                        fontWeight = FontWeight.Medium,
                        fontSize = 15.sp,
                        textDecoration = if (undone) TextDecoration.LineThrough else null,
                        color = if (undone) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    )
                    if (undone) HistoryBadge("تم التراجع", MaterialTheme.colorScheme.onSurfaceVariant)
                    if (batch.kind == BatchKind.REVIEW) HistoryBadge("مراجعة", memoInfo())
                    if (batch.kind == BatchKind.UNDO) HistoryBadge("تراجع", memoCaution())
                }
                val change = transition?.let { " · ${memoLabel(it.first)} ← ${memoLabel(it.second)}" }.orEmpty()
                Text("${memoNumber(batch.ayahCount)} آية · $time$change", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("الزيادة: ${memoNumber(batch.gainAyahs)}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!undone && batch.kind != BatchKind.UNDO) {
                OutlinedButton(onClick = undo) { Text("تراجع", fontSize = 13.sp, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@Composable
private fun HistoryBadge(title: String, color: Color) {
    Surface(color = color.copy(alpha = .15f), shape = CircleShape) {
        Text(title, fontSize = 11.sp, color = color, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
    }
}
