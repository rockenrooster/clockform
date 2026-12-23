package dev.clockform.clock.update

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import dev.clockform.clock.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The app's one [Updater] and the flow around it: the launch check (each time the activity resumes, at most once a
 * minute, when "Check on launch" is on), "Download and install" (the installer opens as soon as the verified file
 * is there) and Android's one-time "Install unknown apps" detour (the install continues when the user comes back).
 * Main thread, except where noted. Local builds (BUILD_NUMBER 0) never ask GitHub.
 */
object Updates {
    private const val PREFS = "updates"
    private const val KEY_AUTO = "check_on_launch"
    private const val KEY_SEEN = "seen_build"

    /** False for local builds: they have no build number to compare and never ask GitHub. */
    val enabled: Boolean get() = BuildConfig.BUILD_NUMBER > 0

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var prefs: SharedPreferences? = null

    @Volatile
    var current: Updater? = null
        private set

    private val _checkOnLaunch = MutableStateFlow(true)
    val checkOnLaunch: StateFlow<Boolean> = _checkOnLaunch

    /** The user asked to install the download once it is verified. */
    private val _installRequested = MutableStateFlow(false)
    val installRequested: StateFlow<Boolean> = _installRequested

    /** "Install unknown apps" was opened; the install continues on return when it was allowed. */
    private val _awaitingPermission = MutableStateFlow(false)
    val awaitingPermission: StateFlow<Boolean> = _awaitingPermission

    @Synchronized
    fun updater(context: Context): Updater {
        current?.let { return it }
        val app = context.applicationContext
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        _checkOnLaunch.value = p.getBoolean(KEY_AUTO, true)
        return Updater(
            BuildConfig.BUILD_NUMBER, BuildConfig.REPO, File(app.cacheDir, "updates"), UrlHttp,
            { Installer.verify(app, it) }, System::currentTimeMillis, scope,
        ).also { current = it }
    }

    /** True once after a newer build has taken the place of an older one. */
    fun justUpdated(context: Context): Boolean {
        if (!enabled) return false
        updater(context)
        val p = prefs ?: return false
        val seen = p.getInt(KEY_SEEN, 0)
        if (seen == BuildConfig.BUILD_NUMBER) return false
        p.edit().putInt(KEY_SEEN, BuildConfig.BUILD_NUMBER).apply()
        // Builds before 6 left no trace; the package manager knows whether this was the first installation.
        return seen > 0 || try { context.packageManager.getPackageInfo(context.packageName, 0).let { it.firstInstallTime != it.lastUpdateTime } } catch (_: Exception) { false }
    }

    /** The page of this build on GitHub: its list of changes. */
    val page: String get() = "https://github.com/${BuildConfig.REPO}/releases/tag/build-${BuildConfig.BUILD_NUMBER}"

    /** The activity resumed: the launch check (rate-limited by the updater). */
    fun onResume(context: Context) {
        val u = updater(context)
        if (enabled && _checkOnLaunch.value) u.check()
    }

    fun setCheckOnLaunch(context: Context, on: Boolean) {
        updater(context)
        _checkOnLaunch.value = on
        prefs?.edit()?.putBoolean(KEY_AUTO, on)?.apply()
    }

    /** "Check now": one request, off the main thread. False when GitHub could not be reached. */
    suspend fun checkNow(context: Context): Boolean {
        val u = updater(context)
        return withContext(Dispatchers.IO) { u.checkNow() }
    }

    /** "Download and install": downloads, verifies, then [install] runs from the stage when it is ready. */
    fun downloadAndInstall(context: Context, release: Release) {
        _installRequested.value = true
        updater(context).download(release)
    }

    /**
     * Hands the verified download to the installer. Without "Install unknown apps" the settings page opens instead
     * and the install continues from [onReturn]. Call from the main thread with the activity.
     */
    suspend fun install(activity: Activity) {
        val u = updater(activity)
        val ready = u.state.value as? UpdateState.Ready ?: return
        _installRequested.value = false
        if (!Installer.allowed(activity)) {
            _awaitingPermission.value = true
            runCatching { Installer.askPermission(activity) }
                .onFailure { _awaitingPermission.value = false; u.installFailed(it.message ?: it.javaClass.simpleName) }
            return
        }
        _awaitingPermission.value = false
        try {
            withContext(Dispatchers.IO) { Installer.commit(activity, ready.file) }
        } catch (e: Exception) {
            u.installFailed(e.message ?: e.javaClass.simpleName)
        }
    }

    /** The activity resumed after the "Install unknown apps" page: carry on if it was allowed. */
    suspend fun onReturn(activity: Activity) {
        if (!_awaitingPermission.value) return
        if (Installer.allowed(activity)) install(activity) else _awaitingPermission.value = false
    }

    fun dismiss() {
        _installRequested.value = false
        _awaitingPermission.value = false
        current?.dismiss()
    }
}
