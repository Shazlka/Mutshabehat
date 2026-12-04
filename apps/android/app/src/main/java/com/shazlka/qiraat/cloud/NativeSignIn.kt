package com.shazlka.qiraat.cloud

import android.content.Context
import android.content.ContextWrapper
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.shazlka.qiraat.ui.QiraatTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn

/**
 * In-app email/password sign-in and sign-up that replaces the browser hand-off of the approved account module.
 *
 * `CloudAccount.openSignIn` builds the PKCE values and authorize URI, then calls [start] where it used to open a
 * Custom Tab. [start] shows a native dialog, obtains the authorization code through [CloudAuthClient], and gives
 * the code to the account's own `finishSignIn`, so token exchange, session storage, account details and the
 * setup screen stay exactly as before. Google keeps the browser because the provider requires its own page.
 *
 * The account is taken as `Any` and reached by reflection so this class does not depend on the shape of the
 * account module it is patched into.
 */
object NativeSignIn {
    @JvmStatic
    fun validCallback(callback: Uri): Boolean {
        if (callback.scheme != "com.shazlka.qiraat" || callback.encodedAuthority != "cloud" ||
            callback.path != "/callback" || callback.fragment != null) return false
        val state = callback.getQueryParameters("state").singleOrNull()
        val codes = callback.getQueryParameters("code")
        val errors = callback.getQueryParameters("error")
        return !state.isNullOrEmpty() && state.length <= 128 &&
            (((codes.singleOrNull()?.length ?: 0) in 1..2048 && errors.isEmpty()) ||
                ((errors.singleOrNull()?.length ?: 0) in 1..2048 && codes.isEmpty()))
    }

    /** What the person typed, kept only while the account finishes signing in so it can show the email. */
    @Volatile
    private var profile: Pair<String, String?>? = null

    /**
     * Called by the patched `finishSignIn` with the `/v1/account` answer. The tokens carry no email or name, so the
     * account module saved none; adding what the person typed lets it store and show them like any other account.
     */
    @JvmStatic
    fun enrich(identity: org.json.JSONObject) {
        val (email, name) = profile ?: return
        if (identity.optString("email").isBlank()) identity.put("email", email)
        if (name != null && identity.optString("name").isBlank()) identity.put("name", name)
    }

    /** Returns true when the sign-in was handled natively; false means the caller should open the browser. */
    @JvmStatic
    fun start(account: Any, context: Context, mode: Enum<*>, uri: Uri): Boolean {
        val create = when (mode.name) {
            "SIGN_IN" -> false
            "SIGN_UP" -> true
            else -> return false
        }
        val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
            .filterIsInstance<ComponentActivity>().firstOrNull() ?: return false
        val challenge = uri.getQueryParameter("code_challenge") ?: return false
        val state = uri.getQueryParameter("state") ?: return false
        val client = runCatching {
            CloudAuthClient(text(account, "getOrigin"), text(account, "getIssuer"), text(account, "getClientId"))
        }.getOrNull() ?: return false

        val dialog = ComponentDialog(activity)
        dialog.window?.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        dialog.setContentView(ComposeView(activity).apply {
            setContent {
                QiraatTheme {
                    SignInForm(create, dialog::dismiss, onGoogle = {
                        openBrowser(activity, uri)
                        dialog.dismiss()
                    }, onRecovery = {
                        openRecovery(activity, text(account, "getOrigin"))
                    }) { email, password, creating ->
                        submit(account, client, email, password, creating, challenge, state)
                    }
                }
            }
        })
        dialog.show()
        dialog.window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
        return true
    }

