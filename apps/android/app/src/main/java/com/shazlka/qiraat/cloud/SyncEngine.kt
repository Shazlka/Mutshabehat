package com.shazlka.qiraat.cloud

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn

/**
 * The account's progress sync, with the same algorithm the iOS app and the source build use.
 *
 * The approved account module is compiled without source, and its own sync failed for real accounts (it ordered
 * `reading_deletions` by a column that does not exist, wrote an empty baseline hash, and flagged a conflict on a
 * first sync). Its `CloudAccount.sync` now hands over to [sync], which drives the same observable state the screen
 * already shows (busy, error, conflicts, last sync) and the same baseline files, so the screens are unchanged.
 *
 * A dataset is synced like this: ask the cloud for its revision; if nothing changed on either side do nothing; if only
 * the cloud changed take it; if only this device changed upload it; if both changed keep both and ask the person.
 *
 * The account and view model are reached by reflection so this class does not depend on the shape of the module it
 * is patched into.
 */
object SyncEngine {
    private const val CHANGED = "تغيّرت البيانات أثناء المزامنة. أعد المحاولة."
    private const val SIGN_IN = "تعذر تسجيل الدخول. حاول مرة أخرى."
    private const val SIGN_IN_EXPIRED = "انتهت جلسة السحابة. يرجى تسجيل الدخول مرة أخرى."
    private const val UNAVAILABLE = "تعذر الاتصال بالسحابة. بياناتك محفوظة على الجهاز."
    private const val FAILED = "تعذر مزامنة التقدم. بياناتك محفوظة على الجهاز."
    private const val TAG = "QiraatSync"

    internal var transport: HttpTransport = UrlConnectionTransport

    /** The cloud revision each open conflict was raised against, so a choice only applies to what the person saw. */
    private val conflictRevisions = mutableMapOf<String, Int>()

    /** A cheap fingerprint of each dataset's database files (size and modification time) at the last completed pass. */
    private val stamps = mutableMapOf<String, Long?>()
    private val cachedManifests = mutableMapOf<String, FirebaseProgress.Manifest>()
    private var allowV2Writes = true
    private var consecutiveNoChangePolls = 0

    internal fun nextPollIntervalMs(): Long = when {
        consecutiveNoChangePolls < 2 -> 30_000L
        consecutiveNoChangePolls < 5 -> 60_000L
        else -> 120_000L
    }

    internal fun noteLocalChange() {
        consecutiveNoChangePolls = 0
    }

    /** Locally mutated datasets whose SQLite files differ from the last completed sync stamp (pure local stat, zero network). */
    internal fun pendingLocalDatasets(account: Any, model: Any): List<ProgressDataset> {
        if (!isSignedIn(account) || flag(account, "getPreparing")) return emptyList()
        val directory = call(account, "getDirectory") as? File ?: return emptyList()
        return ProgressDataset.values().filter { item ->
            val cacheKey = "${directory.absolutePath}/${item.path}"
            val previous = stamps[cacheKey] ?: return@filter false
            val current = stamp(model, item) ?: return@filter false
            current != previous
        }
    }

    private fun stamp(model: Any, item: ProgressDataset): Long? = runCatching {
        val store = checkNotNull(call(model, if (item == ProgressDataset.KHATMA) "getReadingDb" else "getMemorizationDb"))
        val database = call(store, "getDatabaseFile") as File
        listOf(database, File(database.path + "-wal")).sumOf { it.lastModified() * 31 + it.length() }
    }.getOrNull()

    private class Baseline(val revision: Int, val hash: String)

    private val running = Mutex()

    /** A person's request (the sync button, a conflict choice): waits for a pass in progress instead of being dropped. */
    @JvmStatic
    suspend fun sync(account: Any, model: Any, dataset: Any?, resolution: Any?, force: Boolean): Boolean =
        running.withLock { pass(account, model, dataset, resolution, force) }

    /** The periodic pass: skipped when another pass is already running. */
    suspend fun background(account: Any, model: Any): Boolean {
        if (FirebaseV13Bridge.enabled(account) && flag(account, "getPreparing")) return false
        if (!running.tryLock()) return false
        return try {
            pass(account, model, null, null, false)
        } finally {
            running.unlock()
        }
    }

