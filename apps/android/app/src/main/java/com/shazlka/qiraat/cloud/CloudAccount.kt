package com.shazlka.qiraat.cloud

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.util.Base64
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import com.shazlka.qiraat.BuildConfig
import com.shazlka.qiraat.reader.ReaderViewModel
import com.shazlka.qiraat.ui.QiraatTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

class CloudAccount private constructor(private val context: Context) {
    internal var httpTransport: HttpTransport = UrlConnectionTransport
    private val firebaseAuth
        get() = BuildConfig.QIRAAT_FIREBASE_API_KEY.takeIf { it.startsWith("AIza") }
            ?.let { FirebaseEmailAuth(it, httpTransport) }

    val usesFirebase: Boolean get() = BuildConfig.QIRAAT_FIREBASE_API_KEY.startsWith("AIza")
    val origin: String = if (usesFirebase) FIREBASE_ORIGIN else BuildConfig.QIRAAT_CLOUD_ORIGIN.trimEnd('/')
    val issuer: String = if (usesFirebase) origin else BuildConfig.QIRAAT_CLOUD_ISSUER.trimEnd('/')
    val clientId: String = BuildConfig.QIRAAT_CLOUD_CLIENT_ID
    val redirect: String = "$origin/auth/mobile-callback"
    val configured: Boolean
        get() = usesFirebase || (origin.startsWith("https://") && issuer.startsWith("https://") && clientId.isNotBlank())

    private val credentials = CloudCredentials(context)
    private var pending: Pending? = null

    var session: Session? by mutableStateOf(restoreSession())
        private set
    var preparing: Boolean by mutableStateOf(needsSetup())
        private set
    var busy: Boolean by mutableStateOf(false)
        private set
    var error: String? by mutableStateOf(null)
        private set
    var lastSync: Long? by mutableStateOf(null)
        private set
    var conflicts: Map<ProgressDataset, ProgressSnapshot> by mutableStateOf(emptyMap())
        private set

    val id: String? get() = session?.id

    val directory: File?
        get() = id?.let {
            File(context.noBackupFilesDir, "cloud-accounts/${ProgressDataset.sha256("$issuer|$it")}")
        }

    val displayName: String
        get() {
            val sess = session ?: return "غير مسجل الدخول"
            if (!sess.name.isNullOrBlank()) return sess.name
            if (!sess.email.isNullOrBlank()) return sess.email.substringBefore('@')
            return "مستخدم Qiraat #${sess.id.take(6)}"
        }

    val accountEmail: String? get() = session?.email

    val syncStatus: SyncStatus
        get() = when {
            session == null -> SyncStatus.NOT_LOGGED_IN
            busy -> SyncStatus.SYNCING
            conflicts.isNotEmpty() -> SyncStatus.CONFLICT
            error != null -> SyncStatus.ERROR
            else -> SyncStatus.SYNCED
        }

    enum class AuthMode { SIGN_IN, SIGN_UP, GOOGLE }
    enum class Resolution { CLOUD, DEVICE }
    enum class SyncStatus { NOT_LOGGED_IN, SYNCING, SYNCED, CONFLICT, ERROR }

    private data class Pending(val verifier: String, val state: String)

    data class Session(
        val id: String,
        val access: String,
        val refresh: String?,
        val expiry: Long,
        val email: String? = null,
        val name: String? = null,
    )

    private fun setupMarker(): File? = directory?.let { File(it, "setup-completed") }

    fun needsSetup(): Boolean = setupMarker()?.exists() == false

    fun finishSetup() {
        if (busy) return
        val marker = setupMarker() ?: return
        try {
            marker.parentFile?.mkdirs()
            marker.writeText("")
            preparing = false
        } catch (_: Exception) {
            error = "تعذر حفظ إعدادات الحساب."
        }
    }

    fun openRecovery(activity: Context) = NativeSignIn.openRecovery(activity, origin)

    suspend fun sendFirebaseReset(email: String) {
        requireNotNull(firebaseAuth).sendReset(email.trim())
    }

    suspend fun sendFirebaseVerification() {
        check(!busy)
        busy = true
        error = null
        try {
            val auth = requireNotNull(firebaseAuth)
            val token = accessToken()
            auth.sendVerification(token)
        } finally {
            busy = false
        }
    }

    suspend fun accessToken(): String = FirebaseV13Bridge.accessToken(this)

