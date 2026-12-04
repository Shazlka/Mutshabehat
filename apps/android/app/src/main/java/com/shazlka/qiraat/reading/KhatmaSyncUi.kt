package com.shazlka.qiraat.reading

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.MilitaryTech
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KhatmaSyncScreen(
    tracker: ReadingTracker,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var syncSummary by remember { mutableStateOf<KhatmaSyncSummary?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isProcessing by remember { mutableStateOf(false) }

    val openDocLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isProcessing = true
            try {
                val summary = withContext(Dispatchers.IO) {
                    val tempFile = File(context.cacheDir, "ios_sync_staging_${System.currentTimeMillis()}.dat")
                    try {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(tempFile).use { output ->
                                input.copyTo(output)
                            }
                        } ?: error("تعذر قراءة الملف المحدد")
                        val merged = tracker.db.mergeDatabase(tempFile)
                        tracker.reloadFromDatabase()
                        merged
                    } finally {
                        tempFile.delete()
                    }
                }
                syncSummary = summary
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                val msg = t.localizedMessage ?: t.message
                errorMessage = "تعذر دمج البيانات من الملف المحدد: $msg"
            } finally {
                isProcessing = false
            }
        }
    }

    val createJsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isProcessing = true
            try {
                withContext(Dispatchers.IO) {
                    val json = tracker.db.exportSyncJson()
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        output.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("تعذر فتح ملف التصدير")
                }
                syncSummary = KhatmaSyncSummary(0, 0, 0, 0)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                errorMessage = "تعذر تصدير ملف JSON: ${t.message}"
            } finally {
                isProcessing = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "مزامنة الختمة مع تطبيق iOS",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "رجوع",
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(18.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .background(MaterialTheme.colorScheme.primary, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Default.Sync,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                                tint = MaterialTheme.colorScheme.onPrimary,
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                "مزامنة تراكمية كاملة بدون فقدان",
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                "يستخدم كلا التطبيقين في أندرويد و iOS نفس هيكل قاعدة بيانات القراءة الموحدة (mushaf_reading.sqlite). يتم دمج سجلات الختمات، الآيات المقروءة، الفواصل، وإحصائيات القراءة تراكمياً (Additive Merge) دون مسح أي بيانات سابقة.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 20.sp,
                            )
                        }
                    }
                }
            }

            item {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "بيانات الختمة المحلية الحالية",
                        modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    ElevatedCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.elevatedCardColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                            StatusRow(
                                label = "الختمة النشطة",
                                value = "الختمة رقم ${tracker.activeKhatma.khatmaNumber}",
                                icon = Icons.Default.MenuBook,
                                valueColor = MaterialTheme.colorScheme.primary,
                            )
                            HorizontalDivider(color = dividerColor)
                            StatusRow(
                                label = "نسبة الإنجاز في الختمة",
                                value = "${String.format(Locale.US, "%.1f", tracker.khatmaPercent)}%",
                                icon = Icons.Default.PieChart,
                                valueColor = Color(0xFF2E7D32),
                            )
                            HorizontalDivider(color = dividerColor)
                            StatusRow(
                                label = "عدد الآيات المقروءة",
                                value = "${tracker.totalAyahsRead} من 6236 آية",
                                icon = Icons.Default.CheckCircle,
                                valueColor = MaterialTheme.colorScheme.onSurface,
                            )
                            HorizontalDivider(color = dividerColor)
                            StatusRow(
                                label = "الختمات المكتملة سابقاً",
                                value = "${tracker.completedKhatmasCount} ختمة",
                                icon = Icons.Default.MilitaryTech,
                                valueColor = Color(0xFFF57C00),
                            )
                            HorizontalDivider(color = dividerColor)
                            StatusRow(
                                label = "الفواصل المحفوظة",
                                value = "${tracker.bookmarkedPages.size + tracker.bookmarkedAyahs.size} فاصلة",
                                icon = Icons.Default.Bookmark,
                                valueColor = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            item {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "خيارات المزامنة والربط",
                        modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    ElevatedCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.elevatedCardColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Button(
                                enabled = !isProcessing,
                                onClick = {
                                    scope.launch {
                                        isProcessing = true
                                        try {
                                            val exportedFile = withContext(Dispatchers.IO) {
                                                tracker.db.exportDatabaseFile(File(context.cacheDir, "mushaf_reading.sqlite"))
                                            }
                                            val shareUri = FileProvider.getUriForFile(
                                                context,
                                                "${context.packageName}.fileprovider",
                                                exportedFile,
                                            )
                                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "application/x-sqlite3"
                                                putExtra(Intent.EXTRA_STREAM, shareUri)
                                                putExtra(Intent.EXTRA_SUBJECT, "قاعدة بيانات الختمة - تطبيق قراءات")
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(
                                                Intent.createChooser(shareIntent, "مشاركة قاعدة الختمة مع تطبيق iOS"),
                                            )
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (t: Throwable) {
                                            errorMessage = "تعذر تصدير ملف المشاركة: ${t.message}"
                                        } finally {
                                            isProcessing = false
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "مشاركة ومزامنة قاعدة البيانات إلى iOS (AirDrop / Drive / مشاركة)",
                                    fontWeight = FontWeight.Bold,
                                )
                            }

                            OutlinedButton(
                                enabled = !isProcessing,
                                onClick = { openDocLauncher.launch(arrayOf("*/*")) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "استيراد ودمج ملف الختمة من iOS (SQLite / JSON)",
                                    fontWeight = FontWeight.Bold,
                                )
                            }

                            OutlinedButton(
                                enabled = !isProcessing,
                                onClick = { createJsonLauncher.launch("khatma_sync_${System.currentTimeMillis()}.json") },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Icon(Icons.Default.DataObject, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "تصدير نسخة احتياطية بصيغة JSON",
                                    fontWeight = FontWeight.Medium,
                                )
                            }

                            if (isProcessing) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }
        }
    }

    syncSummary?.let { summary ->
        AlertDialog(
            onDismissRequest = { syncSummary = null },
            icon = {
                Icon(
                    Icons.Default.CheckCircle,
                    contentDescription = null,
                    modifier = Modifier.size(36.dp),
                    tint = Color(0xFF2E7D32),
                )
            },
            title = {
                Text(
                    "تمت المزامنة بنجاح",
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "تم دمج بيانات القراءة والختمة بنجاح مع السجل المحلي:",
                        fontSize = 14.sp,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text("• ختمات مدمجة ومحدثة: ${summary.khatmasMerged}", fontWeight = FontWeight.SemiBold)
                    Text("• آيات مقروءة مدمجة: ${summary.ayahsMerged}", fontWeight = FontWeight.SemiBold)
                    Text("• أيام قراءة مسجلة: ${summary.daysMerged}", fontWeight = FontWeight.SemiBold)
                    Text("• فواصل وعلامات مدمجة: ${summary.bookmarksMerged}", fontWeight = FontWeight.SemiBold)
                }
            },
            confirmButton = {
                Button(onClick = { syncSummary = null }) {
                    Text("تم")
                }
            },
        )
    }

    errorMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { errorMessage = null },
            icon = {
                Icon(
                    Icons.Default.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = { Text("تنبيه") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { errorMessage = null }) {
                    Text("حسناً")
                }
            },
        )
    }
}

@Composable
private fun StatusRow(
    label: String,
    value: String,
    icon: ImageVector,
    valueColor: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                label,
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            value,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = valueColor,
        )
    }
}