    /** Runs the exchange; returns an Arabic error message, or null when the account finished signing in. */
    private suspend fun submit(
        account: Any, client: CloudAuthClient, email: String, password: String, create: Boolean,
        challenge: String, state: String,
    ): String? {
        val code = try {
            withContext(Dispatchers.IO) { client.authorize(email.trim(), password, create, challenge, state) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: CloudAuthException) {
            return failure.error.text
        } catch (_: Exception) {
            Log.w("QiraatCloud", "Native authorize failed")
            return CloudAuthError.REJECTED.text
        }
        val callback = Uri.Builder().scheme("com.shazlka.qiraat").authority("cloud").path("/callback")
            .appendQueryParameter("code", code).appendQueryParameter("state", state).build()
        profile = email.trim() to if (create) email.trim().substringBefore('@') else null
        return try {
            finish(account, callback)
            val signedInId = runCatching { account.javaClass.getMethod("getId").invoke(account) as? String }.getOrNull()
            if (signedInId.isNullOrBlank()) {
                val accountError = runCatching { account.javaClass.getMethod("getError").invoke(account) as? String }
                    .getOrNull()?.takeIf { it.isNotBlank() }
                Log.w("QiraatCloud", "Sign-in did not establish a session")
                accountError ?: CloudAuthError.REJECTED.text
            } else {
                null
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Log.w("QiraatCloud", "Native sign-in completion failed")
            CloudAuthError.REJECTED.text
        } finally {
            profile = null
        }
    }

    /**
     * Google sign-in needs the provider's own page, which the approved module reached through the browser. The
     * account already saved the pending sign-in before calling [start], so the browser round trip finishes through
     * the app's callback link exactly as it did before.
     */
    private fun openBrowser(context: Context, uri: Uri) {
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, uri)
            .putExtra("android.support.customtabs.extra.TOOLBAR_COLOR", TOOLBAR_COLOR)
            .putExtra("androidx.browser.customtabs.extra.TOOLBAR_COLOR", TOOLBAR_COLOR)
        runCatching { context.startActivity(intent) }
    }

    private const val TOOLBAR_COLOR = -0xe3c5d9

    private fun text(account: Any, getter: String): String = account.javaClass.getMethod(getter).invoke(account) as String

    private suspend fun finish(account: Any, callback: Uri) {
        val method = account.javaClass.getMethod("finishSignIn", Uri::class.java, Continuation::class.java)
        suspendCoroutineUninterceptedOrReturn<Any?> { continuation -> method.invoke(account, callback, continuation) }
    }

    fun openRecovery(context: Context, origin: String) {
        val target = Uri.parse(origin).buildUpon().appendPath("auth").appendPath("recover").build()
        if (target.scheme == "https" && target.host != null) openBrowser(context, target)
    }

    @Composable
    internal fun SignInForm(
        initialCreate: Boolean,
        onClose: (() -> Unit)?,
        onGoogle: (() -> Unit)?,
        onRecovery: () -> Unit,
        onFirebaseReset: (suspend (String) -> Unit)? = null,
        onSubmit: suspend (String, String, Boolean) -> String?,
    ) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val arabic = remember(context) {
            context.getSharedPreferences("reader_settings", Context.MODE_PRIVATE)
                .getString("app:language:v1", "ar") != "en"
        }
        val logo by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, context) {
            value = withContext(Dispatchers.IO) {
                context.assets.open("qiraat-login.png").use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
            }
        }
        var creating by remember { mutableStateOf(initialCreate) }
        var email by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        var resetStatus by remember { mutableStateOf<String?>(null) }

        fun recover() {
            val reset = onFirebaseReset
            if (reset == null) {
                onRecovery()
                return
            }
            if (busy || email.isBlank()) return
            val address = email
            busy = true
            error = null
            scope.launch {
                try {
                    reset(address)
                    resetStatus = if (arabic) "إذا كان الحساب موجودًا فسيصلك بريد لاستعادة كلمة المرور."
                        else "If the account exists, you’ll receive a password reset email."
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    resetStatus = if (arabic) "تعذر طلب استعادة كلمة المرور." else "Couldn’t request a password reset."
                } finally {
                    busy = false
                }
            }
        }

        fun submit() {
            if (busy || email.isBlank() || password.isEmpty()) return
            val secret = password
            val address = email
            val create = creating
            busy = true
            error = null
            scope.launch {
                try {
                    val failure = onSubmit(address, secret, create)
                    if (failure == null) onClose?.invoke() else error = failure
                } finally {
                    password = ""
                    busy = false
                }
            }
        }

