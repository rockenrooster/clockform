package dev.clockform.clock.alarm

import android.content.Context
import android.provider.Settings
import android.os.SystemClock
import android.text.format.DateFormat
import android.util.AtomicFile
import android.util.Log
import dev.clockform.clock.core.SettingsStore
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

internal const val TAG = "ClockForm.Alarm"

/**
 * One small JSON document in **device-protected** storage (readable before the first unlock after a reboot),
 * written atomically (write to a temp file, fsync, rename) so a crash mid-write never loses the previous state.
 */
internal class JsonFile(context: Context, name: String) {
    private val file = AtomicFile(File(context.createDeviceProtectedStorageContext().filesDir, name))

    fun read(): JSONObject? = try {
        JSONObject(String(file.readFully(), Charsets.UTF_8))
    } catch (_: FileNotFoundException) {
        null
    } catch (e: Exception) {
        Log.e(TAG, "unreadable state file ${file.baseFile.name}", e)
        null
    }

    fun write(json: JSONObject) {
        val out = try {
            file.startWrite()
        } catch (e: Exception) {
            Log.e(TAG, "cannot open ${file.baseFile.name} for writing", e)
            return
        }
        try {
            out.write(json.toString().toByteArray(Charsets.UTF_8))
            file.finishWrite(out)
        } catch (e: Exception) {
            Log.e(TAG, "write failed for ${file.baseFile.name}", e)
            file.failWrite(out)
        }
    }
}

/** Identifies the current boot so elapsedRealtime-based state can tell whether the device restarted. */
internal object Boot {
    fun count(context: Context): Int =
        try { Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1) } catch (_: Exception) { -1 }

    /** True when state saved with ([savedBoot], [savedElapsed]) belongs to the boot we are running in. */
    fun isSameBoot(context: Context, savedBoot: Int, savedElapsed: Long): Boolean {
        val now = count(context)
        if (now >= 0 && savedBoot >= 0) return now == savedBoot
        // No boot counter: elapsedRealtime only ever grows within one boot.
        return SystemClock.elapsedRealtime() >= savedElapsed
    }
}

/** Short human time strings for notifications and the ring screen. */
internal object TimeText {
    private fun is24h(context: Context): Boolean =
        try { SettingsStore.is24h() } catch (_: Exception) { DateFormat.is24HourFormat(context) }

    private fun pattern(context: Context): String =
        DateFormat.getBestDateTimePattern(Locale.getDefault(), if (is24h(context)) "Hm" else "hma")

    fun clock(context: Context, hour: Int, minute: Int): String {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
        }
        return SimpleDateFormat(pattern(context), Locale.getDefault()).format(cal.time)
    }

    fun clockAt(context: Context, epochMs: Long): String =
        SimpleDateFormat(pattern(context), Locale.getDefault()).format(Date(epochMs))

    fun duration(ms: Long): String = AlarmMath.formatDuration(ms)
}
