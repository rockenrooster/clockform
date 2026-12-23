package dev.clockform.clock

import android.app.Application
import dev.clockform.clock.alarm.AlarmRepository
import dev.clockform.clock.core.SettingsStore
import dev.clockform.clock.extras.ClockWidget
import dev.clockform.clock.haptics.Haptics
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/** Every way in needs the settings and the alarms; sound starts with the first screen that makes any. */
class ClockFormApp : Application() {
    override fun onCreate() {
        super.onCreate()
        SettingsStore.init(this)
        dev.clockform.clock.dev.Tools.init(this)
        AlarmRepository.init(this)
        Haptics.init(this)
        MainScope().launch { AlarmRepository.nextAlarmAt.collect { ClockWidget.refresh(this@ClockFormApp) } }
    }
}