        val emailLabel = if (arabic) "البريد الإلكتروني" else "Email address"
        val passwordLabel = if (arabic) "كلمة المرور" else "Password"
        val submitLabel = if (creating) {
            if (arabic) "إنشاء حساب" else "Create account"
        } else {
            if (arabic) "تسجيل الدخول" else "Sign in"
        }

        CompositionLocalProvider(LocalLayoutDirection provides if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr) {
            Surface(color = MaterialTheme.colorScheme.background, shape = RoundedCornerShape(20.dp)) {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding()
                        .padding(horizontal = 24.dp, vertical = 26.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(22.dp),
                ) {
                    logo?.let {
                        Image(it, contentDescription = null, modifier = Modifier.size(76.dp).clip(RoundedCornerShape(17.dp)))
                    }
                    Text(
                        if (creating) {
                            if (arabic) "إنشاء حساب في القراءات" else "Create a Qiraat account"
                        } else {
                            if (arabic) "تسجيل الدخول إلى القراءات" else "Sign in to Qiraat"
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    Column(Modifier.widthIn(max = 390.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(emailLabel, style = MaterialTheme.typography.labelLarge)
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            OutlinedTextField(
                                value = email, onValueChange = { email = it }, enabled = !busy, singleLine = true,
                                modifier = Modifier.fillMaxWidth().semantics { contentDescription = emailLabel },
                                shape = RoundedCornerShape(12.dp),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                            )
                        }
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            if (maxWidth < 260.dp) {
                                Column {
                                    Text(passwordLabel, style = MaterialTheme.typography.labelLarge)
                                    if (!creating) TextButton(enabled = !busy && (onFirebaseReset == null || email.isNotBlank()), onClick = ::recover) {
                                        Text(if (arabic) "نسيت كلمة المرور؟" else "Forgot password?")
                                    }
                                }
                            } else {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text(passwordLabel, style = MaterialTheme.typography.labelLarge)
                                    if (!creating) TextButton(enabled = !busy && (onFirebaseReset == null || email.isNotBlank()), onClick = ::recover) {
                                        Text(if (arabic) "نسيت كلمة المرور؟" else "Forgot password?")
                                    }
                                }
                            }
                        }
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            OutlinedTextField(
                                value = password, onValueChange = { password = it }, enabled = !busy, singleLine = true,
                                modifier = Modifier.fillMaxWidth().semantics { contentDescription = passwordLabel },
                                shape = RoundedCornerShape(12.dp),
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(onGo = { submit() }),
                            )
                        }
                        resetStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                        Button(
                            onClick = { submit() }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF144D57), contentColor = Color.White),
                            enabled = !busy && email.isNotBlank() && password.isNotEmpty(),
                        ) {
                            if (busy) CircularProgressIndicator(Modifier.padding(end = 8.dp).size(16.dp), strokeWidth = 2.dp)
                            Text(submitLabel, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (onGoogle != null) {
                        Row(
                            Modifier.widthIn(max = 390.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
                        ) {
                            HorizontalDivider(Modifier.weight(1f))
                            Text(if (arabic) "أو" else "or")
                            HorizontalDivider(Modifier.weight(1f))
                        }
                        OutlinedButton(
                            onClick = onGoogle, enabled = !busy,
                            modifier = Modifier.widthIn(max = 390.dp).fillMaxWidth().heightIn(min = 48.dp),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("G", color = Color(0xFF2762BC), fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(end = 10.dp))
                            Text(if (arabic) "المتابعة بحساب Google" else "Continue with Google")
                        }
                    }
                    TextButton(onClick = { creating = !creating; error = null; password = ""; resetStatus = null }, enabled = !busy) {
                        Text(if (creating) {
                            if (arabic) "لديك حساب؟ سجّل الدخول" else "Already have an account? Sign in"
                        } else {
                            if (arabic) "جديد في القراءات؟ أنشئ حسابًا" else "New to Qiraat? Create an account"
                        }, textAlign = TextAlign.Center)
                    }
                    if (onClose != null) TextButton(onClick = onClose, enabled = !busy) {
                        Text(if (arabic) "إلغاء" else "Cancel")
                    }
                }
            }
        }
    }
}
