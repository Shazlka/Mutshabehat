package com.shazlka.qiraat.cloud

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.shazlka.qiraat.reader.ReaderViewModel
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudAccountScreen(model: ReaderViewModel, isSetup: Boolean = false, onBack: () -> Unit) {
    val account = model.cloudAccount
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmingCopy by remember { mutableStateOf(false) }
    BackHandler(enabled = !isSetup, onBack = onBack)
    Scaffold(topBar = {
        TopAppBar(
            title = { if (account.id != null) Text("الحساب والمزامنة") },
            navigationIcon = { if (!isSetup) TextButton(onClick = onBack) { Text("رجوع") } },
        )
    }) { padding ->
        if (account.configured && account.id == null) {
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().padding(padding)) {
                NativeSignIn.SignInForm(
                    initialCreate = false,
                    onClose = null,
                    onGoogle = if (account.usesFirebase) null else ({ account.openSignIn(context) }),
                    onRecovery = { account.openRecovery(context) },
                    onFirebaseReset = if (account.usesFirebase) account::sendFirebaseReset else null,
                ) { email, password, create ->
                    account.signIn(email, password, create)
                    account.error
                }
            }
            return@Scaffold
        }
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when {
                !account.configured -> Text("خدمة المزامنة غير مهيأة في هذا الإصدار.")
                else -> {
                    if (isSetup) {
                        Text("يمكنك نسخ تقدّم الضيف قبل فتح المصحف. إذا كان لديك تقدّم على جهاز آخر، اختر المتابعة لمزامنته.")
                        Button(onClick = model::finishCloudSetup, enabled = !account.busy) { Text("متابعة") }
                    }
                    Button(onClick = { scope.launch { account.sync(model) } }, enabled = !account.busy) {
                        Text("مزامنة الآن")
                    }
                    account.lastSync?.let { Text(DateFormat.getDateTimeInstance().format(Date(it))) }
                    TextButton(onClick = { confirmingCopy = true }, enabled = !account.busy) {
                        Text("نسخ تقدّم الضيف إلى الحساب")
                    }
                    Text("يمكن نسخ تقدّم الضيف إلى قسم فارغ في الحساب. تبقى نسخة الضيف على الجهاز.")
                    if (account.usesFirebase) {
                        var verifyNote by remember { mutableStateOf<String?>(null) }
                        TextButton(onClick = {
                            scope.launch {
                                verifyNote = runCatching { account.sendFirebaseVerification() }.fold(
                                    onSuccess = { "تم إرسال رابط تأكيد البريد الإلكتروني." },
                                    onFailure = { "تعذر إرسال رابط التأكيد الآن." },
                                )
                            }
                        }, enabled = !account.busy) { Text("تأكيد البريد الإلكتروني") }
                        verifyNote?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                    for (dataset in ProgressDataset.entries) {
                        if (dataset !in account.conflicts) continue
                        Text(dataset.title, style = MaterialTheme.typography.titleMedium)
                        Text("تغيّر التقدّم على الجهاز وفي السحابة. اختر النسخة التي تريد الاحتفاظ بها.")
                        TextButton(onClick = {
                            scope.launch { account.sync(model, dataset, CloudAccount.Resolution.DEVICE) }
                        }, enabled = !account.busy) { Text("استخدام تقدّم هذا الجهاز") }
                        TextButton(onClick = {
                            scope.launch { account.sync(model, dataset, CloudAccount.Resolution.CLOUD) }
                        }, enabled = !account.busy) { Text("استخدام تقدّم السحابة") }
                    }
                    TextButton(onClick = account::signOut, enabled = !account.busy) { Text("تسجيل الخروج") }
                }
            }
            if (account.busy) LinearProgressIndicator()
            account.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
    if (confirmingCopy) {
        AlertDialog(
            onDismissRequest = { confirmingCopy = false },
            title = { Text("نسخ تقدّم الضيف إلى هذا الحساب؟") },
            confirmButton = {
                TextButton(onClick = {
                    confirmingCopy = false
                    scope.launch { account.sync(model, importGuest = true) }
                }) { Text("نسخ التقدّم") }
            },
            dismissButton = { TextButton(onClick = { confirmingCopy = false }) { Text("إلغاء") } },
        )
    }
}