    private suspend fun pass(account: Any, model: Any, dataset: Any?, resolution: Any?, force: Boolean): Boolean {
        val directory = call(account, "getDirectory") as? File ?: return false
        if (call(account, "getSession") == null) return false
        setState(account, "setBusy", java.lang.Boolean.TYPE, true)
        setState(account, "setError", String::class.java, null)
        var failure: String? = null
        try {
            val uid = call(account, "getId") as? String
            val firebase = if (uid != null && FirebaseV13Bridge.enabled(account)) {
                FirebaseProgress(uid, { forceRefresh ->
                    if (call(account, "getId") != uid) throw SyncFailure(SIGN_IN)
                    accessToken(account, forceRefresh)
                }, transport)
            } else null

            // 1-read fast path across both datasets when idle.
            if (firebase != null && dataset == null && !force && resolution == null && conflicts(account).isEmpty()) {
                val metaRevs = runCatching { firebase.readMeta() }.getOrNull()
                if (metaRevs != null) {
                    val allIdle = ProgressDataset.values().all { item ->
                        val cacheKey = "${directory.absolutePath}/${item.path}"
                        val base = withContext(Dispatchers.IO) { readBaseline(File(directory, "${item.path}-baseline.json")) }
                        val stamp = withContext(Dispatchers.IO) { stamp(model, item) }
                        val hasCached = withContext(Dispatchers.IO) { snapshotCacheFile(directory, item).exists() }
                        base != null && base.revision == (metaRevs[item] ?: 0) && stamp != null && stamps[cacheKey] == stamp && hasCached
                    }
                    if (allIdle) {
                        touch(account)
                        consecutiveNoChangePolls = (consecutiveNoChangePolls + 1).coerceAtMost(10)
                        return true
                    }
                }
            }

            val items = (dataset as? ProgressDataset)?.let(::listOf) ?: ProgressDataset.values().toList()
            var anyChanged = false
            for (item in items) {
                try {
                    var changed = false
                    for (attempt in 0..1) {
                        try {
                            changed = syncOne(account, model, item, (resolution as? Enum<*>)?.name, force, directory, firebase)
                            break
                        } catch (race: FirebaseProgress.Changed) {
                            if (attempt == 0 && !force && resolution == null) {
                                cachedManifests.remove("${directory.absolutePath}/${item.path}")
                                continue
                            }
                            throw SyncFailure(CHANGED)
                        }
                    }
                    if (changed) anyChanged = true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    android.util.Log.w(TAG, "${item.path} failed: ${error.javaClass.simpleName}: ${error.message}", error)
                    failure = when {
                        error is SyncFailure -> error.text
                        error.cause is SyncFailure -> (error.cause as SyncFailure).text
                        error is FirebaseProgress.Changed || error.cause is FirebaseProgress.Changed -> CHANGED
                        else -> FAILED
                    }
                    if (call(account, "getSession") == null) break
                }
            }
            consecutiveNoChangePolls = if (anyChanged) 0 else (consecutiveNoChangePolls + 1).coerceAtMost(10)
            if (anyChanged) LiveSync.notifySynced()
        } finally {
            setState(account, "setError", String::class.java, failure)
            setState(account, "setBusy", java.lang.Boolean.TYPE, false)
        }
        return failure == null
    }

    private class SyncFailure(val text: String) : Exception(text)

    private val refreshMutex = Mutex()

