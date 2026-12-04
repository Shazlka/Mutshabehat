package com.shazlka.qiraat.cloud

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.AtomicFile
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.shazlka.qiraat.BuildConfig
import com.shazlka.qiraat.memorization.SQLiteMemorizationDatabase
import com.shazlka.qiraat.reader.ReaderViewModel
import com.shazlka.qiraat.reading.QuranReadingDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    private val firebaseAuth get() = BuildConfig.QIRAAT_FIREBASE_API_KEY.takeIf { it.startsWith("AIza") }?.let { FirebaseEmailAuth(it, httpTransport) }
    val usesFirebase: Boolean get() = BuildConfig.QIRAAT_FIREBASE_API_KEY.startsWith("AIza")
    val liveSyncIntervalMs: Long
        get() = if (!usesFirebase) LIVE_SYNC_INTERVAL_MS else when {
            consecutiveNoChangePolls < 2 -> 30_000L
            consecutiveNoChangePolls < 5 -> 60_000L
            else -> 120_000L
        }
    private val origin = if (usesFirebase) "https://qiraat-mobile-sync.firebaseapp.com" else BuildConfig.QIRAAT_CLOUD_ORIGIN.trimEnd('/')
    private val issuer = if (usesFirebase) origin else BuildConfig.QIRAAT_CLOUD_ISSUER.trimEnd('/')
    private val clientId = BuildConfig.QIRAAT_CLOUD_CLIENT_ID
    val configured = usesFirebase || origin.startsWith("https://") && issuer.startsWith("https://") && clientId.isNotBlank()
    private val redirect = "$origin/auth/mobile-callback"
    private val credentials = CloudCredentials(context)
    private val refreshMutex = Mutex()
    private val syncMutex = Mutex()
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val stamps = mutableMapOf<ProgressDataset, Long?>()
    private val cachedManifests = mutableMapOf<ProgressDataset, FirebaseProgress.Manifest>()
    private val scheduledJobs = mutableMapOf<ProgressDataset, Job>()
    private val pendingDatasets = mutableSetOf<ProgressDataset>()
    private val lastScreenSyncAt = mutableMapOf<ProgressDataset, Long>()
    private var allowV2Writes = true
    private var consecutiveNoChangePolls = 0
    private var session by mutableStateOf(restoreSession())
    private var pending: Pending? = null
    val id: String? get() = session?.id
    val directory: File? get() = id?.let {
        File(context.noBackupFilesDir, "cloud-accounts/${ProgressDataset.sha256("$issuer|$it")}")
    }
    var preparing by mutableStateOf(needsSetup())
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var lastSync by mutableStateOf<Long?>(null)
        private set
    var conflicts by mutableStateOf<Map<ProgressDataset, Int>>(emptyMap())
        private set

    enum class Resolution { DEVICE, CLOUD }
    private data class Pending(val verifier: String, val state: String)
    private data class Session(val id: String, val access: String, val refresh: String?, val expiry: Long)
    private data class Baseline(val revision: Int, val hash: String)

    private fun setupMarker() = directory?.let { File(it, "setup-completed") }

    private fun needsSetup() = setupMarker()?.exists() == false

    fun finishSetup() {
        if (busy) return
        val marker = setupMarker() ?: return
        try {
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
        val auth = requireNotNull(firebaseAuth)
        val token = accessToken()
        auth.sendVerification(token)
    }

    fun openSignIn(activity: Context) {
        if (!configured || busy || session != null || usesFirebase) return
        error = null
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
        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, uri)) }.onFailure {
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
            val tokens = token(mapOf("grant_type" to "authorization_code", "code" to code,
                "code_verifier" to flow.verifier, "redirect_uri" to redirect))
            val identity = request("$origin/v1/account", tokens.getString("access_token"))
            save(tokens, identity.getString("id"))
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
                require(address.isNotEmpty() && address.toByteArray().size <= 254
                    && password.isNotEmpty() && password.toByteArray().size <= 4096)
                val credential = auth.signIn(address, password, create)
                save(credential.tokens, credential.uid)
                preparing = needsSetup()
                return
            }
            val verifier = random()
            val state = random()
            val challenge = encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
            val code = withContext(Dispatchers.IO) {
                CloudAuthClient(origin, issuer, clientId).authorize(email.trim(), password, create, challenge, state)
            }
            val tokens = token(mapOf("grant_type" to "authorization_code", "code" to code,
                "code_verifier" to verifier, "redirect_uri" to redirect))
            val identity = request("$origin/v1/account", tokens.getString("access_token"))
            save(tokens, identity.getString("id"))
            preparing = needsSetup()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: FirebaseEmailAuth.InvalidCredentials) {
            error = INVALID_CREDENTIALS_ERROR
        } catch (failure: CloudAuthException) {
            error = failure.error.text
        } catch (_: Exception) {
            error = SIGN_IN_ERROR
        } finally {
            busy = false
        }
    }

    /** Best effort: tells the server to forget the refresh token. Signing out never waits for or depends on it. */
    private fun revoke(refresh: String?) {
        if (refresh == null || usesFirebase) return
        val form = mapOf("token" to refresh, "token_type_hint" to "refresh_token", "client_id" to clientId)
            .entries.joinToString("&") { (key, value) -> "$key=${URLEncoder.encode(value, "UTF-8")}" }
        Thread {
            runCatching {
                UrlConnectionTransport.execute("POST", "$issuer/oauth2/revoke",
                    mapOf("Content-Type" to "application/x-www-form-urlencoded"), form)
            }
        }.start()
    }

    fun signOut() {
        if (busy) return
        revoke(session?.refresh)
        scheduledJobs.values.forEach { it.cancel() }
        scheduledJobs.clear()
        pendingDatasets.clear()
        stamps.clear()
        cachedManifests.clear()
        consecutiveNoChangePolls = 0
        credentials.clear()
        session = null
        preparing = false
        error = null
        lastSync = null
        conflicts = emptyMap()
    }

    fun scheduleSync(
        model: ReaderViewModel,
        dataset: ProgressDataset,
        delayMs: Long = 2_000L,
        coalesceWithoutReset: Boolean = false,
    ) {
        if (session == null || preparing || directory != model.cloudDirectory) return
        pendingDatasets.add(dataset)
        consecutiveNoChangePolls = 0
        if (coalesceWithoutReset && scheduledJobs[dataset]?.isActive == true) return
        scheduledJobs[dataset]?.cancel()
        scheduledJobs[dataset] = backgroundScope.launch {
            delay(maxOf(200L, delayMs))
            scheduledJobs.remove(dataset)
            sync(model, dataset = dataset)
        }
    }

    fun flushPendingSync(model: ReaderViewModel) {
        if (session == null || preparing || pendingDatasets.isEmpty() || directory != model.cloudDirectory) return
        scheduledJobs.values.forEach { it.cancel() }
        scheduledJobs.clear()
        val dirty = pendingDatasets.toList()
        backgroundScope.launch {
            withContext(NonCancellable) {
                for (item in dirty) {
                    sync(model, dataset = item)
                }
            }
        }
    }

    suspend fun syncOnScreenAppear(model: ReaderViewModel, dataset: ProgressDataset) {
        if (session == null || preparing || directory != model.cloudDirectory) return
        val now = System.currentTimeMillis()
        if (dataset in pendingDatasets || now - (lastScreenSyncAt[dataset] ?: 0L) >= 10_000L) {
            lastScreenSyncAt[dataset] = now
            sync(model, dataset = dataset)
        }
    }

    suspend fun sync(model: ReaderViewModel, dataset: ProgressDataset? = null, resolution: Resolution? = null,
                     importGuest: Boolean = false): Boolean = syncMutex.withLock {
        val localDirectory = directory ?: return@withLock false
        if (busy || localDirectory != model.cloudDirectory) return@withLock false
        busy = true
        error = null
        try {
            val firebase = firebaseProgress()

            // 1-read fast path: check shared `meta` document before reading per-dataset manifests.
            if (firebase != null && dataset == null && resolution == null && !importGuest &&
                conflicts.isEmpty() && pendingDatasets.isEmpty()
            ) {
                val metaRevs = runCatching { firebase.readMeta() }.getOrNull()
                if (metaRevs != null) {
                    val allIdle = ProgressDataset.entries.all { item ->
                        val base = withContext(Dispatchers.IO) {
                            readBaseline(File(localDirectory, "${item.path}-baseline.json"))
                        }
                        val stamp = withContext(Dispatchers.IO) { databaseStamp(model, item) }
                        val hasCached = withContext(Dispatchers.IO) { snapshotCacheFile(localDirectory, item).exists() }
                        base != null && base.revision == (metaRevs[item] ?: 0) && stamp != null && stamps[item] == stamp && hasCached
                    }
                    if (allIdle) {
                        lastSync = System.currentTimeMillis()
                        consecutiveNoChangePolls = (consecutiveNoChangePolls + 1).coerceAtMost(10)
                        return@withLock true
                    }
                }
            }

            var anyChanged = false
            for (item in dataset?.let(::listOf) ?: ProgressDataset.entries) {
                try {
                    var changed = false
                    for (attempt in 0..1) {
                        try {
                            changed = syncOne(model, localDirectory, item, resolution, importGuest, firebase)
                            break
                        } catch (_: FirebaseProgress.Changed) {
                            if (attempt == 0 && !importGuest && resolution == null) {
                                cachedManifests.remove(item)
                                continue
                            }
                            throw IllegalStateException(CHANGED_ERROR)
                        }
                    }
                    if (changed) anyChanged = true
                    pendingDatasets.remove(item)
                    lastSync = System.currentTimeMillis()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    error = when (failure.message) {
                        CHANGED_ERROR, SIGN_IN_ERROR, SIGN_IN_EXPIRED_ERROR, UNAVAILABLE_ERROR -> failure.message
                        else -> "تعذر مزامنة التقدّم. بياناتك محفوظة على الجهاز."
                    }
                    if (session == null) break
                }
            }
            consecutiveNoChangePolls = if (anyChanged) 0 else (consecutiveNoChangePolls + 1).coerceAtMost(10)
        } finally {
            busy = false
        }
        error == null && (dataset?.let { it !in conflicts } ?: conflicts.isEmpty())
    }

    private suspend fun syncOne(
        model: ReaderViewModel,
        localDirectory: File,
        item: ProgressDataset,
        resolution: Resolution?,
        importGuest: Boolean,
        firebase: FirebaseProgress?,
    ): Boolean {
        var access = if (firebase == null) accessToken() else ""
        val endpoint = "$origin/v1/progress/${item.path}"
        val file = AtomicFile(File(localDirectory, "${item.path}-baseline.json"))
        val base = withContext(Dispatchers.IO) { readBaseline(File(localDirectory, "${item.path}-baseline.json")) }
        var cachedBase = withContext(Dispatchers.IO) { readCachedSnapshot(localDirectory, item) }
        val currentStamp = withContext(Dispatchers.IO) { databaseStamp(model, item) }
        val openConflict = conflicts[item]
        val knownRevision = if (importGuest) 0 else (openConflict ?: base?.revision ?: 0)

        val remoteRevision: Int
        val remoteUnchanged: Boolean
        var incoming: ProgressSnapshot?
        if (firebase != null) {
            val outcome = firebase.readResult(item, knownRevision, cachedBase)
            outcome.manifest?.let { cachedManifests[item] = it }
            remoteRevision = outcome.revision
            remoteUnchanged = outcome.unchanged
            incoming = outcome.snapshot
        } else {
            val lookup = if (importGuest) endpoint else "$endpoint?known=$knownRevision"
            val (response, currentAccess) = requestWithRefresh(lookup, access)
            access = currentAccess
            remoteRevision = response.getInt("revision")
            remoteUnchanged = response.optBoolean("unchanged")
            incoming = withContext(Dispatchers.Default) { response.optJSONObject("snapshot")?.let(item::decode) }
        }

        if (remoteUnchanged && !importGuest && resolution == null && openConflict == null &&
            currentStamp != null && stamps[item] == currentStamp && base != null && cachedBase != null
        ) {
            conflicts = conflicts - item
            return false
        }

        // This stamp belongs to the database state the following capture can contain. Never refresh it after an upload.
        var syncedStamp = withContext(Dispatchers.IO) { databaseStamp(model, item) }
        val local = snapshot(model, item)
        val hash = withContext(Dispatchers.Default) { item.fingerprint(local) }
        if (cachedBase == null && base != null && base.hash == hash) {
            cachedBase = local
            withContext(Dispatchers.IO) { writeCachedSnapshot(localDirectory, item, local) }
        }

        val hasChanges = base?.let { it.hash != hash } ?: item.hasProgress(local)
        if (remoteUnchanged && !hasChanges) {
            if (syncedStamp != null) stamps[item] = syncedStamp
            conflicts = conflicts - item
            return false
        }

        val choice = resolution.takeIf { conflicts[item] == remoteRevision }
        var revision = remoteRevision
        var finalSnapshot = local
        when {
            importGuest -> {
                if (incoming != null || hasChanges) throw IllegalStateException(CHANGED_ERROR)
                val guest = withContext(Dispatchers.IO) { guestSnapshot(item) }
                if (!item.hasProgress(guest)) return false
                finalSnapshot = snapshot(model, item, guest, local)
                syncedStamp = withContext(Dispatchers.IO) { databaseStamp(model, item) }
                revision = upload(item, finalSnapshot, ProgressDeltaCodec.emptySnapshot(item), revision, endpoint, access, firebase)
            }
            incoming != null && withContext(Dispatchers.Default) { incoming == local } -> Unit
            incoming != null && (choice == Resolution.CLOUD || !hasChanges) -> {
                finalSnapshot = snapshot(model, item, incoming!!, local)
                syncedStamp = withContext(Dispatchers.IO) { databaseStamp(model, item) }
            }
            revision == 0 || choice == Resolution.DEVICE || base?.revision == revision -> {
                if (!hasChanges && revision == 0) return false
                var previousForDelta = cachedBase
                if (firebase != null && previousForDelta == null && revision > 0) {
                    val fetched = firebase.readResult(item, 0, null)
                    fetched.manifest?.let { cachedManifests[item] = it }
                    if (fetched.revision == revision) previousForDelta = fetched.snapshot
                }
                finalSnapshot = local
                revision = upload(item, local, previousForDelta, revision, endpoint, access, firebase)
            }
            incoming != null && choice == null -> {
                val commonBase = cachedBase ?: ProgressDeltaCodec.emptySnapshot(item)
                val merged = withContext(Dispatchers.Default) {
                    ProgressDeltaCodec.merge(item, commonBase, local, incoming!!)
                }
                if (merged == local) {
                    finalSnapshot = local
                } else {
                    finalSnapshot = snapshot(model, item, merged, local)
                    syncedStamp = withContext(Dispatchers.IO) { databaseStamp(model, item) }
                }
                if (merged != incoming) {
                    revision = upload(item, finalSnapshot, incoming, revision, endpoint, access, firebase)
                }
            }
            else -> {
                conflicts = conflicts + (item to revision)
                return true
            }
        }

        val appliedHash = withContext(Dispatchers.Default) { item.fingerprint(finalSnapshot) }
        withContext(Dispatchers.IO) {
            val output = file.startWrite()
            try {
                output.write(JSONObject().put("revision", revision).put("fingerprint", appliedHash).toString().toByteArray())
                file.finishWrite(output)
            } catch (failure: Exception) {
                file.failWrite(output)
                throw failure
            }
        }
        withContext(Dispatchers.IO) { writeCachedSnapshot(localDirectory, item, finalSnapshot) }
        stamps[item] = syncedStamp
        conflicts = conflicts - item
        return true
    }

    private fun readBaseline(file: File): Baseline? = runCatching {
        val value = JSONObject(file.readText())
        Baseline(value.getInt("revision"), value.optString("fingerprint").ifEmpty { value.getString("hash") })
    }.getOrNull()

    private fun snapshotCacheFile(directory: File, item: ProgressDataset) = File(directory, "${item.path}-snapshot.bin")

    private fun readCachedSnapshot(directory: File, item: ProgressDataset): ProgressSnapshot? = runCatching {
        val raw = snapshotCacheFile(directory, item).takeIf { it.exists() }?.readBytes() ?: return null
        val json = WireCompression.decompress(raw)
        item.decode(JSONObject(String(json, Charsets.UTF_8)))
    }.getOrNull()

    private fun writeCachedSnapshot(directory: File, item: ProgressDataset, snapshot: ProgressSnapshot) {
        runCatching {
            val file = snapshotCacheFile(directory, item)
            file.parentFile?.mkdirs()
            val encoded = item.encode(snapshot).toString().toByteArray(Charsets.UTF_8)
            val compressed = WireCompression.compress(encoded)
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeBytes(compressed)
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        }
    }

    private fun databaseStamp(model: ReaderViewModel, item: ProgressDataset): Long? = runCatching {
        val file = if (item == ProgressDataset.KHATMA) model.readingDb.databaseFile else model.memorizationDb.databaseFile
        listOf(file, File(file.path + "-wal")).sumOf { it.lastModified() * 31 + it.length() }
    }.getOrNull()

    private suspend fun snapshot(
        model: ReaderViewModel, item: ProgressDataset,
        replacement: ProgressSnapshot? = null, expected: ProgressSnapshot? = null,
    ): ProgressSnapshot {
        val scope = model.cloudDirectory
        val readingDb = if (item == ProgressDataset.KHATMA) model.readingDb else null
        val memorizationDb = if (readingDb == null) model.memorizationDb else null
        val result = withContext(Dispatchers.IO) {
            if (scope != model.cloudDirectory || scope != directory) throw IllegalStateException(CHANGED_ERROR)
            if (replacement == null) {
                val file = readingDb?.databaseFile ?: checkNotNull(memorizationDb).databaseFile
                SnapshotIO.captureReadOnlySnapshot(file, item)
            } else if (readingDb != null) {
                synchronized(readingDb) {
                    if (expected != null && readingDb.cloudSnapshot() != expected) throw IllegalStateException(CHANGED_ERROR)
                    readingDb.applyCloudChanges(replacement, expected)
                }
            } else {
                val database = checkNotNull(memorizationDb)
                synchronized(database) {
                    if (expected != null && database.cloudSnapshot() != expected) throw IllegalStateException(CHANGED_ERROR)
                    database.applyCloudChanges(replacement, expected)
                }
            }
        }
        if (scope != model.cloudDirectory || scope != directory) throw IllegalStateException(CHANGED_ERROR)
        if (replacement != null) {
            when (item) {
                ProgressDataset.KHATMA -> {
                    withContext(Dispatchers.IO) { model.readingTracker.reloadFromDatabase() }
                    withContext(Dispatchers.Main.immediate) { model.refreshBookmarkState() }
                }
                ProgressDataset.MEMORIZATION -> withContext(Dispatchers.IO) {
                    model.memorizationStore.reloadFromDatabase()
                }
            }
        }
        return result
    }

    private fun guestSnapshot(item: ProgressDataset): ProgressSnapshot = when (item) {
        ProgressDataset.KHATMA -> QuranReadingDatabase.open(context.getDatabasePath("mushaf_reading.sqlite")).use {
            it.cloudSnapshot()
        }
        ProgressDataset.MEMORIZATION -> SQLiteMemorizationDatabase.open(context.getDatabasePath("mushaf_memorization.sqlite")).use {
            it.cloudSnapshot()
        }
    }

    private fun firebaseProgress(): FirebaseProgress? {
        if (!usesFirebase) return null
        val uid = checkNotNull(session).id
        return FirebaseProgress(uid, token = { force ->
            check(session?.id == uid)
            accessToken(force)
        }, transport = httpTransport)
    }

    private suspend fun upload(item: ProgressDataset, snapshot: ProgressSnapshot, previousSnapshot: ProgressSnapshot?,
                               revision: Int, endpoint: String, access: String, firebase: FirebaseProgress?): Int {
        if (firebase != null) {
            val out = firebase.writeDelta(item, snapshot, previousSnapshot, cachedManifests[item], revision, allowV2Writes)
            if (!out.usedV2) {
                allowV2Writes = false
                cachedManifests.remove(item)
            } else if (out.manifest != null) {
                cachedManifests[item] = out.manifest
            }
            return out.revision
        }
        val encoded = withContext(Dispatchers.Default) { item.encode(snapshot) }
        val body = withContext(Dispatchers.Default) {
            JSONObject().put("revision", revision).put("snapshot", encoded).toString()
        }
        return requestWithRefresh(endpoint, access, "PUT", body).first.getInt("revision")
    }

    private suspend fun requestWithRefresh(
        url: String,
        initialAccess: String,
        method: String = "GET",
        body: String? = null,
    ): Pair<JSONObject, String> {
        return try {
            request(url, initialAccess, method, body) to initialAccess
        } catch (_: UnauthorizedHttpException) {
            val refreshed = accessToken(forceRefresh = true)
            try {
                request(url, refreshed, method, body) to refreshed
            } catch (_: UnauthorizedHttpException) {
                throw IllegalStateException(SIGN_IN_ERROR)
            }
        }
    }

    private suspend fun accessToken(forceRefresh: Boolean = false): String = refreshMutex.withLock {
        val current = session ?: throw IllegalStateException(SIGN_IN_ERROR)
        if (!forceRefresh && current.expiry > System.currentTimeMillis() + 60_000) return@withLock current.access
        val refresh = current.refresh
        if (refresh.isNullOrBlank()) {
            clearExpiredSession()
            throw IllegalStateException(SIGN_IN_EXPIRED_ERROR)
        }
        val auth = firebaseAuth
        val tokens = if (auth != null) {
            try {
                val credential = auth.refresh(refresh)
                if (credential.uid != current.id) throw FirebaseEmailAuth.SessionExpired()
                credential.tokens
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: FirebaseEmailAuth.SessionExpired) {
                clearExpiredSession()
                throw IllegalStateException(SIGN_IN_EXPIRED_ERROR)
            } catch (_: Exception) {
                throw IllegalStateException(UNAVAILABLE_ERROR)
            }
        } else {
            token(mapOf("grant_type" to "refresh_token", "refresh_token" to refresh), isRefresh = true)
        }
        if (session?.id != current.id) throw IllegalStateException(SIGN_IN_EXPIRED_ERROR)
        save(tokens, current.id, refresh)
        return@withLock tokens.getString("access_token")
    }

    private suspend fun token(fields: Map<String, String>, isRefresh: Boolean = false): JSONObject {
        val form = fields + mapOf("client_id" to clientId, "resource" to origin)
        val encoded = form.entries.joinToString("&") { (key, value) -> "$key=${URLEncoder.encode(value, "UTF-8")}" }
        val reply = withContext(Dispatchers.IO) {
            try {
                UrlConnectionTransport.execute(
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

    private fun save(tokens: JSONObject, id: String, fallbackRefresh: String? = null) {
        val refresh = tokens.optString("refresh_token").ifBlank { fallbackRefresh }
        val saved = Session(id, tokens.getString("access_token"), refresh,
            System.currentTimeMillis() + tokens.getLong("expires_in") * 1000)
        credentials.write(JSONObject().put("issuer", issuer).put("id", id).put("access", saved.access)
            .put("refresh", refresh).put("expiry", saved.expiry).toString())
        session = saved
    }

    private fun restoreSession(): Session? = if (!configured) null else runCatching {
        val value = JSONObject(credentials.read() ?: return null)
        if (value.getString("issuer") != issuer) return null
        Session(value.getString("id"), value.getString("access"), value.optString("refresh").ifBlank { null },
            value.getLong("expiry"))
    }.getOrNull()

    private suspend fun request(url: String, access: String? = null, method: String = "GET", body: String? = null,
                                contentType: String = "application/json"): JSONObject = withContext(Dispatchers.IO) {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 20_000
            connection.readTimeout = 120_000
            connection.requestMethod = method
            access?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            body?.let {
                val bytes = it.toByteArray(Charsets.UTF_8)
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.setRequestProperty("Content-Type", contentType)
                connection.outputStream.use { stream -> stream.write(bytes) }
            }
            when (connection.responseCode) {
                200 -> connection.inputStream.bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()) }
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
    private fun encode(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    companion object {
        /** Foreground sync cadence. An unchanged check is one tiny request, so changes made on another device
         *  appear within this window and local changes upload within it. */
        const val LIVE_SYNC_INTERVAL_MS = 5_000L
        private const val SIGN_IN_ERROR = "تعذر تسجيل الدخول. حاول مرة أخرى."
        private const val INVALID_CREDENTIALS_ERROR = "البريد الإلكتروني أو كلمة المرور غير صحيحة."
        private const val SIGN_IN_EXPIRED_ERROR = "انتهت جلسة السحابة. يرجى تسجيل الدخول مرة أخرى."
        private const val UNAVAILABLE_ERROR = "تعذر الاتصال بالسحابة. بياناتك محفوظة على الجهاز."
        private const val CHANGED_ERROR = "تغيّرت البيانات أثناء المزامنة. أعد المحاولة."
        private var instance: CloudAccount? = null

        @Synchronized
        fun get(context: Context): CloudAccount =
            instance ?: CloudAccount(context.applicationContext).also { instance = it }
    }
}
