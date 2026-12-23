package dev.clockform.clock.update

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import dev.clockform.clock.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

// The in-app updater, ported from Trueform (its docs/in-app-updater.md explains the design) by way of Skyform:
// the latest GitHub release (tag build-<n>, assets clockform.apk and clockform.apk.sha256) is downloaded into the
// cache, checked (size, SHA-256, our package, our signing key, a higher version code) and handed to Android's
// installer in a PackageInstaller session; the user confirms in the system's own dialog.

/** A GitHub release of ClockForm (tag build-<n>) with its APK. */
data class Release(
    val build: Int,
    val title: String,
    val notes: String,
    val pageUrl: String,
    val apkUrl: String,
    val apkSize: Long,
    val shaUrl: String?,
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data class Available(val release: Release) : UpdateState
    data class Downloading(val release: Release, val fraction: Float) : UpdateState
    data class Ready(val release: Release, val file: File) : UpdateState
    data class Failed(val release: Release?, val reason: String) : UpdateState
}

/** The release this state is about, or null (Idle). */
val UpdateState.release: Release?
    get() = when (val s = this) {
        is UpdateState.Available -> s.release
        is UpdateState.Downloading -> s.release
        is UpdateState.Ready -> s.release
        is UpdateState.Failed -> s.release
        UpdateState.Idle -> null
    }

/** The two HTTP operations the updater needs; a fake in the JVM tests. */
interface UpdateHttp {
    /** The body of a GET, at most [limit] bytes; IOException on anything but 2xx. */
    fun get(url: String, limit: Int): ByteArray

    /** Downloads [url] (following redirects) into [to], reporting bytes so far. */
    fun download(url: String, to: File, progress: (Long) -> Unit)
}

/**
 * Asks GitHub for the latest release, downloads the APK, checks its SHA-256 and that it is our app, signed with our
 * key and newer, and leaves it [UpdateState.Ready] for [Installer]. Builds without a number (local builds) never ask.
 */
class Updater(
    private val currentBuild: Int,
    private val repo: String,
    private val dir: File,
    private val http: UpdateHttp,
    /** null when the APK is ours, signed with our key and newer; otherwise why not (needs Android). */
    private val verifyPackage: (File) -> String?,
    private val clock: () -> Long,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state
    private var job: Job? = null
    private var lastCheck = Long.MIN_VALUE

    init {
        scope.launch { dir.listFiles()?.forEach { it.delete() } }   // what an earlier attempt left (10-30 MB)
    }

    /** At most one request at a time and one a minute (GitHub allows 60 an hour per address), unless [force]. */
    fun check(force: Boolean = false) {
        if (currentBuild <= 0 || job?.isActive == true) return
        val now = clock()
        if (!force && lastCheck != Long.MIN_VALUE && now - lastCheck < 60_000) return
        lastCheck = now
        job = scope.launch { checkNow() }
    }

    /** One request now ("Check now"; call it off the main thread). False when GitHub could not be asked. */
    suspend fun checkNow(): Boolean {
        if (currentBuild <= 0) return false
        val s = _state.value
        if (s is UpdateState.Downloading || s is UpdateState.Ready) return true
        lastCheck = clock()
        return try {
            val body = http.get("https://api.github.com/repos/$repo/releases/latest", 1 shl 20)
            val r = parseRelease(String(body, Charsets.UTF_8))
            _state.value = if (r != null && r.build > currentBuild) UpdateState.Available(r) else UpdateState.Idle
            true
        } catch (e: Exception) {
            Log.i(TAG, "update check failed: ${e.message}")   // offline is normal: no message on launch
            false
        }
    }

    fun download(release: Release) {
        if (job?.isActive == true && _state.value is UpdateState.Downloading) return
        job = scope.launch { downloadNow(release) }
    }

    suspend fun downloadNow(release: Release) {
        dir.mkdirs()
        val part = File(dir, "$ASSET-${release.build}.part")
        val apk = File(dir, "$ASSET-${release.build}.apk")
        _state.value = UpdateState.Downloading(release, 0f)
        try {
            var shown = 0f
            http.download(release.apkUrl, part) { n ->
                if (release.apkSize > 0) {
                    val f = (n.toFloat() / release.apkSize).coerceIn(0f, 1f)
                    // Every half per cent is plenty for a progress bar (and spares the UI a recomposition per chunk).
                    if (f - shown >= 0.005f || f >= 1f) {
                        shown = f
                        _state.value = UpdateState.Downloading(release, f)
                    }
                }
            }
            if (release.apkSize > 0 && part.length() != release.apkSize) throw IOException("the download is incomplete")
            val want = release.shaUrl?.let { parseChecksum(String(http.get(it, 4096), Charsets.UTF_8)) }
                ?: throw IOException("the release has no checksum")
            if (sha256(part) != want) throw IOException("the checksum does not match")
            verifyPackage(part)?.let { throw IOException(it) }
            apk.delete()
            if (!part.renameTo(apk)) throw IOException("cannot store the download")
            _state.value = UpdateState.Ready(release, apk)
        } catch (e: Exception) {
            part.delete()
            apk.delete()
            Log.w(TAG, "update download failed", e)
            _state.value = UpdateState.Failed(release, e.message ?: e.javaClass.simpleName)
        }
    }

    /** The installer reported a failure ([UpdateReceiver]) or the session could not be written. */
    fun installFailed(reason: String) {
        val r = _state.value.release
        _state.value = UpdateState.Failed(r, reason)
    }

    fun dismiss() {
        if (_state.value is UpdateState.Failed) _state.value = UpdateState.Idle
    }

    companion object {
        private const val TAG = "ClockForm/Update"
        const val ASSET = "clockform.apk"
        private val TAG_RE = Regex("^build-(\\d+)$")
        private val HEX64 = Regex("[0-9a-f]{64}")

        /** GitHub's "latest release" JSON → a release with our assets, or null if it is not one of ours. */
        fun parseRelease(json: String): Release? {
            val o = JSONObject(json)
            val build = TAG_RE.find(o.optString("tag_name"))?.groupValues?.get(1)?.toIntOrNull() ?: return null
            val assets = o.optJSONArray("assets") ?: return null
            var apkUrl: String? = null
            var apkSize = 0L
            var shaUrl: String? = null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                when (a.optString("name")) {
                    ASSET -> { apkUrl = a.optString("browser_download_url"); apkSize = a.optLong("size") }
                    "$ASSET.sha256" -> shaUrl = a.optString("browser_download_url")
                }
            }
            if (apkUrl.isNullOrEmpty()) return null
            return Release(
                build, o.optString("name").ifEmpty { "build $build" }, o.optString("body"),
                o.optString("html_url"), apkUrl, apkSize, shaUrl?.ifEmpty { null },
            )
        }

        /** "<hex>  clockform.apk" (sha256sum format) → the hex, lower case; null if it is not a SHA-256. */
        fun parseChecksum(text: String): String? =
            text.trim().split(Regex("\\s+")).firstOrNull()?.lowercase()?.takeIf { it.matches(HEX64) }

        fun sha256(f: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        /**
         * What is new, for people: the changes alone, as plain lines. Build data, checksums, commit numbers and install
         * advice stay on GitHub.
         */
        fun notesText(md: String): String {
            val all = md.lines().map { it.replace("**", "").replace("`", "").trim() }
            val from = all.indexOfFirst { it.startsWith("Changes") || it.startsWith("Latest changes") }
            val news = (if (from >= 0) all.drop(from + 1) else all.filterNot { it.startsWith("Install:") || it.startsWith("Signing certificate") })
                .filter { it.isNotEmpty() }
            // A commit's own line ends with its number; with points below it, it is their heading.
            val commit = Regex("\\s*\\([0-9a-f]{7,}\\)$")
            return news.mapIndexed { i, l ->
                val heads = commit.containsMatchIn(l) && news.getOrNull(i + 1)?.let { it.startsWith("- ") && !commit.containsMatchIn(it) } == true
                (if (l.startsWith("- ") && !heads) "•  " else "") + l.removePrefix("- ").replace(commit, "")
            }.joinToString("\n")
        }
    }
}

