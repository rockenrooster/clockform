package dev.clockform.clock.engine

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler

/**
 * How the phone is held: [x], [y] = tilt away from the way it has been held lately, -1..1, for parallax and light;
 * [gx], [gy] = which way is down on the screen (x right, y up), for things that roll.
 */
internal class Tilt(context: Context) : SensorEventListener {
    @Volatile var x = 0f; private set
    @Volatile var y = 0f; private set
    @Volatile var gx = 0f; private set
    @Volatile var gy = -1f; private set
    private val manager: SensorManager? = context.getSystemService(SensorManager::class.java)
    private val sensor: Sensor? = manager?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private var on = false
    private var baseX = Float.NaN
    private var baseY = 0f
    private var lastNs = 0L
    /** Display.getRotation(), so that landscape works too. */
    @Volatile var rotation = 0

    fun start(handler: Handler) {
        if (on || sensor == null) return
        on = manager?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME, handler) == true
        baseX = Float.NaN
        lastNs = 0L
    }

    fun stop() { if (on) manager?.unregisterListener(this); on = false }

    override fun onSensorChanged(e: SensorEvent) {
        val dt = if (lastNs == 0L) 0.02f else ((e.timestamp - lastNs) / 1e9f).coerceIn(0.001f, 0.1f)
        lastNs = e.timestamp
        // Device axes to screen axes; gravity in g.
        val ax = e.values[0] / 9.81f
        val ay = e.values[1] / 9.81f
        val sx: Float; val sy: Float
        when (rotation) { 1 -> { sx = -ay; sy = ax }; 2 -> { sx = -ax; sy = -ay }; 3 -> { sx = ay; sy = -ax }; else -> { sx = ax; sy = ay } }
        gx = approach(gx, -sx, 14f, dt)
        gy = approach(gy, -sy, 14f, dt)
        if (baseX.isNaN()) { baseX = sx; baseY = sy }
        baseX = approach(baseX, sx, 0.35f, dt)
        baseY = approach(baseY, sy, 0.35f, dt)
        x = approach(x, ((baseX - sx) * 2.4f).coerceIn(-1f, 1f), 9f, dt)
        y = approach(y, ((baseY - sy) * 2.4f).coerceIn(-1f, 1f), 9f, dt)
    }

    override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
}