    private suspend fun syncOne(
        account: Any,
        model: Any,
        item: ProgressDataset,
        choice: String?,
        force: Boolean,
        directory: File,
        sharedFirebase: FirebaseProgress? = null,
    ): Boolean {
        val uid = call(account, "getId") as? String ?: throw SyncFailure(SIGN_IN)
        val firebase = sharedFirebase ?: if (FirebaseV13Bridge.enabled(account)) {
            FirebaseProgress(uid, { forceRefresh ->
                if (call(account, "getId") != uid) throw SyncFailure(SIGN_IN)
                accessToken(account, forceRefresh)
            }, transport)
        } else null
        var access = if (firebase == null) accessToken(account) else ""
        val endpoint = "${call(account, "getOrigin")}/v1/progress/${item.path}"
        val file = File(directory, "${item.path}-baseline.json")
        val base = withContext(Dispatchers.IO) { readBaseline(file) }
        var cachedBase = withContext(Dispatchers.IO) { readCachedSnapshot(directory, item) }
        // While a conflict waits for an answer, only ask whether the cloud moved; do not download it again.
        val cacheKey = "${directory.absolutePath}/${item.path}"
        val openConflict = conflictRevisions[cacheKey]
        val known = when {
            force || choice != null -> 0
            openConflict != null -> openConflict
            else -> base?.revision ?: 0
        }
        val remoteRevision: Int
        val remoteUnchanged: Boolean
        var incoming: ProgressSnapshot?
        if (firebase != null) {
            val outcome = firebase.readResult(item, known, asInCloud(directory, item, base, cachedBase) ?: cachedBase)
            outcome.manifest?.let { cachedManifests[cacheKey] = it }
            remoteRevision = outcome.revision
            remoteUnchanged = outcome.unchanged
            incoming = outcome.snapshot
        } else {
            val (result, currentAccess) = requestWithRefresh(account, access, "$endpoint?known=$known")
            access = currentAccess
            remoteRevision = result.getInt("revision")
            remoteUnchanged = result.optBoolean("unchanged")
            incoming = withContext(Dispatchers.Default) { result.optJSONObject("snapshot")?.let(item::decode) }
        }

        // Nothing new in the cloud and nothing written on this device since the last pass: skip reading SQLite.
        val currentStamp = withContext(Dispatchers.IO) { stamp(model, item) }
        if (!force && choice == null && remoteUnchanged && currentStamp != null && stamps[cacheKey] == currentStamp &&
            ((base != null && cachedBase != null) || openConflict != null)) {
            if (openConflict == null) touch(account)
            return false
        }

        // Tie the saved stamp to the exact database state this capture can contain, not a later post-upload state.
        var syncedStamp = withContext(Dispatchers.IO) { stamp(model, item) }
        val local = withContext(Dispatchers.IO) { readOnlySnapshot(model, item) }
        // Old or damaged payloads can omit individual tables. An omitted table means "leave this
        // device's table alone", not "replace it with zero rows". Normalise to a full snapshot
        // before fingerprinting/diffing, while SnapshotIO independently enforces the same rule.
        incoming = incoming?.let { partial -> local + partial }
        cachedBase = cachedBase?.let { partial -> local + partial }
        val hash = withContext(Dispatchers.Default) { ProgressDeltaCodec.fingerprint(item, local) }
        if (cachedBase == null && base != null && base.hash == hash) {
            cachedBase = local
            withContext(Dispatchers.IO) { writeCachedSnapshot(directory, item, local) }
        }
        if (call(account, "getId") != uid) throw SyncFailure(SIGN_IN)
        if (incoming != null) withContext(Dispatchers.IO) { rememberDeletions(directory, item, incoming!!) }
        val hasChanges = base?.let { it.hash != hash } ?: item.hasProgress(local)

        if (remoteUnchanged && !hasChanges) {
            stamps[cacheKey] = syncedStamp
            clearConflict(account, item, cacheKey)
            touch(account)
            return false
        }
        val decision = choice?.takeIf { conflictRevisions[cacheKey] == remoteRevision }
        var revision = remoteRevision
        var finalSnapshot = local
        var inCloud = incoming
        val matches = incoming != null && withContext(Dispatchers.Default) { incoming == local }
        when {
            matches -> Unit
            incoming != null && (decision == "CLOUD" || !hasChanges) -> {
                finalSnapshot = restore(account, model, item, uid, local, incoming!!)
                syncedStamp = withContext(Dispatchers.IO) { stamp(model, item) }
            }
            revision == 0 || decision == "DEVICE" || base?.revision == revision -> {
                if (!hasChanges && revision == 0) return false
                val outbound = withContext(Dispatchers.IO) { withCloudDeletions(directory, item, local) }
                // The delta must be computed from exactly what the cloud holds at this revision.
                var previousForDelta = when {
                    revision == 0 -> null
                    incoming != null -> incoming
                    base?.revision == revision -> asInCloud(directory, item, base, cachedBase)
                    else -> null
                }
                if (firebase != null && previousForDelta == null && revision > 0) {
                    val fetched = firebase.readResult(item, 0, null)
                    fetched.manifest?.let { cachedManifests[cacheKey] = it }
                    if (fetched.revision == revision) previousForDelta = fetched.snapshot
                }
                finalSnapshot = outbound
                revision = if (firebase != null) {
                    val out = firebase.writeDelta(item, outbound, previousForDelta, cachedManifests[cacheKey], revision, allowV2Writes)
                    if (!out.usedV2) {
                        allowV2Writes = false
                        cachedManifests.remove(cacheKey)
                    } else if (out.manifest != null) {
                        cachedManifests[cacheKey] = out.manifest
                    }
                    out.revision
                } else upload(account, item, outbound, revision, endpoint, access)
                inCloud = outbound
                rememberDeletions(directory, item, outbound)
            }
            incoming != null && decision == null -> {
                // Concurrent edits on both devices: 3-way semantic merge instead of dropping into a manual conflict.
                val commonBase = cachedBase ?: ProgressDeltaCodec.emptySnapshot(item)
                val merged = withContext(Dispatchers.Default) {
                    ProgressDeltaCodec.merge(item, commonBase, local, incoming!!)
                }
                if (merged == local) {
                    finalSnapshot = local
                } else {
                    finalSnapshot = restore(account, model, item, uid, local, merged)
                    syncedStamp = withContext(Dispatchers.IO) { stamp(model, item) }
                }
                if (merged != incoming) {
                    val outbound = withContext(Dispatchers.IO) { withCloudDeletions(directory, item, finalSnapshot) }
                    revision = if (firebase != null) {
                        val out = firebase.writeDelta(item, outbound, incoming, cachedManifests[cacheKey], revision, allowV2Writes)
                        if (!out.usedV2) {
                            allowV2Writes = false
                            cachedManifests.remove(cacheKey)
                        } else if (out.manifest != null) {
                            cachedManifests[cacheKey] = out.manifest
                        }
                        out.revision
                    } else upload(account, item, outbound, revision, endpoint, access)
                    inCloud = outbound
                    rememberDeletions(directory, item, outbound)
                }
            }
            else -> {
                conflictRevisions[cacheKey] = remoteRevision
                stamps[cacheKey] = syncedStamp
                setConflict(account, item, incoming ?: emptyMap<String, List<List<String?>>>())
                return true
            }
        }
        val appliedHash = withContext(Dispatchers.Default) { ProgressDeltaCodec.fingerprint(item, finalSnapshot) }
        withContext(Dispatchers.IO) {
            writeBaseline(file, revision, appliedHash)
            writeCachedSnapshot(directory, item, finalSnapshot)
            inCloud?.let { writeBaseline(cloudHashFile(directory, item), revision, ProgressDeltaCodec.fingerprint(item, it)) }
        }
        stamps[cacheKey] = syncedStamp
        clearConflict(account, item, cacheKey)
        touch(account)
        return true
    }