    fun openSignIn(activityContext: Context, mode: AuthMode = AuthMode.SIGN_IN) {
        if (!configured || busy || session != null) return
        error = null
        if (usesFirebase) {
            val activity = generateSequence(activityContext) { (it as? ContextWrapper)?.baseContext }
                .filterIsInstance<ComponentActivity>()
                .firstOrNull()
            if (activity == null) {
                error = SIGN_IN_ERROR
                return
            }
            val dialog = ComponentDialog(activity)
            dialog.window?.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE,
            )
            dialog.setContentView(ComposeView(activity).apply {
                setContent {
                    QiraatTheme {
                        NativeSignIn.SignInForm(
                            initialCreate = mode == AuthMode.SIGN_UP,
                            onClose = dialog::dismiss,
                            onGoogle = null,
                            onRecovery = { openRecovery(activity) },
                            onFirebaseReset = ::sendFirebaseReset,
                        ) { email, password, create ->
                            signIn(email, password, create)
                            error
                        }
                    }
                }
            })
            dialog.show()
            dialog.window?.setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
            )
            return
        }

        val verifier = random()
        val state = random()
        pending = Pending(verifier, state)
        val challenge = encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val uri = Uri.parse("$issuer/oauth2/authorize").buildUpon()
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("redirect_uri", redirect)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("scope", "openid profile email offline_access")
            .appendQueryParameter("resource", origin)
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("state", state)
            .build()
        if (mode != AuthMode.GOOGLE && NativeSignIn.start(this, activityContext, mode, uri)) return
        runCatching { activityContext.startActivity(Intent(Intent.ACTION_VIEW, uri)) }.onFailure {
            pending = null
            error = SIGN_IN_ERROR
        }
    }

    suspend fun finishSignIn(callback: Uri) {
        if (usesFirebase || !NativeSignIn.validCallback(callback)) return
        val flow = pending ?: return
        if (busy || session != null || callback.getQueryParameters("state").singleOrNull() != flow.state) return
        pending = null
        val code = callback.getQueryParameters("code").singleOrNull()
        if (code.isNullOrBlank() || code.length > 2048 || callback.getQueryParameter("error") != null) {
            error = SIGN_IN_ERROR
            return
        }
        busy = true
        try {
            val tokens = token(
                mapOf(
                    "grant_type" to "authorization_code",
                    "code" to code,
                    "code_verifier" to flow.verifier,
                    "redirect_uri" to redirect,
                ),
            )
            val identity = request("$origin/v1/account", tokens.getString("access_token"))
            NativeSignIn.enrich(identity)
            save(
                tokens = tokens,
                id = identity.getString("id"),
                fallbackRefresh = null,
                email = identity.optString("email").ifBlank { null },
                name = identity.optString("name").ifBlank { null },
            )
            preparing = needsSetup()
            error = null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = SIGN_IN_ERROR
        } finally {
            busy = false
        }
    }

    /** Signs in or registers with email and password entirely inside the app. No browser is opened. */
    suspend fun signIn(email: String, password: String, create: Boolean) {
        if (!configured || busy || session != null) return
        busy = true
        error = null
        try {
            val auth = firebaseAuth
            if (auth != null) {
                val address = email.trim()
                require(
                    address.isNotEmpty() && address.toByteArray().size <= 254 &&
                        password.isNotEmpty() && password.toByteArray().size <= 4096,
                )
                val credential = auth.signIn(address, password, create)
                save(credential.tokens, credential.uid, null, address, null)
                preparing = needsSetup()
                return
            }
            val verifier = random()
            val state = random()
            val challenge = encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
            val trimmed = email.trim()
            val code = withContext(Dispatchers.IO) {
                CloudAuthClient(origin, issuer, clientId).authorize(trimmed, password, create, challenge, state)
            }
            val tokens = token(
                mapOf(
                    "grant_type" to "authorization_code",
                    "code" to code,
                    "code_verifier" to verifier,
                    "redirect_uri" to redirect,
                ),
            )
            val identity = request("$origin/v1/account", tokens.getString("access_token"))
            val resolvedEmail = identity.optString("email").ifBlank { trimmed }
            val resolvedName = identity.optString("name").ifBlank { if (create) trimmed.substringBefore('@') else null }
            save(tokens, identity.getString("id"), null, resolvedEmail, resolvedName)
            preparing = needsSetup()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: FirebaseEmailAuth.Failure) {
            error = failure.userMessage
        } catch (failure: CloudAuthException) {
            error = failure.error.text
        } catch (_: Exception) {
            error = SIGN_IN_ERROR
        } finally {
            busy = false
        }
    }

    /** Routes all sync requests to [SyncEngine.sync], preserving its syncedStamp-before-capture and off-main I/O. */
    suspend fun sync(
        model: ReaderViewModel,
        dataset: ProgressDataset? = null,
        resolution: Resolution? = null,
        force: Boolean = false,
    ): Boolean = SyncEngine.sync(this, model, dataset, resolution, force)

    /** Copies guest SQLite progress into the signed-in account off the main thread, syncs, and finishes setup. */
    suspend fun copyGuestProgress(model: ReaderViewModel) {
        val localDir = directory ?: return
        if (busy || session == null || localDir != model.cloudDirectory) return
        busy = true
        error = null
        try {
            var copiedAny = false
            for (dataset in ProgressDataset.entries) {
                val guest = withContext(Dispatchers.IO) { guestSnapshot(dataset) }
                if (!dataset.hasProgress(guest)) continue
                withContext(Dispatchers.IO) {
                    if (directory != localDir || model.cloudDirectory != localDir) {
                        throw IllegalStateException(CHANGED_ERROR)
                    }
                    when (dataset) {
                        ProgressDataset.KHATMA -> synchronized(model.readingDb) {
                            val current = model.readingDb.cloudSnapshot()
                            if (!dataset.hasProgress(current)) {
                                model.readingDb.applyCloudChanges(guest, current)
                            }
                        }
                        ProgressDataset.MEMORIZATION -> synchronized(model.memorizationDb) {
                            val current = model.memorizationDb.cloudSnapshot()
                            if (!dataset.hasProgress(current)) {
                                model.memorizationDb.applyCloudChanges(guest, current)
                            }
                        }
                    }
                }
                when (dataset) {
                    ProgressDataset.KHATMA -> {
                        withContext(Dispatchers.IO) { model.readingTracker.reloadFromDatabase() }
                        withContext(Dispatchers.Main.immediate) { model.refreshBookmarkState() }
                    }
                    ProgressDataset.MEMORIZATION -> {
                        withContext(Dispatchers.IO) { model.memorizationStore.reloadFromDatabase() }
                    }
                }
                copiedAny = true
            }
            busy = false
            val synced = if (copiedAny) sync(model) else true
            if (synced) {
                withContext(Dispatchers.IO) {
                    setupMarker()?.apply {
                        parentFile?.mkdirs()
                        writeText("")
                    }
                }
                preparing = false
            }
        } catch (cancelled: CancellationException) {
            busy = false
            throw cancelled
        } catch (_: Exception) {
            busy = false
            error = "تعذر نسخ تقدم الضيف. حاول مرة أخرى."
        }
    }

    fun guestSnapshot(dataset: ProgressDataset): ProgressSnapshot {
        val fileName = when (dataset) {
            ProgressDataset.KHATMA -> "mushaf_reading.sqlite"
            ProgressDataset.MEMORIZATION -> "mushaf_memorization.sqlite"
        }
        val dbFile = context.getDatabasePath(fileName).takeIf { it.exists() }
            ?: File(context.filesDir, fileName).takeIf { it.exists() }
            ?: return ProgressDeltaCodec.emptySnapshot(dataset)
        return SnapshotIO.captureReadOnlySnapshot(dbFile, dataset)
    }

    /** Best effort: tells the server to forget the refresh token. Signing out never waits for or depends on it. */
    private fun revoke(refresh: String?) {
        if (refresh.isNullOrBlank() || usesFirebase) return
        val form = mapOf("token" to refresh, "token_type_hint" to "refresh_token", "client_id" to clientId)
            .entries.joinToString("&") { (key, value) -> "$key=${URLEncoder.encode(value, "UTF-8")}" }
        Thread {
            runCatching {
                UrlConnectionTransport.execute(
                    "POST",
                    "$issuer/oauth2/revoke",
                    mapOf("Content-Type" to "application/x-www-form-urlencoded"),
                    form,
                )
            }
        }.start()
    }

    fun signOut() {
        if (busy) return
        revoke(session?.refresh)
        credentials.clear()
        session = null
        preparing = false
        error = null
        lastSync = null
        conflicts = emptyMap()
    }

    private suspend fun token(fields: Map<String, String>, isRefresh: Boolean = false): JSONObject {
        val form = fields + mapOf("client_id" to clientId, "resource" to origin)
        val encoded = form.entries.joinToString("&") { (key, value) -> "$key=${URLEncoder.encode(value, "UTF-8")}" }
        val reply = withContext(Dispatchers.IO) {
            try {
                httpTransport.execute(
                    "POST",
                    "$issuer/oauth2/token",
                    mapOf("Content-Type" to "application/x-www-form-urlencoded", "Accept" to "application/json"),
                    encoded,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IOException) {
                throw IllegalStateException(if (isRefresh) UNAVAILABLE_ERROR else SIGN_IN_ERROR)
            }
        }
        if (reply.status in 200..299) return JSONObject(reply.body)
        val errorCode = runCatching { JSONObject(reply.body).optString("error").lowercase() }.getOrDefault("")
        if (isRefresh && (reply.status == 400 || reply.status == 401) &&
            (errorCode == "invalid_grant" || errorCode == "invalid_client" || errorCode == "unauthorized_client")
        ) {
            clearExpiredSession()
            throw IllegalStateException(SIGN_IN_EXPIRED_ERROR)
        }
        throw IllegalStateException(if (isRefresh) UNAVAILABLE_ERROR else SIGN_IN_ERROR)
    }

    private fun clearExpiredSession() {
        credentials.clear()
        session = null
        preparing = false
        conflicts = emptyMap()
    }

    private class UnauthorizedHttpException : IllegalStateException(SIGN_IN_ERROR)

    /** 3-arg overload preserved for SyncReflectionContractTest and legacy reflection fallback. */
    private fun save(tokens: JSONObject, id: String, fallbackRefresh: String?) {
        save(tokens, id, fallbackRefresh, null, null)
    }

    /** 5-arg overload used by SyncEngine.persistSession and FirebaseV13Bridge.submit. */
    private fun save(
        tokens: JSONObject,
        id: String,
        fallbackRefresh: String?,
        email: String?,
        name: String?,
    ) {
        val refresh = tokens.optString("refresh_token").ifBlank { fallbackRefresh }
        val access = tokens.getString("access_token")
        val expiresIn = tokens.optLong("expires_in", 3600L)
        val expiry = System.currentTimeMillis() + expiresIn * 1000L
        val resolvedEmail = email?.takeIf { it.isNotBlank() } ?: session?.email
        val resolvedName = name?.takeIf { it.isNotBlank() } ?: session?.name
        val saved = Session(id, access, refresh, expiry, resolvedEmail, resolvedName)
        val json = JSONObject()
            .put("issuer", issuer)
            .put("id", id)
            .put("access", access)
            .put("refresh", refresh ?: "")
            .put("expiry", expiry)
        if (resolvedEmail != null) json.put("email", resolvedEmail)
        if (resolvedName != null) json.put("name", resolvedName)
        credentials.write(json.toString())
        session = saved
    }

    private fun restoreSession(): Session? = if (!configured) null else runCatching {
        val value = JSONObject(credentials.read() ?: return null)
        if (value.optString("issuer") != issuer) return null
        Session(
            id = value.getString("id"),
            access = value.getString("access"),
            refresh = value.optString("refresh").ifBlank { null },
            expiry = value.getLong("expiry"),
            email = value.optString("email").ifBlank { null },
            name = value.optString("name").ifBlank { null },
        )
    }.getOrNull()

    private suspend fun request(
        url: String,
        access: String? = null,
        method: String = "GET",
        body: String? = null,
        contentType: String = "application/json",
    ): JSONObject = withContext(Dispatchers.IO) {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = NETWORK_TIMEOUT_MS
            connection.readTimeout = NETWORK_TIMEOUT_MS
            connection.requestMethod = method
            connection.setRequestProperty("Accept", "application/json")
            access?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            body?.let {
                val bytes = it.toByteArray(Charsets.UTF_8)
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.setRequestProperty("Content-Type", contentType)
                connection.outputStream.use { stream -> stream.write(bytes) }
            }
            when (connection.responseCode) {
                in 200..299 -> connection.inputStream.bufferedReader(Charsets.UTF_8).use {
                    val text = it.readText()
                    if (text.isBlank()) JSONObject() else JSONObject(text)
                }
                401 -> throw UnauthorizedHttpException()
                400 -> throw IllegalStateException(SIGN_IN_ERROR)
                409 -> throw IllegalStateException(CHANGED_ERROR)
                else -> throw IllegalStateException("HTTP ${connection.responseCode}")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun random(): String = encode(ByteArray(32).apply { SecureRandom().nextBytes(this) })
    private fun encode(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    companion object {
        const val LIVE_SYNC_INTERVAL_MS = 5_000L
        const val NETWORK_TIMEOUT_MS = 30_000
        private const val FIREBASE_ORIGIN = "https://qiraat-mobile-sync.firebaseapp.com"
        const val SIGN_IN_ERROR = "تعذر تسجيل الدخول. حاول مرة أخرى."
        private const val SIGN_IN_EXPIRED_ERROR = "انتهت جلسة السحابة. يرجى تسجيل الدخول مرة أخرى."
        private const val UNAVAILABLE_ERROR = "تعذر الاتصال بالسحابة. بياناتك محفوظة على الجهاز."
        const val CHANGED_ERROR = "تغيّرت البيانات أثناء المزامنة. أعد المحاولة."
        @Volatile
        private var instance: CloudAccount? = null

        fun get(context: Context): CloudAccount =
            instance ?: synchronized(this) {
                instance ?: CloudAccount(context.applicationContext).also { instance = it }
            }
    }
}
