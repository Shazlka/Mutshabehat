package com.shazlka.qiraat.reader

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.core.CharType
import com.shazlka.qiraat.core.RecitationDifference
import com.shazlka.qiraat.core.compareRecitation
import com.shazlka.qiraat.reading.ArabicDigits
import com.shazlka.qiraat.ui.QiraatBottomSheet
import kotlinx.coroutines.CancellationException

@Composable
internal fun RecitationSheet(model: ReaderViewModel, page: Int, onDismiss: () -> Unit) {
    var verses by remember(page) { mutableStateOf<List<Pair<AyahKey, String>>?>(null) }
    var index by rememberSaveable(page) { mutableIntStateOf(0) }
    LaunchedEffect(page) {
        verses = try {
            model.page(page).lines.flatMap { it.words }.filter { it.charType == CharType.WORD }
                .map { it.ayahKey }.distinct().map { it to model.ayahText(it.surah, it.ayah) }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            emptyList()
        }
    }
    QiraatBottomSheet(onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("التسميع", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                TextButton(onClick = onDismiss) { Text("إغلاق") }
            }
            val items = verses
            val verse = items?.getOrNull(index)
            when {
                items == null -> CircularProgressIndicator()
                verse == null -> Text("تعذّر تحميل آيات الصفحة.")
                else -> {
                    val (ayah, text) = verse
                    val surah = model.surahs.firstOrNull { it.number == ayah.surah }?.name
                        ?: ArabicDigits.format(ayah.surah)
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        TextButton(enabled = index > 0, onClick = { index-- }) { Text("السابقة") }
                        Text("$surah · الآية ${ArabicDigits.format(ayah.ayah)}")
                        TextButton(enabled = index < items.lastIndex, onClick = { index++ }) { Text("التالية") }
                    }
                    if (text.isBlank()) Text("تعذّر تحميل نص الآية.")
                    else key(ayah) { RecitationAttempt(text) }
                }
            }
        }
    }
}

@Composable
private fun RecitationAttempt(reference: String) {
    var transcript by remember { mutableStateOf("") }
    var checked by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val differences = remember(checked, transcript, reference) {
        if (checked) compareRecitation(reference, transcript) else null
    }
    // The external speech activity owns microphone consent and capture.
    val recognition = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (result.resultCode == Activity.RESULT_OK && !text.isNullOrBlank()) {
            transcript = (transcript.trim() + " " + text).trim()
            checked = true
            message = null
        } else {
            message = "لم يُستلم نص. أعد التسميع أو اكتب ما قرأت."
        }
    }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("اقرأ الآية كاملة من الذاكرة. تُقارن الكلمات بمصحف حفص فقط، دون تقييم التجويد أو الحركات.")
        Button(
            modifier = Modifier.fillMaxWidth().testTag("recite"),
            onClick = {
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SA")
                    putExtra(RecognizerIntent.EXTRA_PROMPT, "اقرأ الآية")
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                }
                try {
                    recognition.launch(intent)
                } catch (_: ActivityNotFoundException) {
                    message = "التعرّف على الصوت غير متاح. اكتب ما قرأت."
                } catch (_: SecurityException) {
                    message = "تحقّق من إذن الميكروفون في خدمة التعرّف على الصوت."
                }
            }
        ) {
            Icon(Icons.Default.Mic, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (transcript.isBlank()) "ابدأ التسميع" else "أكمل التسميع")
        }
        Text("قد تعالج خدمة التعرّف على الصوت تسجيلك عبر الإنترنت وقد تخطئ في نقل الكلمات.",
            style = MaterialTheme.typography.bodySmall)
        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        OutlinedTextField(
            value = transcript, onValueChange = {
                transcript = it
                checked = false
                message = null
            },
            label = { Text("ما قرأت · قابل للتعديل") }, minLines = 2, maxLines = 5,
            modifier = Modifier.fillMaxWidth().testTag("recitation-transcript")
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilledTonalButton(enabled = transcript.isNotBlank(), onClick = { checked = true }) {
                Text("راجع الكلمات")
            }
            TextButton(onClick = {
                transcript = ""
                checked = false
                message = null
            }) { Text("محاولة جديدة") }
        }
        if (checked) {
            when {
                differences == null -> Text("تحقّق من النص وأعد المحاولة بآية واحدة.")
                differences.isEmpty() -> Text("تطابقت الكلمات", color = MaterialTheme.colorScheme.primary)
                else -> {
                    Text("مواضع للمراجعة · ${ArabicDigits.format(differences.size)}",
                        style = MaterialTheme.typography.titleMedium)
                    differences.forEach { difference ->
                        HorizontalDivider()
                        Text(difference.description(), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            if (differences != null) {
                Text("نص المصحف", style = MaterialTheme.typography.labelLarge)
                Text(reference, fontSize = 23.sp, lineHeight = 42.sp)
            }
        }
    }
}

private fun RecitationDifference.description(): String {
    val number = ArabicDigits.format(position)
    return when {
        expected == null && position == 1 -> "في البداية · كلمة زائدة «$heard»"
        expected == null -> "بعد الكلمة ${ArabicDigits.format(position - 1)} · كلمة زائدة «$heard»"
        heard == null -> "الكلمة $number · لم تظهر «$expected»"
        else -> "الكلمة $number · في المصحف «$expected» وظهر في النص «$heard»"
    }
}
