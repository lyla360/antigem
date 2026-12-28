package ai.antigem.data.analytics

import ai.antigem.BuildConfig
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

enum class AnalyticsConsent { UNDECIDED, ENABLED, OFF, DELETE_PENDING, DELETED }

data class AnalyticsRecord(
    val consent: AnalyticsConsent = AnalyticsConsent.UNDECIDED,
    val lastDay: Long? = null,
    val retryAfter: Long = 0L,
    val rejectedVersion: String? = null
)

data class AnalyticsState(
    val record: AnalyticsRecord = AnalyticsRecord(),
    val loading: Boolean = true,
    val deleting: Boolean = false,
    val missingIdentity: Boolean = false,
    val saveFailed: Boolean = false
)

enum class AnalyticsMode {
    HIDDEN, PREVIEW, LIVE;

    companion object {
        private const val EXPECTED_APP_ID = "ai.antigrv"
        // SHA-256 of the DER signing certificate used for official Antigravity releases.
        private const val EXPECTED_SIGNER_SHA256 =
            "7cffd833c3898719add4a2a3c88e6db3e2e6037501d021fbd0d9d64259a4ec85"

        fun resolve(debug: Boolean, packageName: String, signer: () -> String?): AnalyticsMode {
            if (debug) return PREVIEW
            if (packageName != EXPECTED_APP_ID) return HIDDEN
            return if (runCatching(signer).getOrNull() == EXPECTED_SIGNER_SHA256) LIVE else HIDDEN
        }
    }
}

private fun ByteArray.toHexLower(): String {
    val hex = "0123456789abcdef"
    val out = CharArray(size * 2)
    for (i in indices) {
        val v = this[i].toInt() and 0xFF
        out[i * 2] = hex[v ushr 4]
        out[i * 2 + 1] = hex[v and 0x0F]
    }
    return String(out)
}

/**
 * Self-hosted, opt-in daily active device counter for Antigravity (`ai.antigrv`).
 * - Strictly opt-in (`UNDECIDED` by default).
 * - Choosing "No thanks" NEVER sends any network request.
 * - Sends at most one accepted check-in per UTC day while the app is in the foreground.
 * - Supports full remote record deletion (`POST /v1/forget`).
 */
object AntigravityAnalytics {
    const val ORIGIN = "https://leading-palevioletred-capybara-87.hostingersite.com/antigravity-stats"
    const val PUBLIC_SUMMARY_URL = "$ORIGIN/v1/summary"
    private const val DAY_MS = 86_400_000L

    private var cachedMode: AnalyticsMode? = null
    private var manager: Manager? = null

    fun available(context: Context): Boolean = mode(context) != AnalyticsMode.HIDDEN