    private suspend fun upload(
        account: Any,
        item: ProgressDataset,
        snapshot: ProgressSnapshot,
        revision: Int,
        endpoint: String,
        access: String,
    ): Int {
        val body = withContext(Dispatchers.Default) {
            JSONObject().put("revision", revision).put("snapshot", item.encode(snapshot)).toString()
        }
        return requestWithRefresh(account, access, endpoint, "PUT", body).first.getInt("revision")
    }

    internal suspend fun requestWithRefresh(
        account: Any,
        initialAccess: String,
        url: String,
        method: String = "GET",
        body: String? = null,
    ): Pair<JSONObject, String> {
        return try {
            request(url, initialAccess, method, body) to initialAccess
        } catch (unauthorized: UnauthorizedException) {
            android.util.Log.w(TAG, "$method ${endpointPath(url)} returned 401; forcing token refresh")
            val refreshed = accessToken(account, forceRefresh = true)
            try {
                request(url, refreshed, method, body) to refreshed
            } catch (_: UnauthorizedException) {
                throw SyncFailure(SIGN_IN)
            }
        }
    }

    private class UnauthorizedException : Exception()

    private suspend fun request(url: String, access: String, method: String = "GET", body: String? = null): JSONObject =
        withContext(Dispatchers.IO) {
            val headers = linkedMapOf("Authorization" to "Bearer $access", "Accept" to "application/json")
            if (body != null) headers["Content-Type"] = "application/json"
            val reply = transport.execute(method, url, headers, body)
            when (reply.status) {
                200 -> JSONObject(reply.body)
                401 -> throw UnauthorizedException()
                400 -> {
                    android.util.Log.w(TAG, "$method ${endpointPath(url)} returned 400")
                    throw SyncFailure(FAILED)
                }
                409 -> throw SyncFailure(CHANGED)
                else -> {
                    android.util.Log.w(TAG, "$method ${endpointPath(url)} returned ${reply.status}")
                    throw SyncFailure(FAILED)
                }
            }
        }

