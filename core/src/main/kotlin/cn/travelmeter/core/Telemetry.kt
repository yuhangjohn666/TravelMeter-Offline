package cn.travelmeter.core

import kotlin.math.*

enum class Mode(val title: String, val limit: Double, val acceleration: Double) {
    CAR("汽车", 90.0, 13.0), TRAIN("火车", 155.0, 6.0), PLANE("飞机", 410.0, 22.0)
}

data class Geo(val lat: Double, val lon: Double) {
    val valid get() = lat in -90.0..90.0 && lon in -180.0..180.0
    fun distance(other: Geo): Double {
        val a = sin(Math.toRadians(other.lat - lat) / 2).pow(2) +
            cos(Math.toRadians(lat)) * cos(Math.toRadians(other.lat)) *
            sin(Math.toRadians(other.lon - lon) / 2).pow(2)
        return 12742017.6 * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }
    fun bearing(other: Geo): Double {
        val p = Math.toRadians(lat)
        val q = Math.toRadians(other.lat)
        val d = Math.toRadians(other.lon - lon)
        return (Math.toDegrees(atan2(sin(d)*cos(q), cos(p)*sin(q) - sin(p)*cos(q)*cos(d))) + 360) % 360
    }
}

enum class Origin(val title: String) { GNSS("GNSS"), FUSED("系统融合"), NETWORK("网络定位") }

data class Fix(
    val time: Long, val mono: Long, val pos: Geo, val accuracy: Double?,
    val speed: Double? = null, val speedAccuracy: Double? = null, val bearing: Double? = null,
    val altitude: Double? = null, val verticalAccuracy: Double? = null,
    val pressure: Double? = null, val mock: Boolean = false, val origin: Origin = Origin.GNSS
)

data class Reading(
    val raw: Fix, val accepted: Boolean, val breakBefore: Boolean, val speed: Double?,
    val display: Double?, val height: Double?, val distance: Double, val flags: List<String>,
    val heading: Double? = null, val acceleration: Double? = null
)

data class Stats(
    val meters: Double = 0.0, val peak: Double? = null, val high: Double? = null,
    val low: Double? = null, val count: Int = 0, val valid: Int = 0, val flagged: Int = 0
) {
    fun add(r: Reading) = Stats(meters + r.distance, listOfNotNull(peak, r.speed).maxOrNull(),
        listOfNotNull(high, r.height).maxOrNull(), listOfNotNull(low, r.height).minOrNull(),
        count + 1, valid + (if (r.accepted) 1 else 0), flagged + (if (r.flags.isEmpty()) 0 else 1))
}

/** All filters consume monotonic time. A rejected observation never moves the last good anchor. */
class Telemetry(internal var mode: Mode, private val startMono: Long) {
    private val trend = SpeedTrend()
    private val positions=ArrayDeque<Fix>()

    // Require sustained forward motion well beyond the uncertainty of both endpoints.
    private fun displacement(f: Fix, separate: Boolean): Double? {
        if (separate || f.accuracy!! > 25) positions.clear()
        if (f.accuracy!! > 25) return null
        positions.addLast(f)
        while (positions.size>7 || f.mono-positions.first().mono>6000) positions.removeFirst()
        if (positions.size<3) return null
        val a=positions.first()
        val dt=(f.mono-a.mono)/1000.0
        val d=a.pos.distance(f.pos)
        if (dt<1.5 || d<max(10.0,2*hypot(a.accuracy!!,f.accuracy))) return null
        val mid=positions[positions.size/2]
        val ratio=a.pos.distance(mid.pos)/d
        if (ratio !in 0.18..0.82 || ratio+mid.pos.distance(f.pos)/d>1.15) return null
        return (d/dt).takeIf { it<=mode.limit }
    }
    fun interrupt() {
        trend.reset()
        positions.clear()
        last=null
        lastHeight=null
        identicalSince=null
        lastWasInvalid = true
        lastNative = null
    }
    private var last: Reading? = null
    private var lastHeight: Fix? = null
    private var lastNative: Fix? = null
    private var lastWasInvalid = false
    private var identicalSince: Long? = null

