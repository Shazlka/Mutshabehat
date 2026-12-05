package com.shazlka.qiraat.cloud

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FirebaseEmailAuthTest {
    @Test
    fun firebaseErrorsUseTheDistinctIosArabicMessages() {
        val cases = listOf(
            "INVALID_PASSWORD" to "البريد الإلكتروني أو كلمة المرور غير صحيحة.",
            "INVALID_EMAIL" to "اكتب بريدًا إلكترونيًا صحيحًا.",
            "WEAK_PASSWORD : Password should be at least 6 characters" to "كلمة المرور ضعيفة. يجب أن تكون ٦ أحرف على الأقل.",
            "EMAIL_EXISTS" to "هذا البريد مسجّل بالفعل. سجّل الدخول بدلًا من إنشاء حساب.",
            "TOO_MANY_ATTEMPTS_TRY_LATER : temporarily disabled" to "محاولات كثيرة. انتظر قليلًا ثم أعد المحاولة.",
            "USER_DISABLED" to "تم تعطيل هذا الحساب.",
            "OPERATION_NOT_ALLOWED" to "تعذر الاتصال بالمزامنة. تقدّمك محفوظ على الجهاز.",
        )
        for ((code, expected) in cases) {
            val transport = HttpTransport { _, _, _, _ ->
                HttpReply(400, emptyMap(), JSONObject().put("error", JSONObject().put("message", code)).toString())
            }
            val failure = runCatching {
                runBlocking { FirebaseEmailAuth("key", transport).signIn("a@b.co", "123456", false) }
            }.exceptionOrNull() as FirebaseEmailAuth.Failure
            assertEquals(expected, failure.userMessage)
        }
    }

    @Test
    fun firebaseOnlyAccountControlsMatchIosVisibility() {
        assertEquals(false, showCloudSecondarySignIn(usesFirebase = true))
        assertEquals(true, showCloudSecondarySignIn(usesFirebase = false))
        assertEquals(true, showFirebaseVerification(usesFirebase = true, signedIn = true))
        assertEquals(false, showFirebaseVerification(usesFirebase = false, signedIn = true))
    }

    @Test
    fun neonPollingMatchesIosFiveSecondCadence() {
        assertEquals(5_000L, LiveSync.INTERVAL_MS)
    }
}