    // MARK: Deletion records
    //
    // Some Android installs keep deletion records in an older, different table (see SnapshotIO), so they read as empty here.
    // The cloud's records (written by iPhone) are remembered from what was last downloaded and sent back unchanged, so an
    // upload from such a device does not erase them.

    private fun deletionsFile(directory: File) = File(directory, "khatma-deletions.json")

    private fun rememberDeletions(directory: File, item: ProgressDataset, incoming: ProgressSnapshot) {
        if (item != ProgressDataset.KHATMA) return
        runCatching {
            val rows = org.json.JSONArray()
            incoming.getValue("reading_deletions").forEach { rows.put(org.json.JSONArray(it)) }
            deletionsFile(directory).writeText(JSONObject().put("rows", rows).toString())
        }
    }

    private fun rememberedDeletions(directory: File): List<List<String?>>? = runCatching {
        val rows = JSONObject(deletionsFile(directory).readText()).getJSONArray("rows")
        List(rows.length()) { index ->
            val row = rows.getJSONArray(index)
            List(row.length()) { column -> if (row.isNull(column)) null else row.getString(column) }
        }
    }.getOrNull()

    private fun cloudHashFile(directory: File, item: ProgressDataset) = File(directory, "${item.path}-cloud.json")

    /**
     * The saved snapshot as the cloud holds it at [base] (this phone's copy lacks deletion records it cannot store),
     * or null when that cannot be proven; the caller then downloads the cloud copy.
     */
    private fun asInCloud(directory: File, item: ProgressDataset, base: Baseline?, cached: ProgressSnapshot?): ProgressSnapshot? {
        val cloud = readBaseline(cloudHashFile(directory, item))
        if (cached == null || base == null || cloud?.revision != base.revision) return null
        val deletions = if (item == ProgressDataset.KHATMA) rememberedDeletions(directory) else null
        val candidate = if (deletions == null) cached else cached + ("reading_deletions" to deletions)
        return candidate.takeIf { ProgressDeltaCodec.fingerprint(item, it) == cloud.hash }
    }

    private fun withCloudDeletions(directory: File, item: ProgressDataset, local: ProgressSnapshot): ProgressSnapshot {
        if (item != ProgressDataset.KHATMA) return local
        val cached = rememberedDeletions(directory) ?: return local
        // A legacy schema can acquire a canonical table on its first local edit. Preserve the
        // previously cached cloud records alongside the newly written local deletions.
        val merged = (cached + local.getValue("reading_deletions"))
            .sortedBy { it.lastOrNull().orEmpty() }
            .associateBy { it.dropLast(1) }
        return local + ("reading_deletions" to ProgressDeltaCodec.sortRows(merged.values.toList()))
    }

    // MARK: Baseline

    private fun snapshotCacheFile(directory: File, item: ProgressDataset) =
        File(directory, "${item.path}-snapshot.bin")

