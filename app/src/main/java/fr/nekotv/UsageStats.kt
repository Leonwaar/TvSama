package fr.nekotv

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Anonymous usage statistics: a small message to the address given at build time (statsEndpoint,
 * never in the repository), a minute after the app comes to the front and then at most once an
 * hour while it stays there. Nothing is sent by a build without it, nor once the viewer turns it
 * off in the settings.
 *
 * The message holds an anonymous identifier of the device: a hash of the system's identifier for
 * this app ([DeviceKey]), so the same device stays one device across updates, a wiped cache or
 * app data, and a reinstall (a random one, kept, where the system gives none). Then the kind of
 * device (Android TV, Android, Windows, Linux), its model, the app version and the time the app
 * has been on screen, with the moment that count began (a reinstall starts a new count, which the
 * service adds to the old one). No account, no history, no title watched. No IP address is kept.
 *
 * The time on screen costs nothing while the app runs: it is read from the lifecycle (start and
 * stop of the activity, a window minimised on PC), never from a timer.
 */
internal object UsageStats {
    // In their own file: « Réinitialiser les réglages » must not count the device twice.
    private const val FILE = "usage_stats"
    private const val ID = "id"
    private const val SENT_AT = "sent_at"
    private const val USAGE_MS = "usage_ms"
    private const val USAGE_SINCE = "usage_since"
    /** At most one message an hour (a few minutes early is fine: the app came back to the front). */
    const val SEND_EVERY_MS = 60L * 60 * 1000
    private const val MIN_GAP_MS = 55L * 60 * 1000
    /** One stretch on screen counts 12 hours at most (a device left on, a clock that jumped). */
    const val MAX_STRETCH_MS = 12L * 60 * 60 * 1000

    data class Ping(val id: String, val platform: String, val model: String, val version: String, val usageSeconds: Long,
        /** When this device's count of time on screen began (epoch seconds): a new one after a reinstall. */
        val usageSince: Long)

    fun configured(endpoint: String = BuildConfig.STATS_ENDPOINT) = endpoint.startsWith("https://")

    /** Always on in the builds that have an address: no setting (an old « off » left by a previous version is ignored). */
    @Suppress("UNUSED_PARAMETER")
    fun enabled(context: Context) = configured() && !automated()

    /**
     * Not a device of someone using TvSama: a build server (GitHub Actions runs the AppImage 90 s
     * on a new machine at each build, each one counted as a new PC), a unit test, or a trial run
     * with -Dtvsama.stats=off or TVSAMA_STATS=off (Wine passes the variable to the Windows build).
     */
    internal fun automated(env: (String) -> String? = System::getenv, property: (String) -> String? = System::getProperty,
        fingerprint: String = Build.FINGERPRINT.orEmpty()): Boolean =
        env("GITHUB_ACTIONS") == "true" || env("CI") == "true" || env("TVSAMA_STATS") == "off" || property("tvsama.stats") == "off" ||
            fingerprint.startsWith("robolectric")

    // ---------------------------------------------------------------- time on screen

    /** When the current stretch on screen began (monotonic clock), or null in the background. */
    private var shownSince: Long? = null

    private fun now() = System.nanoTime() / 1_000_000

    @Synchronized fun shown() { if (shownSince == null) shownSince = now() }

    /** Adds the stretch on screen so far to the total; [hidden]: the app left the screen. */
    @Synchronized fun record(context: Context, hidden: Boolean, sync: Boolean = false) {
        val since = shownSince ?: return
        val at = now()
        shownSince = if (hidden) null else at
        val stretch = stretch(since, at)
        if (stretch <= 0) return
        val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val edit = prefs.edit().putLong(USAGE_MS, prefs.getLong(USAGE_MS, 0) + stretch)
        if (!prefs.contains(USAGE_SINCE)) edit.putLong(USAGE_SINCE, System.currentTimeMillis() / 1000)
        if (sync) edit.commit() else edit.apply()
    }

    internal fun stretch(since: Long, at: Long): Long = (at - since).coerceIn(0, MAX_STRETCH_MS)

    // ---------------------------------------------------------------- message

