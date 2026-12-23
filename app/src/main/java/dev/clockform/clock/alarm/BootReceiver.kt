package dev.clockform.clock.alarm

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Boot (locked and unlocked), package replaced, wall-clock and time-zone changes, exact-alarm permission changes:
 * re-derive every trigger and re-arm AlarmManager. Idempotent, so LOCKED_BOOT_COMPLETED followed by
 * BOOT_COMPLETED is harmless.
 *
 * Nothing rings from here directly (Android 15 forbids starting a mediaPlayback foreground service from
 * BOOT_COMPLETED): a due alarm or timer end is re-armed for "now" and rings through the normal alarm path.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> {
                // init() already reconciles when this broadcast is what started the process; once more is cheap.
                AlarmRepository.init(context)
                AlarmRepository.onSystemEvent()
                JsonFile.settle()
            }
        }
    }
}
