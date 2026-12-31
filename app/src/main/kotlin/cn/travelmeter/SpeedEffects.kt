package cn.travelmeter

import cn.travelmeter.core.Mode

/** Visuals use the same ground speed or manual reference as the readout, in km/h. */
internal enum class SpeedBand { SKY, TRAILS, LAVENDER, GLACIER, DAWN, CRUISE }

/** Strict lower bounds for the five moving bands. Independent of GNSS and mode detection. */
internal class SpeedProfile(
    private val trails: Int,
    private val lavender: Int,
    private val glacier: Int,
    private val dawn: Int,
    private val peak: Int
) {
    fun band(kmh: Double?) = when {
        kmh == null || !kmh.isFinite() || kmh <= trails -> SpeedBand.SKY
        kmh <= lavender -> SpeedBand.TRAILS
        kmh <= glacier -> SpeedBand.LAVENDER
        kmh <= dawn -> SpeedBand.GLACIER
        kmh <= peak -> SpeedBand.DAWN
        else -> SpeedBand.CRUISE
    }

    // Cycles per second. Scale the original flight curve to each mode's speed range.
    fun meteorRate(kmh: Double?): Float = when {
        kmh == null || !kmh.isFinite() || kmh <= trails -> 0.0
        kmh <= dawn -> .34 + .324 * (kmh - trails) / (dawn - trails)
        kmh <= peak -> .664 + .525 * (kmh - dawn) / (peak - dawn)
        else -> 1.42
    }.toFloat()
}

private val road = SpeedProfile(60, 80, 95, 105, 115)
private val rail = SpeedProfile(120, 160, 250, 300, 340)
private val air = SpeedProfile(290, 300, 340, 380, 800)

internal val Mode.speedProfile: SpeedProfile
    get() = when (this) {
        Mode.CAR -> road
        Mode.TRAIN -> rail
        Mode.PLANE -> air
    }

internal data class Meteor(val lane: Float, val start: Float, val pace: Float, val length: Float,
                           val brightness: Float) {
    fun progress(cycles: Double) = ((cycles*pace + start) % 1.0).toFloat()
}

// Offsets are fixed across speed changes. Only the accumulated distance drives the motion.
internal val meteors = listOf(
    Meteor(.15f,.14f,1.05f,.87f,.95f), Meteor(.38f,.71f,.81f,1f,.88f),
    Meteor(.82f,.23f,.92f,.62f,.86f), Meteor(.60f,.92f,1.16f,.85f,1f),
    Meteor(.26f,.43f,.70f,.49f,.60f), Meteor(.70f,.57f,.78f,.52f,.69f),
    Meteor(.50f,.30f,1.03f,.75f,.93f), Meteor(.90f,.79f,.87f,.44f,.65f),
    Meteor(.08f,.87f,.92f,.48f,.75f), Meteor(.54f,.62f,.65f,.37f,.64f),
    Meteor(.30f,.11f,1.15f,.72f,.80f), Meteor(.76f,.42f,.97f,.73f,.82f)
)

/** Camera levels are logarithmic. Never zoom in to enter flight if a wider region is visible. */
internal class FlightZoom(initialFlight: Boolean) {
    private var flight = initialFlight
    private var beforeFlight = GROUND
    fun switch(toFlight: Boolean, currentLevel: Float, browsing: Boolean): Float? {
        if (flight == toFlight) return null
        flight = toFlight
        if (browsing) {
            beforeFlight = GROUND
            return null
        }
        val next = if (toFlight) {
            beforeFlight = currentLevel
            minOf(currentLevel, AIR)
        } else beforeFlight
        return next.takeIf { it != currentLevel }
    }

    companion object {
        const val GROUND = 15f
        const val AIR = 10f
        fun initial(flight: Boolean) = if (flight) AIR else GROUND
        fun metersPerDp(level: Float) = 4.35 * Math.pow(2.0, (GROUND-level).toDouble())
        fun level(metersPerDp: Double) = GROUND - kotlin.math.log2(metersPerDp/4.35).toFloat()
    }
}