    /** A message when the last one is an hour old; failures are tried again at the next chance. */
    suspend fun sendIfDue(context: Context) = withContext(Dispatchers.IO) {
        if (!enabled(context)) return@withContext
        val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val wall = System.currentTimeMillis()
        if (!due(prefs.getLong(SENT_AT, 0), wall)) return@withContext
        record(context, hidden = false)
        val id = DeviceKey.raw(context)?.let(::stableId) ?: installId(prefs.getString(ID, null)) { UUID.randomUUID().toString() }
            .also { if (it != prefs.getString(ID, null)) prefs.edit().putString(ID, it).apply() }
        if (!prefs.contains(USAGE_SINCE)) prefs.edit().putLong(USAGE_SINCE, wall / 1000).apply()
        val ping = Ping(id, platformOf(Build.MODEL, context.isTelevision()), modelOf(Build.MANUFACTURER, Build.MODEL),
            BuildConfig.VERSION_NAME, prefs.getLong(USAGE_MS, 0) / 1000, prefs.getLong(USAGE_SINCE, wall / 1000))
        val sent = runCatching {
            client.newCall(Request.Builder().url(BuildConfig.STATS_ENDPOINT)
                .post(payload(ping).toRequestBody("application/json".toMediaType())).build()).execute().use { it.isSuccessful }
        }.getOrDefault(false)
        if (sent) prefs.edit().putLong(SENT_AT, wall).apply()
    }

    /** Due an hour after the last message (55 minutes, to keep the hourly rhythm), or if the clock went back. */
    internal fun due(sentAt: Long, now: Long): Boolean = sentAt <= 0 || now < sentAt || now - sentAt >= MIN_GAP_MS

    /**
     * The identifier sent for [raw], the system's identifier: a SHA-256 hash, salted for TvSama,
     * written as a name-based UUID (version 5). The same device always gives the same one; the
     * system's identifier cannot be read back from it.
     */
    internal fun stableId(raw: String): String {
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest("tvsama-stats/$raw".toByteArray())
        hash[6] = (hash[6].toInt() and 0x0f or 0x50).toByte()
        hash[8] = (hash[8].toInt() and 0x3f or 0x80).toByte()
        val hex = hash.take(16).joinToString("") { "%02x".format(it) }
        return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20)}"
    }

    /** Where the system gives no identifier: drawn the first time, then kept. */
    internal fun installId(current: String?, draw: () -> String): String =
        current?.takeIf { it.isNotBlank() } ?: draw()

    /** The desktop port reports itself as « PC Windows » or « PC Linux » (android.os.Build of the windows module). */
    internal fun platformOf(model: String, television: Boolean, osName: String = System.getProperty("os.name").orEmpty()): String = when {
        osName.startsWith("Windows", ignoreCase = true) -> "windows"
        model.startsWith("PC ") -> "linux"
        television -> "android-tv"
        else -> "android"
    }

    /** « Xiaomi MiTV-AXSO0 », without repeating the brand when the model already starts with it; 40 characters at most. */
    internal fun modelOf(manufacturer: String, model: String): String {
        val brand = manufacturer.trim().replaceFirstChar { it.uppercase() }
        val name = model.trim()
        val full = if (name.startsWith("PC ") || brand.isEmpty() || name.startsWith(brand, ignoreCase = true)) name else "$brand $name"
        return full.filter { it.code in 32..126 || it.isLetterOrDigit() }.take(40)
    }

    internal fun payload(ping: Ping): String = JSONObject()
        .put("id", ping.id).put("platform", ping.platform).put("model", ping.model).put("version", ping.version)
        .put("usage", ping.usageSeconds).put("since", ping.usageSince).toString()

    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS).build()
    }
}

/**
 * Follows the app on screen for [UsageStats]: the lifecycle tells when it is shown or hidden, and
 * while it is shown a suspended coroutine sends a message after a minute, then every hour. Nothing
 * at all in a build without a stats address.
 */
@Composable
internal fun TrackUsage() {
    if (!UsageStats.configured()) return
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var shown by remember { mutableStateOf(false) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> { UsageStats.shown(); shown = true }
                Lifecycle.Event.ON_STOP -> { UsageStats.record(context, hidden = true); shown = false }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            // The window closes (PC) or the activity ends: written now, the process may stop right after.
            UsageStats.record(context, hidden = true, sync = true)
        }
    }
    LaunchedEffect(shown) {
        if (!shown) return@LaunchedEffect
        delay(60_000)
        while (true) {
            runCatching { UsageStats.sendIfDue(context) }
            delay(UsageStats.SEND_EVERY_MS)
        }
    }
}