    private fun readCachedSnapshot(directory: File, item: ProgressDataset): ProgressSnapshot? = runCatching {
        val raw = snapshotCacheFile(directory, item).takeIf { it.exists() }?.readBytes() ?: return null
        val json = WireCompression.decompress(raw)
        // Copies saved by builds up to 0.4.17 would otherwise differ from the database in every khatma.
        ProgressDeltaCodec.withPercentText(item.decode(JSONObject(String(json, Charsets.UTF_8))), true)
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

    private fun readBaseline(file: File): Baseline? = runCatching {
        val value = JSONObject(file.readText())
        val hash = value.optString("hash").ifEmpty { value.optString("fingerprint") }
        Baseline(value.getInt("revision"), hash)
    }.getOrNull()

    private fun writeBaseline(file: File, revision: Int, hash: String) {
        file.parentFile?.mkdirs()
        val temporary = File(file.parentFile, file.name + ".tmp")
        temporary.writeText(JSONObject().put("revision", revision).put("hash", hash).toString())
        if (!temporary.renameTo(file)) {
            file.delete()
            check(temporary.renameTo(file)) { "baseline not saved" }
        }
    }

    // MARK: The account module (reflection)

    private fun method(target: Any, name: String, count: Int): Method =
        target.javaClass.methods.firstOrNull { it.name == name && it.parameterTypes.size == count }
            ?: target.javaClass.declaredMethods.first { it.name == name && it.parameterTypes.size == count }.apply { isAccessible = true }

    private fun call(target: Any, name: String): Any? = method(target, name, 0).invoke(target)

    private fun flag(target: Any, name: String): Boolean = call(target, name) as? Boolean ?: false

    private fun setState(target: Any, name: String, type: Class<*>, value: Any?) {
        val setter = target.javaClass.getDeclaredMethod(name, type).apply { isAccessible = true }
        try {
            setter.invoke(target, value)
        } catch (error: InvocationTargetException) {
            throw error.cause ?: error
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun conflicts(account: Any): Map<ProgressDataset, Any> = call(account, "getConflicts") as Map<ProgressDataset, Any>

    private fun setConflict(account: Any, item: ProgressDataset, cloud: Any) =
        setState(account, "setConflicts", Map::class.java, conflicts(account) + (item to cloud))

    private fun clearConflict(account: Any, item: ProgressDataset, cacheKey: String) {
        conflictRevisions.remove(cacheKey)
        if (item in conflicts(account)) setState(account, "setConflicts", Map::class.java, conflicts(account) - item)
    }

    private fun touch(account: Any) = setState(account, "setLastSync", java.lang.Long::class.java, System.currentTimeMillis())

    internal suspend fun accessToken(account: Any, forceRefresh: Boolean = false): String = refreshMutex.withLock {
        val session = call(account, "getSession") ?: throw SyncFailure(SIGN_IN)
        val access = (call(session, "getAccess") as? String).orEmpty()
        val refresh = (call(session, "getRefresh") as? String).orEmpty()
        val expiry = (call(session, "getExpiry") as? Long) ?: 0L
        val id = (call(session, "getId") as? String).orEmpty()
        if (id.isBlank()) throw SyncFailure(SIGN_IN)

        val now = System.currentTimeMillis()
        if (!forceRefresh && access.isNotBlank() && expiry - now > 60_000L) {
            return@withLock access
        }
        if (refresh.isBlank()) {
            if (!forceRefresh && access.isNotBlank() && expiry > now) {
                return@withLock access
            }
            invalidateExpiredSession(account)
            throw SyncFailure(SIGN_IN_EXPIRED)
        }

        if (FirebaseV13Bridge.enabled(account)) {
            val refreshed = try {
                FirebaseV13Bridge.auth.refresh(refresh)
            } catch (_: FirebaseEmailAuth.SessionExpired) {
                if (call(account, "getSession") === session) invalidateExpiredSession(account)
                throw SyncFailure(SIGN_IN_EXPIRED)
            }
            if (refreshed.uid != id || call(account, "getSession") !== session) throw SyncFailure(SIGN_IN)
            persistSession(account, refreshed.tokens, id, refresh,
                optionalCall(session, "getEmail") as? String, optionalCall(session, "getName") as? String)
            return@withLock refreshed.tokens.getString("access_token")
        }

        val refreshed = refreshAccessToken(account, session, id, refresh)
        if (refreshed != null) return@withLock refreshed

        // Fall back to the legacy CloudAccount.accessToken only if our direct refresh path was bypassed.
        val method = account.javaClass.getMethod("accessToken", Continuation::class.java)
        try {
            val fallback = suspendCoroutineUninterceptedOrReturn<Any?> { continuation -> method.invoke(account, continuation) } as? String
            if (!fallback.isNullOrBlank()) return@withLock fallback
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            android.util.Log.w(TAG, "legacy accessToken failed")
        }
        throw SyncFailure(SIGN_IN)
    }

    private suspend fun refreshAccessToken(account: Any, session: Any, userId: String, refreshToken: String): String? {
        val issuer = (optionalCall(account, "getIssuer") as? String)?.trimEnd('/') ?: return null
        val clientId = (optionalCall(account, "getClientId") as? String).orEmpty()
        val origin = (optionalCall(account, "getOrigin") as? String).orEmpty()
        if (issuer.isBlank() || clientId.isBlank()) return null

        val params = buildList {
            add("grant_type" to "refresh_token")
            add("refresh_token" to refreshToken)
            add("client_id" to clientId)
            if (origin.isNotBlank()) add("resource" to origin)
        }
        val reply = withContext(Dispatchers.IO) {
            try {
                transport.execute(
                    method = "POST",
                    url = "$issuer/oauth2/token",
                    headers = mapOf(
                        "Content-Type" to "application/x-www-form-urlencoded",
                        "Accept" to "application/json",
                    ),
                    body = CloudAuthClient.form(params),
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IOException) {
                android.util.Log.w(TAG, "token refresh network error")
                throw SyncFailure(UNAVAILABLE)
            }
        }

        if (reply.status in 200..299) {
            val tokens = try {
                JSONObject(reply.body)
            } catch (_: Exception) {
                android.util.Log.w(TAG, "token refresh invalid json")
                throw SyncFailure(UNAVAILABLE)
            }
            val newAccess = tokens.optString("access_token")
            if (newAccess.isBlank()) {
                android.util.Log.w(TAG, "token refresh response missing access_token")
                throw SyncFailure(UNAVAILABLE)
            }
            val email = optionalCall(session, "getEmail") as? String
            val name = optionalCall(session, "getName") as? String
            persistSession(account, tokens, userId, refreshToken, email, name)
            android.util.Log.d(TAG, "refreshed access token cleanly")
            return newAccess
        }

        val errorCode = runCatching { JSONObject(reply.body).optString("error").lowercase() }.getOrDefault("")
        android.util.Log.w(TAG, "token refresh failed status=${reply.status}")
        if ((reply.status == 400 || reply.status == 401) &&
            (errorCode == "invalid_grant" || errorCode == "invalid_client" || errorCode == "unauthorized_client")
        ) {
            invalidateExpiredSession(account)
            throw SyncFailure(SIGN_IN_EXPIRED)
        }
        throw SyncFailure(UNAVAILABLE)
    }

    private fun optionalCall(target: Any, name: String): Any? =
        target.javaClass.methods.firstOrNull { it.name == name && it.parameterTypes.isEmpty() }?.invoke(target)
            ?: target.javaClass.declaredMethods.firstOrNull { it.name == name && it.parameterTypes.isEmpty() }?.run {
                isAccessible = true
                invoke(target)
            }

    private fun endpointPath(url: String): String = runCatching { java.net.URI(url).path.orEmpty() }.getOrDefault("")

    private suspend fun onMain(block: () -> Unit) {
        val hasMain = runCatching { android.os.Looper.getMainLooper() != null }.getOrDefault(false)
        if (hasMain) withContext(Dispatchers.Main.immediate) { block() } else block()
    }

    private suspend fun persistSession(
        account: Any,
        tokens: JSONObject,
        userId: String,
        fallbackRefresh: String,
        email: String?,
        name: String?,
    ) {
        onMain {
            val save = runCatching {
                account.javaClass.getDeclaredMethod(
                    "save",
                    JSONObject::class.java,
                    String::class.java,
                    String::class.java,
                    String::class.java,
                    String::class.java,
                )
            }.getOrNull()
            if (save != null) {
                save.isAccessible = true
                save.invoke(account, tokens, userId, fallbackRefresh, email, name)
            } else {
                val threeArg = account.javaClass.getDeclaredMethod(
                    "save",
                    JSONObject::class.java,
                    String::class.java,
                    String::class.java,
                )
                threeArg.isAccessible = true
                threeArg.invoke(account, tokens, userId, fallbackRefresh)
            }
        }
    }

    private suspend fun invalidateExpiredSession(account: Any) {
        onMain {
            runCatching { setState(account, "setBusy", java.lang.Boolean.TYPE, false) }
            runCatching { account.javaClass.getMethod("signOut").invoke(account) }
            runCatching { setState(account, "setError", String::class.java, SIGN_IN_EXPIRED) }
        }
    }

    internal fun isSignedIn(account: Any): Boolean =
        runCatching { call(account, "getSession") != null }.getOrDefault(false)

    internal fun hasConflict(account: Any, item: ProgressDataset): Boolean = item in conflicts(account)

    internal fun lastError(account: Any): String? =
        runCatching { call(account, "getError") as? String }.getOrNull()

    private suspend fun restore(
        account: Any,
        model: Any,
        item: ProgressDataset,
        uid: String,
        expected: ProgressSnapshot,
        incoming: ProgressSnapshot,
    ): ProgressSnapshot {
        val isKhatma = item == ProgressDataset.KHATMA
        val storeGetter = if (isKhatma) "getReadingDb" else "getMemorizationDb"
        val store = checkNotNull(call(model, storeGetter))
        val applyChanges = store.javaClass.methods.firstOrNull {
            it.name == "applyCloudChanges" && it.parameterTypes.size == 2
        }
        val replace = store.javaClass.getMethod("cloudSnapshot", Map::class.java)
        @Suppress("UNCHECKED_CAST")
        val result = withContext(Dispatchers.IO) {
            synchronized(store) {
                if (call(account, "getId") != uid || call(model, storeGetter) !== store) throw SyncFailure(CHANGED)
                if (replace.invoke(store, null) != expected) throw SyncFailure(CHANGED)
                if (applyChanges != null) {
                    applyChanges.invoke(store, incoming, expected) as ProgressSnapshot
                } else {
                    replace.invoke(store, incoming) as ProgressSnapshot
                }
            }
        }
        withContext(Dispatchers.IO) {
            if (call(account, "getId") != uid || call(model, storeGetter) !== store) throw SyncFailure(CHANGED)
            val tracker = checkNotNull(call(model, if (isKhatma) "getReadingTracker" else "getMemorizationStore"))
            val reload = tracker.javaClass.methods.first {
                it.parameterCount == 0 && (it.name == "reload" || it.name == "reloadFromDatabase")
            }
            reload.invoke(tracker)
        }
        if (isKhatma) onMain { runCatching { optionalCall(model, "refreshBookmarkState") } }
        return result
    }

    /** Read-only capture deliberately bypasses the reflected account snapshot method and the live store monitor. */
    private fun readOnlySnapshot(model: Any, item: ProgressDataset): ProgressSnapshot {
        val store = checkNotNull(call(model, if (item == ProgressDataset.KHATMA) "getReadingDb" else "getMemorizationDb"))
        val file = call(store, "getDatabaseFile") as File
        return SnapshotIO.captureReadOnlySnapshot(file, item)
    }

    /** Captures the dataset, or replaces it with [replacement] and returns the result. */
    @Suppress("UNCHECKED_CAST")
    private fun snapshot(account: Any, model: Any, item: ProgressDataset, replacement: ProgressSnapshot?): ProgressSnapshot {
        val method = account.javaClass.methods.first { it.name == "snapshot" && it.parameterTypes.size == 3 }
        return try {
            method.invoke(account, model, item, replacement) as ProgressSnapshot
        } catch (error: InvocationTargetException) {
            throw error.cause ?: error
        }
    }
}