    @Synchronized
    fun mode(context: Context): AnalyticsMode {
        cachedMode?.let { return it }
        val app = context.applicationContext
        return AnalyticsMode.resolve(BuildConfig.DEBUG, app.packageName) {
            val signers = if (Build.VERSION.SDK_INT >= 28) {
                app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                    .signingInfo?.apkContentsSigners
            } else {
                @Suppress("DEPRECATION")
                app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_SIGNATURES).signatures
            }
            signers?.singleOrNull()?.let {
                MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).toHexLower()
            }
        }.also { cachedMode = it }
    }

    @Synchronized
    fun get(context: Context): Manager? {
        manager?.let { return it }
        val app = context.applicationContext
        val mode = mode(app)
        if (mode == AnalyticsMode.HIDDEN) return null
        val client = if (mode == AnalyticsMode.LIVE) {
            HttpClient(ORIGIN, BuildConfig.VERSION_NAME, "android")
        } else {
            null
        }
        return Manager(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            store = LocalStore(app, preview = client == null),
            client = client,
            version = BuildConfig.VERSION_NAME
        ).also { manager = it }
    }

    fun foreground(context: Context, active: Boolean) {
        get(context)?.foreground(active)
    }

    class Manager internal constructor(
        private val scope: CoroutineScope,
        private val store: LocalStore,
        private val client: HttpClient?,
        private val version: String,
        private val now: () -> Long = System::currentTimeMillis
    ) {
        val localOnly: Boolean get() = client == null
        private val events = Channel<suspend () -> Unit>(Channel.UNLIMITED)
        private val current = MutableStateFlow(AnalyticsState())
        val state = current.asStateFlow()
        private val record get() = current.value.record
        private var checkJob: Job? = null
        private var generation = 0L
        @Volatile private var visible = false

        init {
            scope.launch {
                current.value = try {
                    AnalyticsState(store.read(), loading = false)
                } catch (_: Exception) {
                    AnalyticsState(AnalyticsRecord(AnalyticsConsent.OFF), loading = false, saveFailed = true)
                }
                for (event in events) event()
            }
        }

        fun foreground(active: Boolean) {
            visible = active
            if (active) submit { reportIfDue() }
        }

        /** Never sends anything on decline (privacy-first). */
        fun choose(agree: Boolean) = submit {
            if (current.value.deleting || record.consent == AnalyticsConsent.DELETE_PENDING) return@submit
            val nextConsent = if (agree) AnalyticsConsent.ENABLED else AnalyticsConsent.OFF
            if (!save(record.copy(consent = nextConsent))) return@submit
            if (agree) reportIfDue() else stop()
        }

        fun forget() = submit {
            if (current.value.deleting) return@submit
            val transport = client ?: run {
                save(AnalyticsRecord(AnalyticsConsent.DELETED))
                return@submit
            }
            if (record.consent == AnalyticsConsent.DELETE_PENDING && now() < record.retryAfter) return@submit
            if (!save(record.copy(consent = AnalyticsConsent.DELETE_PENDING, retryAfter = 0L))) return@submit
            current.value = current.value.copy(deleting = true)
            stop()
            val id = runCatching { store.identity(create = false) }.getOrNull()
            val status = id?.let { runCatching { transport.forget(it) }.getOrDefault(0) }
            val next = when (status) {
                null -> record.copy(consent = AnalyticsConsent.OFF)
                204 -> AnalyticsRecord(AnalyticsConsent.DELETED)
                429 -> record.copy(retryAfter = now() + 60_000L)
                else -> record
            }
            save(next)
            current.value = current.value.copy(deleting = false, missingIdentity = id == null)
        }

        private suspend fun stop() {
            generation++
            checkJob?.cancelAndJoin()
            checkJob = null
        }

        private fun reportIfDue() {
            val transport = client ?: return
            val time = now()
            val day = time / DAY_MS
            if (!visible || checkJob != null || record.consent != AnalyticsConsent.ENABLED ||
                record.lastDay == day || record.retryAfter > time || record.rejectedVersion == version
            ) return
            val attempt = ++generation
            checkJob = scope.launch {
                val status = runCatching {
                    val id = store.identity(create = true)
                    if (visible && isActive && id != null) transport.checkIn(id) else null
                }.getOrDefault(0)
                submit {
                    if (attempt != generation) return@submit
                    checkJob = null
                    if (record.consent != AnalyticsConsent.ENABLED) return@submit
                    when (status) {
                        null -> Unit
                        204 -> save(record.copy(lastDay = day, retryAfter = 0L, rejectedVersion = null))
                        400 -> save(record.copy(rejectedVersion = version))
                        else -> save(record.copy(retryAfter = now() + 15 * 60_000L))
                    }
                }
            }
        }

        private suspend fun save(next: AnalyticsRecord): Boolean {
            return try {
                store.write(next)
                current.value = current.value.copy(record = next, saveFailed = false, missingIdentity = false)
                true
            } catch (_: Exception) {
                current.value = current.value.copy(
                    record = record.copy(consent = AnalyticsConsent.OFF),
                    saveFailed = true
                )
                stop()
                false
            }
        }

        private fun submit(event: suspend () -> Unit) {
            events.trySend(event)
        }
    }

    internal class HttpClient(
        origin: String,
        private val version: String,
        private val platform: String
    ) {
        private val base = origin.trimEnd('/').toHttpUrl().also {
            require(it.isHttps && it.query == null && it.fragment == null &&
                it.username.isEmpty() && it.password.isEmpty())
        }
        private val okHttp by lazy {
            OkHttpClient.Builder()
                .callTimeout(12, TimeUnit.SECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .retryOnConnectionFailure(false)
                .addNetworkInterceptor { chain ->
                    val request = chain.request()
                    if (request.tag(AtomicBoolean::class.java)?.getAndSet(true) == true) {
                        throw IOException("Analytics request already attempted")
                    }
                    chain.proceed(request.newBuilder().removeHeader("User-Agent").build())
                }
                .build()
        }

        fun checkIn(id: String): Int {
            if (!TOKEN_REGEX.matches(id) || !VERSION_REGEX.matches(version) || platform !in PLATFORMS) return 400
            return post("check-in", """{"id":"$id","version":"$version","platform":"$platform"}""")
        }

        fun forget(id: String): Int {
            if (!TOKEN_REGEX.matches(id)) return 400
            return post("forget", """{"id":"$id"}""")
        }

        private fun post(path: String, json: String): Int {
            val url = base.newBuilder().addPathSegment("v1").addPathSegment(path).build()
            val body = json.toRequestBody("application/json".toMediaType())
            val req = Request.Builder().url(url).tag(AtomicBoolean::class.java, AtomicBoolean()).post(body).build()
            return try {
                okHttp.newCall(req).execute().use { it.code }
            } catch (_: IOException) {
                0
            }
        }

        private companion object {
            val PLATFORMS = setOf("android", "macos", "linux", "windows")
            val TOKEN_REGEX = Regex("[0-9a-f]{64}")
            const val NUM = "(0|[1-9][0-9]{0,3})"
            val VERSION_REGEX = Regex("""$NUM\.$NUM\.$NUM(-(alpha|beta|rc)\.[1-9][0-9]{0,3})?""")
        }
    }

    internal class LocalStore(private val app: Context, private val preview: Boolean) {
        private val file by lazy {
            val name = if (preview) "antigravity-analytics-preview-v1.json" else "antigravity-analytics-v1.json"
            AtomicFile(File(app.noBackupFilesDir, name))
        }

        fun read(): AnalyticsRecord {
            if (!file.baseFile.exists()) return AnalyticsRecord()
            val json = JSONObject(file.readFully().decodeToString())
            val consent = runCatching { AnalyticsConsent.valueOf(json.getString("choice")) }
                .getOrDefault(AnalyticsConsent.OFF)
            val day = json.optLong("day", -1L).takeIf { it in 0L..(Long.MAX_VALUE / DAY_MS) }
            val retryAfter = json.optLong("retryAfter", 0L)
            val rejected = if (json.has("rejected") && !json.isNull("rejected")) json.getString("rejected") else null
            return AnalyticsRecord(consent, day, retryAfter, rejected)
        }

        fun write(record: AnalyticsRecord) {
            val json = JSONObject()
                .put("choice", record.consent.name)
                .put("day", record.lastDay ?: JSONObject.NULL)
                .put("retryAfter", record.retryAfter)
                .put("rejected", record.rejectedVersion ?: JSONObject.NULL)
            try {
                file.replace(json.toString())
            } catch (e: Exception) {
                // Fail closed: never leave an uncertain opt-in on disk.
                file.delete()
                throw e
            }
        }

        fun identity(create: Boolean): String? {
            if (preview) return null
            val legacy = AtomicFile(File(app.noBackupFilesDir, "antigravity-analytics-id-v1"))
            if (legacy.baseFile.exists()) return legacy.readFully().decodeToString()
            if (Build.VERSION.SDK_INT < 26) {
                if (!create) return null
                val generated = ByteArray(32).also { SecureRandom().nextBytes(it) }.toHexLower()
                legacy.replace(generated)
                return generated
            }
            val scoped = Settings.Secure.getString(app.contentResolver, Settings.Secure.ANDROID_ID)
                ?.lowercase()
                ?.takeIf { it.matches(Regex("[0-9a-f]{1,16}")) && it.any { c -> c != '0' } }
                ?: return null
            val input = "antigravity.analytics.v1\u0000${app.packageName}\u0000$scoped"
            return MessageDigest.getInstance("SHA-256").digest(input.encodeToByteArray()).toHexLower()
        }

        private fun AtomicFile.replace(value: String) {
            val stream = startWrite()
            try {
                stream.write(value.encodeToByteArray())
                finishWrite(stream)
            } catch (e: Exception) {
                failWrite(stream)
                throw e
            }
            check(readFully().decodeToString() == value)
        }
    }
}
