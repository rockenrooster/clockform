package dev.clockform.clock.engine

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/** A spring integrated implicitly (stable for any step). damping 1 = critical, below 1 overshoots. */
internal class Spring(var x: Float = 0f, var v: Float = 0f) {
    fun update(target: Float, omega: Float, dt: Float, damping: Float = 1f): Float {
        val f = 1f + 2f * dt * damping * omega
        val hoo = dt * omega * omega
        val hhoo = dt * hoo
        val inv = 1f / (f + hhoo)
        val nx = (f * x + dt * v + hhoo * target) * inv
        val nv = (v + hoo * (target - x)) * inv
        x = nx; v = nv
        return x
    }

    fun snap(value: Float) { x = value; v = 0f }
    fun settledAt(target: Float, eps: Float): Boolean = abs(x - target) < eps && abs(v) < eps * 8f
}

/** Follows a value exactly while it moves continuously, but glides across jumps. */
internal class Glide(private val jump: Float, private val omega: Float) {
    private var last = Float.NaN
    private val gap = Spring()
    var value = 0f; private set

    fun update(target: Float, dt: Float): Float {
        if (last.isNaN()) last = target
        if (abs(target - last) > jump) gap.x += last - target
        last = target
        gap.update(0f, omega, dt)
        value = target + gap.x
        return value
    }
}

internal fun smoothstep(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3f - 2f * t) }
internal fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t
/** Frame-rate independent exponential approach. */
internal fun approach(x: Float, target: Float, rate: Float, dt: Float): Float = target + (x - target) * exp(-rate * dt)
internal fun hypot2(x: Float, y: Float): Float = sqrt(x * x + y * y)