/** HttpURLConnection, 8 s timeouts, a generic User-Agent; nothing is sent but the request. */
object UrlHttp : UpdateHttp {
    private fun open(url: String, accept: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            instanceFollowRedirects = true
            useCaches = false
            setRequestProperty("User-Agent", "ClockForm-updater")
            setRequestProperty("Accept", accept)
        }

    override fun get(url: String, limit: Int): ByteArray {
        val c = open(url, "application/vnd.github+json")
        try {
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > limit) throw IOException("response too large")
                }
                out.toByteArray()
            }
        } finally {
            c.disconnect()
        }
    }

    override fun download(url: String, to: File, progress: (Long) -> Unit) {
        val c = open(url, "application/octet-stream")
        try {
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            c.inputStream.use { input ->
                to.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        total += n
                        progress(total)
                    }
                }
            }
        } finally {
            c.disconnect()
        }
    }
}

/** Hands a verified APK to Android's installer (PackageInstaller; the user confirms in the system dialog). */
object Installer {
    /** null when [file] is our app, signed like this one, and newer; otherwise the reason. */
    @Suppress("DEPRECATION")
    fun verify(context: Context, file: File): String? {
        val pm = context.packageManager
        val apk = pm.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES) ?: return "not an app package"
        if (apk.packageName != context.packageName) return "it is another app (${apk.packageName})"
        val me = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        if (apk.longVersionCode <= me.longVersionCode) return "it is not newer than this build"
        val theirs = apk.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet()
        val mine = me.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet()
        if (theirs.isNullOrEmpty() || theirs != mine) return "it is signed with another key"
        return null
    }

    /** Whether Android lets ClockForm install packages ("Install unknown apps"). */
    fun allowed(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    /** Opens "Install unknown apps" for ClockForm; the user allows it once and comes back. */
    fun askPermission(activity: Activity) {
        activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}")))
    }

    /**
     * Writes [file] into a PackageInstaller session and commits it; [UpdateReceiver] gets the answers (first the
     * confirmation dialog to show). File I/O: call it off the main thread. Throws on failure.
     */
    fun commit(context: Context, file: File) {
        val app = context.applicationContext
        val installer = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite(Updater.ASSET, 0, file.length()).use { out ->
                    file.inputStream().use { it.copyTo(out, 64 * 1024) }
                    session.fsync(out)
                }
                // Explicit and mutable: the installer adds its result as extras (an immutable intent would lose them).
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                val done = PendingIntent.getBroadcast(app, id, Intent(app, UpdateReceiver::class.java), flags)
                session.commit(done.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }
}

/** The installer's answers: show its confirmation dialog, or report why it stopped. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                }
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { context.startActivity(it) }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit   // Android replaces this process with the new version
            else -> {
                val why = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                    ?: context.getString(R.string.update_installer_stopped)
                Updates.current?.installFailed(why)
                Toast.makeText(context, context.getString(R.string.update_not_installed, why), Toast.LENGTH_LONG).show()
            }
        }
    }
}
