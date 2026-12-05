package com.shazlka.qiraat.cloud

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder

internal class FirebaseEmailAuth(private val key: String, private val transport: HttpTransport = UrlConnectionTransport) {
    data class Credential(val uid: String, val tokens: JSONObject)
    sealed class Failure(val userMessage: String) : IllegalStateException()
    class InvalidCredentials : Failure("البريد الإلكتروني أو كلمة المرور غير صحيحة.")
    class InvalidEmail : Failure("اكتب بريدًا إلكترونيًا صحيحًا.")
    class WeakPassword : Failure("كلمة المرور ضعيفة. يجب أن تكون ٦ أحرف على الأقل.")
    class EmailExists : Failure("هذا البريد مسجّل بالفعل. سجّل الدخول بدلًا من إنشاء حساب.")
    class RateLimited : Failure("محاولات كثيرة. انتظر قليلًا ثم أعد المحاولة.")
    class UserDisabled : Failure("تم تعطيل هذا الحساب.")
    class SessionExpired : Failure("انتهت جلسة السحابة. يرجى تسجيل الدخول مرة أخرى.")
    class Unavailable : Failure("تعذر الاتصال بالمزامنة. تقدّمك محفوظ على الجهاز.")

    suspend fun signIn(email: String, password: String, create: Boolean): Credential {
        val endpoint = if (create) "signUp" else "signInWithPassword"
        val body = JSONObject().put("email", email).put("password", password).put("returnSecureToken", true)
        val value = request("https://identitytoolkit.googleapis.com/v1/accounts:$endpoint", body.toString())
        return credential(value, "localId", "idToken", "refreshToken", "expiresIn")
    }

    suspend fun refresh(refresh: String): Credential {
        val body = "grant_type=refresh_token&refresh_token=${URLEncoder.encode(refresh, "UTF-8")}"
        val value = request("https://securetoken.googleapis.com/v1/token", body,
            contentType = "application/x-www-form-urlencoded", refreshing = true)
        require(value.getString("project_id") in setOf("194343406194", "qiraat-mobile-sync"))
        return credential(value, "user_id", "id_token", "refresh_token", "expires_in")
    }

    suspend fun sendVerification(idToken: String) {
        val body = JSONObject().put("requestType", "VERIFY_EMAIL").put("idToken", idToken)
        request("https://identitytoolkit.googleapis.com/v1/accounts:sendOobCode", body.toString())
    }

    suspend fun sendReset(email: String) {
        val body = JSONObject().put("requestType", "PASSWORD_RESET").put("email", email)
        request("https://identitytoolkit.googleapis.com/v1/accounts:sendOobCode", body.toString(), recovery = true)
    }

    private fun credential(value: JSONObject, uid: String, token: String, refresh: String, expires: String): Credential {
        val account = value.getString(uid)
        val access = value.getString(token)
        val renewal = value.getString(refresh)
        val seconds = value.getString(expires).toLong()
        require(account.isNotEmpty() && access.isNotEmpty() && renewal.isNotEmpty() && seconds in 1L..86_400L)
        return Credential(account, JSONObject().put("access_token", access).put("refresh_token", renewal).put("expires_in", seconds))
    }

    private suspend fun request(url: String, body: String, contentType: String = "application/json",
                                refreshing: Boolean = false, recovery: Boolean = false): JSONObject = withContext(Dispatchers.IO) {
        val reply = transport.execute("POST", "$url?key=${URLEncoder.encode(key, "UTF-8")}",
            mapOf("Content-Type" to contentType, "Accept" to "application/json"), body)
        if (reply.status == 200) return@withContext JSONObject(reply.body)
        val code = runCatching { JSONObject(reply.body).getJSONObject("error").getString("message") }.getOrDefault("")
        if (recovery && code == "EMAIL_NOT_FOUND") return@withContext JSONObject()
        val normalized = code.substringBefore(':').trim()
        if (refreshing) {
            if (normalized in setOf("TOKEN_EXPIRED", "USER_DISABLED", "USER_NOT_FOUND", "INVALID_REFRESH_TOKEN")) {
                throw SessionExpired()
            }
            throw Unavailable()
        }
        throw when (normalized) {
            "EMAIL_EXISTS" -> EmailExists()
            "INVALID_EMAIL", "MISSING_EMAIL" -> InvalidEmail()
            "WEAK_PASSWORD" -> WeakPassword()
            "TOO_MANY_ATTEMPTS_TRY_LATER" -> RateLimited()
            "USER_DISABLED" -> UserDisabled()
            "OPERATION_NOT_ALLOWED", "API_KEY_INVALID", "INVALID_API_KEY" -> Unavailable()
            else -> if (reply.status == 400 || reply.status == 401) InvalidCredentials() else Unavailable()
        }
    }
}