    fun process(f: Fix, corroborated: Boolean = false): Reading {
        val p = last
        val prev = p?.raw
        val dt = if (prev == null) 0.0 else (f.mono - prev.mono) / 1000.0
        val flags = mutableListOf<String>()
        if (f.mock) flags += "模拟定位"
        fun reject(reason: String): Reading {
            lastWasInvalid = true
            trend.reset()
            return Reading(f, false, true, null, null, null, 0.0, flags + reason)
        }
        if (!f.canTrack()) return reject("水平精度不足")
        val accuracy = requireNotNull(f.accuracy)
        if (f.mono < startMono || (prev != null && dt <= 0.0)) return reject("过期或乱序")
        val gap = dt > 8
        if (gap) flags += "定位中断"
        val separate = prev == null || gap || lastWasInvalid
        val delta = prev?.pos?.distance(f.pos) ?: 0.0
        val noise = hypot(accuracy, prev?.accuracy ?: 0.0).coerceAtLeast(2.0)
        // A train or plane may exceed the old mode's ceiling while identification is pending.
        // Only relax it when independent coordinate displacement agrees with the native speed.
        val limit = if (corroborated && (f.speed ?: 0.0) > mode.limit) Mode.PLANE.limit else mode.limit
        if (prev != null && !gap && delta > limit * dt + 2 * noise) return reject("位置跳变")
        val estimated=displacement(f,separate)
        identicalSince = if (!separate && delta < 0.08) identicalSince ?: prev?.mono else null
        val fixed = identicalSince != null && (f.speed ?: 0.0) * (f.mono - identicalSince!!) / 1000 > max(5.0, noise)

        var speed = f.speed
        val baseline = lastNative
        val age = baseline?.let { (f.mono - it.mono) / 1000.0 } ?: 0.0
        when {
            speed == null -> {
                flags += "缺少原生速度"
                if (!separate && dt >= 0.5 && f.origin == Origin.GNSS) {
                    speed = if (delta <= noise) 0.0 else (delta / dt).takeIf { it <= mode.limit }
                    if (speed != null) flags += "位移估速"
                }
            }
            speed !in 0.0..limit -> { flags += "速度超限"; speed = null }
            fixed -> { flags += "位置重复但速度非零"; speed = null }
            f.speedAccuracy != null && f.speedAccuracy !in 0.0..4.0 -> { flags += "速度精度不足"; speed = null }
            baseline?.speed != null && age in 0.001..8.0 &&
                abs(speed - baseline.speed) > mode.acceleration * age + 3 + (f.speedAccuracy ?: 1.0) -> {
                flags += "速度跳变"
                speed = null
            }
            else -> lastNative = f
        }
        val weakNative=f.speed==null || (f.speedAccuracy ?: 0.0)>4.0 ||
            (f.speed==0.0 && positions.takeLast(3).all { it.speed==0.0 })
        if (weakNative && estimated!=null && !fixed && delta>0.25 && !separate) {
            speed=estimated
            if ("位移估速" !in flags) flags+="位移估速"
            lastNative=null
        }
        if (speed != null && speed < max(0.65, min(1.5, f.speedAccuracy ?: 0.0)) && delta <= noise * 1.5) {
            if (speed > 0) flags += "静止抑制"
            speed = 0.0
        }
        val smooth = when {
            speed == null || speed == 0.0 || separate || p?.display == null -> speed
            else -> p.display + (speed - p.display) * (1 - exp(-dt / 1.15))
        }
        // Position jitter should not accumulate into mileage. Never bridge a signal gap.
        val step = when {
            separate || speed == 0.0 || (speed==null && f.origin==Origin.FUSED) -> 0.0
            speed == null -> if (delta > noise * 1.5 && delta <= dt * mode.limit) delta else 0.0
            "位移估速" in flags && estimated!=null -> estimated*dt
            p?.speed != null && f.speed != null && prev?.speed != null ->
                (p.speed + speed) * dt / 2
            else -> if (delta > noise) delta else 0.0
        }
        val h0 = lastHeight
        val h = f.altitude?.takeIf { f.origin == Origin.GNSS }?.takeIf {
            it in -1000.0..22000.0 && (f.verticalAccuracy == null || f.verticalAccuracy in 0.0..60.0) &&
                (h0?.altitude == null || abs(it - h0.altitude) <=
                    (if (mode == Mode.PLANE) 65.0 else 12.0) * (f.mono - h0.mono) / 1000 +
                    max(15.0, (h0.verticalAccuracy ?: 8.0) + (f.verticalAccuracy ?: 8.0)))
        }
        if (h != null) lastHeight = f else if (f.origin == Origin.GNSS && f.altitude != null) flags += "高度异常"
        val direction = prev?.takeIf { !separate && delta > noise * 1.65 }?.pos?.bearing(f.pos)
        val nativeDirection = f.bearing?.takeIf { it in 0.0..360.0 }
        val heading = when {
            (speed ?: 0.0) < 1.5 -> null
            nativeDirection == null -> direction
            direction != null && abs((nativeDirection - direction + 540) % 360 - 180) > 45 -> {
                flags += "航向与轨迹冲突"
                direction
            }
            else -> nativeDirection
        }
        val r = Reading(f, true, separate, speed, smooth, h, step, flags, heading)
        return r.copy(acceleration = trend.observe(r)).also {
            last = it
            lastWasInvalid = false
        }
    }
}
