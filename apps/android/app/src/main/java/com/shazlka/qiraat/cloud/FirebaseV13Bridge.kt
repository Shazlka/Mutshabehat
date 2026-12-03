package com.shazlka.qiraat.cloud

import com.shazlka.qiraat.BuildConfig
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

internal object FirebaseV13Bridge {
    private const val ISSUER = "https://qiraat-mobile-sync.firebaseapp.com"
    val auth by lazy {
        val key = BuildConfig.QIRAAT_FIREBASE_API_KEY.ifEmpty {
            runCatching {
                BuildConfig::class.java.getField("QIRAAT_FIREBASE_API_KEY").get(null) as? String
            }.getOrNull().orEmpty()
        }
        FirebaseEmailAuth(key)
    }

    fun enabled(account: Any): Boolean =
        account.javaClass.methods.firstOrNull { it.name == "getIssuer" && it.parameterCount == 0 }?.invoke(account) == ISSUER

    suspend fun submit(account: Any, email: String, password: String, create: Boolean): String? {
        try {
            val credential = auth.signIn(email.trim(), password, create)
            val save = account.javaClass.getDeclaredMethod(
                "save", JSONObject::class.java, String::class.java, String::class.java,
                String::class.java, String::class.java,
            )
            save.isAccessible = true
            save.invoke(account, credential.tokens, credential.uid, null, email.trim(), null)
            val needsSetup = account.javaClass.getMethod("needsSetup").invoke(account) as Boolean
            val setPreparing = account.javaClass.getDeclaredMethod("setPreparing", Boolean::class.javaPrimitiveType)
            setPreparing.isAccessible = true
            setPreparing.invoke(account, needsSetup)
            return null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: FirebaseEmailAuth.InvalidCredentials) {
            return "البريد الإلكتروني أو كلمة المرور غير صحيحة."
        } catch (_: Exception) {
            return "تعذر تسجيل الدخول. تحقق من بيانات الحساب وحاول مرة أخرى."
        }
    }

    @JvmStatic
    suspend fun accessToken(account: Any): String = SyncEngine.accessToken(account)
}
