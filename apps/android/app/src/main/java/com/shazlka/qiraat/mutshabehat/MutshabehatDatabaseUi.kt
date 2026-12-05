package com.shazlka.qiraat.mutshabehat

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.shazlka.qiraat.core.SQLiteFile
import com.shazlka.qiraat.settings.AppLanguage
import com.shazlka.qiraat.ui.Tokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicReference

private fun AppLanguage.pickText(ar: String, en: String): String =
    if (this == AppLanguage.ENGLISH) en else ar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MutshabehatDatabaseScreen(
    store: MutshabehatStore,
    language: AppLanguage,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dark = isDarkSurface()
    val progressTint = if (dark) Tokens.progress.dark else Tokens.progress.light
    val dangerTint = if (dark) Tokens.danger.dark else Tokens.danger.light

    var groupCount by remember { mutableStateOf<Int?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var isProcessing by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var pendingReplaceFile by remember { mutableStateOf<File?>(null) }
    val stagedReplaceRef = remember { AtomicReference<File?>(null) }

    fun clearPendingReplace() {
        pendingReplaceFile = null
        stagedReplaceRef.getAndSet(null)?.delete()
    }

    DisposableEffect(Unit) {
        onDispose { stagedReplaceRef.getAndSet(null)?.delete() }
    }

    LaunchedEffect(store, revision) {
        groupCount = withContext(Dispatchers.IO) {
            runCatching { store.groups().size }.getOrNull()
        }
    }

    BackHandler(onBack = {
        clearPendingReplace()
        onBack()
    })

    val exportDocLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/x-sqlite3"),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isProcessing = true
            try {
                withContext(Dispatchers.IO) {
                    val bytes = store.exportDatabase()
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        output.write(bytes)
                    } ?: error(language.pickText("تعذر فتح ملف التصدير", "Could not open export file"))
                }
                statusMessage = language.pickText(
                    "تم تصدير قاعدة بيانات المتشابهات بنجاح.",
                    "Exported the Mutshabehat database successfully.",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                errorMessage = language.pickText(
                    "تعذر تصدير قاعدة البيانات: ${t.message ?: ""}".trim(),
                    "Could not export the database: ${t.message ?: ""}".trim(),
                )
            } finally {
                isProcessing = false
            }
        }
    }

    val mergeDocLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isProcessing = true
            try {
                val summary = withContext(Dispatchers.IO) {
                    val staged = File(context.cacheDir, "mutshabehat_merge_${System.currentTimeMillis()}.sqlite")
                    try {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(staged).use { output -> input.copyTo(output) }
                        } ?: error(language.pickText("تعذر قراءة الملف المحدد", "Could not read the selected file"))
                        store.mergeDatabase(staged)
                    } finally {
                        staged.delete()
                        File(staged.path + "-wal").delete()
                        File(staged.path + "-shm").delete()
                    }
                }
                revision += 1
                statusMessage = language.pickText(
                    "تم دمج قاعدة المتشابهات بنجاح:\n• مجموعات مضافة: ${summary.added}\n• مجموعات محدّثة: ${summary.updated}\n• دون تغيير: ${summary.skipped}",
                    "Merged the Mutshabehat database successfully:\n• Added groups: ${summary.added}\n• Updated groups: ${summary.updated}\n• Unchanged: ${summary.skipped}",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: IllegalArgumentException) {
                errorMessage = language.pickText(
                    "الملف ليس قاعدة متشابهات صالحة",
                    "The file is not a valid Mutshabehat database",
                )
            } catch (t: Throwable) {
                errorMessage = language.pickText(
                    "تعذر دمج قاعدة البيانات: ${t.message ?: ""}".trim(),
                    "Could not merge the database: ${t.message ?: ""}".trim(),
                )
            } finally {
                isProcessing = false
            }
        }
    }

    val replaceDocLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isProcessing = true
            try {
                val staged = withContext(Dispatchers.IO) {
                    val file = File(context.cacheDir, "mutshabehat_replace_${System.currentTimeMillis()}.sqlite")
                    try {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(file).use { output -> input.copyTo(output) }
                        } ?: error(language.pickText("تعذر قراءة الملف المحدد", "Could not read the selected file"))
                        SQLiteFile.validate(file, SQLiteMutshabehatStore.REQUIRED_TABLES)
                        file
                    } catch (failure: Throwable) {
                        file.delete()
                        File(file.path + "-wal").delete()
                        File(file.path + "-shm").delete()
                        throw failure
                    }
                }
                stagedReplaceRef.getAndSet(staged)?.delete()
                pendingReplaceFile = staged
            } catch (e: CancellationException) {
                throw e
            } catch (_: IllegalArgumentException) {
                errorMessage = language.pickText(
                    "الملف ليس قاعدة متشابهات صالحة",
                    "The file is not a valid Mutshabehat database",
                )
            } catch (t: Throwable) {
                errorMessage = language.pickText(
                    "تعذر التحقق من الملف المحدد: ${t.message ?: ""}".trim(),
                    "Could not validate the selected file: ${t.message ?: ""}".trim(),
                )
            } finally {
                isProcessing = false
            }
        }
    }

    CompositionLocalProvider(
        LocalLayoutDirection provides if (language == AppLanguage.ENGLISH) LayoutDirection.Ltr else LayoutDirection.Rtl,
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            language.pickText("قاعدة بيانات المتشابهات", "Mutshabehat Database"),
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleLarge,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = {
                            clearPendingReplace()
                            onBack()
                        }) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = language.pickText("عودة للإعدادات", "Back to Settings"),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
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
                                    Icons.Default.Backup,
                                    contentDescription = null,
                                    modifier = Modifier.size(22.dp),
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    language.pickText(
                                        "نقل ودمج مجموعات المتشابهات",
                                        "Transfer and merge Mutshabehat groups",
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    language.pickText(
                                        "تستخدم القاعدة الصيغة المشتركة (mutshabehat.sqlite) مع تطبيق iOS. الدمج يحفظ جميع مجموعاتك الشخصية الحالية ويضيف المجموعات الجديدة أو الأحدث دون حذف أي مجموعة محلية.",
                                        "Uses the shared mutshabehat.sqlite format compatible with iOS. Merge keeps all your local personal groups and brings in new or newer ones without deleting existing groups.",
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    lineHeight = 20.sp,
                                )
                            }
                        }
                    }
                }

                item {
                    ElevatedCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                language.pickText("المجموعات الشخصية الحالية", "Current personal groups"),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = groupCount?.let { count ->
                                    language.pickText("$count مجموعة", "$count groups")
                                } ?: "…",
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                item {
                    ElevatedCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Button(
                                enabled = !isProcessing,
                                onClick = { exportDocLauncher.launch("mutshabehat.sqlite") },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("export-mutshabehat-database"),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Icon(Icons.Default.Backup, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    language.pickText("تصدير قاعدة المتشابهات", "Export Mutshabehat Database"),
                                    fontWeight = FontWeight.Bold,
                                )
                            }

                            OutlinedButton(
                                enabled = !isProcessing,
                                onClick = {
                                    scope.launch {
                                        isProcessing = true
                                        try {
                                            val exportedFile = withContext(Dispatchers.IO) {
                                                store.exportDatabaseFile(File(context.cacheDir, "mutshabehat.sqlite"))
                                            }
                                            val shareUri = FileProvider.getUriForFile(
                                                context,
                                                "${context.packageName}.fileprovider",
                                                exportedFile,
                                            )
                                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "application/x-sqlite3"
                                                putExtra(Intent.EXTRA_STREAM, shareUri)
                                                putExtra(Intent.EXTRA_SUBJECT, "mutshabehat.sqlite")
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(
                                                Intent.createChooser(
                                                    shareIntent,
                                                    language.pickText("مشاركة قاعدة المتشابهات", "Share Mutshabehat Database"),
                                                ),
                                            )
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (t: Throwable) {
                                            errorMessage = language.pickText(
                                                "تعذر مشاركة قاعدة البيانات: ${t.message ?: ""}".trim(),
                                                "Could not share the database: ${t.message ?: ""}".trim(),
                                            )
                                        } finally {
                                            isProcessing = false
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("share-mutshabehat-database"),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    language.pickText("مشاركة قاعدة المتشابهات", "Share Mutshabehat Database"),
                                    fontWeight = FontWeight.Bold,
                                )
                            }

                            OutlinedButton(
                                enabled = !isProcessing,
                                onClick = { mergeDocLauncher.launch(arrayOf("*/*")) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("merge-mutshabehat-database"),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Icon(Icons.Default.Sync, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    language.pickText("استيراد ودمج (دون حذف)", "Import & Merge (Keep Existing)"),
                                    fontWeight = FontWeight.Bold,
                                )
                            }

                            OutlinedButton(
                                enabled = !isProcessing,
                                onClick = { replaceDocLauncher.launch(arrayOf("*/*")) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("import-mutshabehat-database"),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = dangerTint),
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    language.pickText("استيراد واستبدال القاعدة", "Import & Replace Database"),
                                    fontWeight = FontWeight.Bold,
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

    pendingReplaceFile?.let { staged ->
        AlertDialog(
            onDismissRequest = ::clearPendingReplace,
            title = {
                Text(
                    language.pickText("استبدال قاعدة المتشابهات؟", "Replace Mutshabehat database?"),
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    language.pickText(
                        "سيؤدي الاستبدال إلى استبدال قاعدة المتشابهات الحالية بالملف المحدد. إذا كنت تريد الاحتفاظ بمجموعاتك الحالية، استخدم خيار «استيراد ودمج».",
                        "Replacing will overwrite the current Mutshabehat database with the selected file. To keep your existing groups, use Import & Merge instead.",
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingReplaceFile = null
                        val file = stagedReplaceRef.getAndSet(null) ?: staged
                        scope.launch {
                            isProcessing = true
                            try {
                                withContext(Dispatchers.IO) {
                                    try {
                                        store.importDatabase(file.readBytes())
                                    } finally {
                                        file.delete()
                                    }
                                }
                                revision += 1
                                statusMessage = language.pickText(
                                    "تم استيراد قاعدة المتشابهات بنجاح.",
                                    "Imported the Mutshabehat database successfully.",
                                )
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: IllegalArgumentException) {
                                errorMessage = language.pickText(
                                    "الملف ليس قاعدة متشابهات صالحة",
                                    "The file is not a valid Mutshabehat database",
                                )
                            } catch (t: Throwable) {
                                errorMessage = language.pickText(
                                    "تعذر فتح قاعدة البيانات: ${t.message ?: ""}".trim(),
                                    "Could not import the database: ${t.message ?: ""}".trim(),
                                )
                            } finally {
                                isProcessing = false
                            }
                        }
                    },
                ) {
                    Text(
                        language.pickText("استبدال", "Replace"),
                        color = dangerTint,
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = ::clearPendingReplace) {
                    Text(language.pickText("إلغاء", "Cancel"))
                }
            },
        )
    }

    statusMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { statusMessage = null },
            icon = { Icon(Icons.Default.CheckCircle, contentDescription = null, tint = progressTint) },
            title = { Text(language.pickText("تمت العملية بنجاح", "Done"), fontWeight = FontWeight.Bold) },
            text = { Text(message) },
            confirmButton = {
                Button(onClick = { statusMessage = null }) {
                    Text(language.pickText("حسناً", "OK"))
                }
            },
        )
    }

    errorMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { errorMessage = null },
            icon = { Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(language.pickText("تنبيه", "Error"), fontWeight = FontWeight.Bold) },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { errorMessage = null }) {
                    Text(language.pickText("حسناً", "OK"))
                }
            },
        )
    }
}
