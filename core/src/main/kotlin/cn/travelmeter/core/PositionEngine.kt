package cn.travelmeter.core

import kotlin.math.abs
import kotlin.math.hypot

private const val LIVE_MS = 5_000L
private const val LAST_KNOWN_MS = 300_000L

internal fun Fix.canTrack() = pos.valid && accuracy != null && when (origin) {
    Origin.GNSS -> accuracy in 0.0..65.0
    Origin.FUSED -> accuracy in 0.0..25.0
    Origin.NETWORK -> false
}

/** A coordinate can be useful even when it is unsuitable for measuring motion. */
data class Position(val fix: Fix, val reading: Reading? = null, val cached: Boolean = false) {
    val measurement get() = reading?.takeIf { !cached && it.accepted }
    val display get() = reading?.display?.takeUnless { cached }

    fun at(now: Long): Position? {
        val age = now - fix.mono
        if (age !in 0..LAST_KNOWN_MS) return null
        val ttl = if (fix.origin == Origin.NETWORK) 30_000L else LIVE_MS
        return if (cached || age > ttl) copy(reading=null,cached=true) else this
    }
}

data class Positions(private val latest: Map<Origin,Position> = emptyMap()) {
    fun best(now: Long): Position? {
        val candidates = latest.values.mapNotNull { it.at(now) }
        return candidates.firstOrNull { it.measurement != null && it.fix.origin == Origin.GNSS }
            ?: candidates.firstOrNull { it.measurement != null }
            ?: candidates.firstOrNull { it.display != null }
            ?: candidates.filterNot { it.cached }.minByOrNull { it.fix.accuracy ?: Double.MAX_VALUE }
            ?: candidates.maxByOrNull { it.fix.mono }
    }

    internal fun update(p: Position): Positions {
        val old = latest[p.fix.origin]
        if (old != null && (p.fix.mono < old.fix.mono || (p.cached && !old.cached))) return this
        return Positions(latest + (p.fix.origin to p))
    }
    internal fun without(origin: Origin) = Positions(latest - origin)
    fun coordinatesOnly() = Positions(latest.mapValues { it.value.copy(reading=null,cached=true) })
}

/**
 * Called only on the location callback thread. No map, database, or route is required.
 * At most one provider feeds motion at a time. Cached/network/approximate positions never
 * become observations in the trip, even if a provider attaches a speed to them.
 */
class PositionEngine(mode: Mode, private val startMono: Long = 0L,
                     initial: Positions = Positions()) {
    var mode = mode
        private set
    private val detector = ModeDetector()
    private val gps = Telemetry(mode,startMono)
    private val fused = Telemetry(mode,startMono)
    private var active: Fix? = null
    private var weak: Fix? = null
    var positions = initial
        private set

    fun select(next: Mode) {
        detector.reset()
        mode = next
        gps.mode = next
        fused.mode = next
    }

    fun disable(origin: Origin) {
        if (origin != Origin.NETWORK) detector.reset()
        positions = positions.without(origin)
        if (origin == Origin.GNSS) weak = null
        if (active?.origin == origin) {
            active = null
            gps.interrupt()
            fused.interrupt()
        }
    }

    // Horizontal and Doppler speed errors are independent. A weak GNSS fix may supply
    // a display-only speed. Its rejected status, raw observation and zero step are preserved.
    private fun speedOnly(f: Fix): Double? {
        val a = weak
        weak = f.takeIf { it.pos.valid && it.accuracy != null && it.accuracy in 65.0..250.0 &&
            it.speed != null && it.speed in 0.0..mode.limit &&
            it.speedAccuracy != null && it.speedAccuracy in 0.0..1.5 }
        if (a == null || weak == null || f.mono-a.mono !in 400L..3000L) return null
        val dt = (f.mono-a.mono)/1000.0
        val speed = requireNotNull(f.speed)
        val distance = a.pos.distance(f.pos)
        if (abs(speed-a.speed!!) > mode.acceleration*dt+3.0 ||
            distance > mode.limit*dt + 2*hypot(f.accuracy!!,a.accuracy!!) ||
            (distance<0.08 && speed>1.5)) return null
        return if (speed < maxOf(0.65,f.speedAccuracy!!)) 0.0 else speed
    }

    fun receive(f: Fix, now: Long, precise: Boolean, cached: Boolean = false,
                automatic: Boolean = true): Reading? {
        val age = now - f.mono
        if (f.mono < 0 || age !in 0..LAST_KNOWN_MS) return null
        val preview = cached || f.mono < startMono
        val positionOnly = !precise || f.origin == Origin.NETWORK || (f.origin == Origin.FUSED && !f.canTrack())
        if (preview || positionOnly || age > LIVE_MS) {
            if (!preview && f.origin != Origin.NETWORK && (f.origin == Origin.GNSS || active?.origin != Origin.GNSS))
                detector.reset()
            if (f.pos.valid) positions = positions.update(Position(f,cached=preview ||
                (f.origin != Origin.NETWORK && age > LIVE_MS)))
            if (!preview && precise && f.origin==Origin.GNSS && age > LIVE_MS) {
                return Reading(f,false,true,null,null,null,0.0,listOf("延迟定位"))
            }
            return null
        }
        val prev = active
        if (f.origin == Origin.FUSED && prev != null &&
            (f.mono <= prev.mono || (prev.origin == Origin.GNSS && now-prev.mono <= LIVE_MS))) return null

        // Prefer a fresh GNSS fix, but never bridge a jump between two independent providers.
        val telemetry = if (f.origin == Origin.GNSS) gps else fused
        if (prev?.origin != f.origin && f.canTrack()) {
            if (prev != null && f.mono < prev.mono) return null
            telemetry.interrupt()
        }
        val next = detector.observe(f,now,this.mode,automatic)
        var r = telemetry.process(f,detector.corroborated)
        if (next != null && r.accepted && r.speed != null) select(next)
        if (f.origin == Origin.GNSS) {
            if (f.canTrack()) weak = null
            else speedOnly(f)?.let { v -> r = r.copy(display=v,flags=r.flags+"仅地速参考") }
        }
        if (r.accepted) {
            active = f
            positions = positions.update(Position(f,r))
        } else if (f.pos.valid && !f.canTrack()) {
            positions = positions.update(Position(f,r))
            if (prev?.origin == f.origin) active = null
        }
        return r
    }
}
