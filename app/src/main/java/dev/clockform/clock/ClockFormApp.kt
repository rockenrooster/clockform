package dev.clockform.clock

import android.app.Application
import dev.clockform.clock.alarm.AlarmRepository
import dev.clockform.clock.alarm.Notifications
import dev.clockform.clock.audio.Sound
import dev.clockform.clock.core.SettingsStore
import dev.clockform.clock.haptics.Haptics

class ClockFormApp : Application() {
    override fun onCreate() {
        super.onCreate()
        SettingsStore.init(this)
        Notifications.ensureChannels(this)
        AlarmRepository.init(this)
        Haptics.init(this)
        Sound.init(this)
    }
}
