package dev.clockform.clock.render

import kotlin.math.exp

/** Critically damped spring, integrated implicitly (stable for any dt). */
internal class CritSpring(var x: Float = 0f, var v: Float = 0f) {
    fun update(target: Float, omega: Float, dt: Float): Float {
        val f = 1f + 2f * dt * omega
        val hoo = dt * omega * omega
        val hhoo = dt * hoo
        val detInv = 1f / (f + hhoo)
        val nx = (f * x + dt * v + hhoo * target) * detInv
        val nv = (v + hoo * (target - x)) * detInv
        x = nx
        v = nv
        return x
    }

    fun snap(value: Float) {
        x = value
        v = 0f
    }
}

/**
 * Follows a value exactly while it changes continuously, but glides across jumps: on a discontinuity the gap is kept
 * as an offset that decays with a critically damped spring.
 */
internal class JumpSmoother(private val threshold: Float, private val omega: Float) {
    private var last = Float.NaN
    private val offset = CritSpring()
    var value = 0f
        private set

    fun update(target: Float, dt: Float): Float {
        if (last.isNaN()) {
            last = target
            offset.snap(0f)
        } else if (kotlin.math.abs(target - last) > threshold) {
            offset.x += last - target
        }
        last = target
        offset.update(0f, omega, dt)
        value = target + offset.x
        return value
    }
}

internal object Ease {
    fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    /** Frame-rate independent exponential approach. */
    fun approach(current: Float, target: Float, rate: Float, dt: Float): Float = target + (current - target) * exp(-rate * dt)
}
