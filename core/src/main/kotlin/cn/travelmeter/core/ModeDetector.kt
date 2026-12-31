package cn.travelmeter.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/** Check native fixes before applying the current vehicle's speed ceiling. */
internal class ModeDetector {
    private var last: Fix? = null
    private var candidate: Mode? = null
    private val window=ArrayDeque<Fix>()
    var corroborated = false
        private set

    fun reset() {
        last = null
        candidate = null
        window.clear()
        corroborated = false
    }

    fun observe(f: Fix, now: Long, mode: Mode, enabled: Boolean): Mode? {
        val v = f.speed
        if (!enabled || f.origin == Origin.NETWORK || !f.pos.valid ||
            f.accuracy == null || f.accuracy !in 0.0..25.0 ||
            (f.speedAccuracy ?: 0.0) !in 0.0..1.5 || v == null || v !in 0.0..Mode.PLANE.limit ||
            now-f.mono !in 0..3000) {
            reset()
            return null
        }
        val target = when {
            v >= 500.0/3.6 && mode != Mode.PLANE -> Mode.PLANE
            v > 150.0/3.6 && mode == Mode.CAR -> Mode.TRAIN
            else -> null
        }
        val prev = last
        val elapsed = f.mono - (prev?.mono ?: f.mono)
        corroborated = false
        if (prev != null && f.origin == prev.origin && elapsed in 400L..3000L) {
            val dt = elapsed / 1000.0
            val expected = (prev.speed!! + v) * .5 * dt
            val distance = f.pos.distance(prev.pos)
            val noise = hypot(f.accuracy,prev.accuracy!!)
            // The phone can deliver positions and Doppler speeds at slightly different times.
            // Reject gross discrepancies here, then compare the whole window below.
            corroborated = abs(v - prev.speed) <= Mode.PLANE.acceleration * dt + 3 &&
                distance >= expected*.5 && abs(distance - expected) <= max(expected*.5,noise*1.5)
        }
        if (candidate != target || !corroborated || target==null) window.clear()
        last = f
        candidate = target
        if (target==null) return null
        window.addLast(f)
        while (window.size>1 && f.mono-window[1].mono>=10_000) window.removeFirst()
        if (f.mono-window.first().mono<10_000) return null
        var measured=0.0
        var expected=0.0
        window.zipWithNext { a,b ->
            measured+=a.pos.distance(b.pos)
            expected+=(a.speed!!+b.speed!!)*(b.mono-a.mono)/2000.0
        }
        return target.takeIf { abs(measured-expected)<=expected*.20 &&
            window.first().pos.distance(f.pos)>=expected*.5 }
    }
}

data class ModeChange(val time: Long, val mono: Long, val from: Mode, val to: Mode, val automatic: Boolean) {
    val description get() = "${from.title} → ${to.title} · ${if (automatic) "自动切换" else "手动切换"}"
}
