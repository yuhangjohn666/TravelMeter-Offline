package cn.travelmeter.core

/** Excludes speed derived from positional drift and imprecise fixes. */
private fun Reading.stableSpeed(): Double? {
    if (raw.origin != Origin.GNSS || !accepted || raw.speed == null || "位移估速" in flags || (raw.accuracy ?: return null) > 25.0 ||
        (raw.speedAccuracy ?: 0.0) > 1.5) return null
    return speed?.takeIf { it.isFinite() }
}

private val consecutive = 400L..3000L

/** Least-squares slope of speed versus elapsed seconds, never across a gap. */
internal class SpeedTrend {
    private val window = ArrayDeque<Pair<Long,Double>>()
    fun reset() = window.clear()

    fun observe(r: Reading): Double? {
        val v = r.stableSpeed()
        val now = r.raw.mono
        if (r.breakBefore || v == null || window.lastOrNull()?.let { now-it.first !in consecutive } == true) reset()
        if (v == null) return null
        window.addLast(now to v)
        while (window.size > 5 || now-window.first().first > 6000) window.removeFirst()
        if (window.size < 3) return null
        val meanT = window.sumOf { (it.first-now)/1000.0 } / window.size
        val meanV = window.sumOf { it.second } / window.size
        var cov = 0.0
        var variance = 0.0
        for ((time,speed) in window) {
            val dt = (time-now)/1000.0 - meanT
            cov += dt * (speed-meanV)
            variance += dt * dt
        }
        return cov / variance
    }
}

/** Display override only. The GNSS pipeline never consumes this speed. */
data class ManualSpeed(val kmh: Double, val autoResume: Boolean, val since: Long,
                       val streak: Int = 0, val last: Long? = null) {
    init { require(kmh.isFinite() && kmh >= 0) }

    fun after(r: Reading, receivedAt: Long): ManualSpeed? {
        if (!autoResume || r.raw.mono <= since) return this
        if (r.stableSpeed() == null || receivedAt - r.raw.mono !in 0..3000)
            return copy(streak=0,last=null)
        val n = if (!r.breakBefore && last != null && r.raw.mono-last in consecutive) streak+1 else 1
        return if (n>=3) null else copy(streak=n,last=r.raw.mono)
    }

    companion object {
        fun parse(text: String, mode: Mode): Double? {
            val number = text.trim().replace(',','.')
            if (!number.matches(Regex("""[0-9]{1,4}(?:\.[0-9])?"""))) return null
            return number.toDoubleOrNull()?.takeIf { it in 0.0..(mode.limit*3.6) }
        }
    }
}

/** An independent history event, including intervals in which no GPS fix exists. */
data class SpeedNote(val time: Long, val mono: Long, val kmh: Double?, val reason: String)
