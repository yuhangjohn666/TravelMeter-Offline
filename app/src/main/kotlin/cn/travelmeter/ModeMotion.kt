package cn.travelmeter

import cn.travelmeter.core.Mode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

internal fun blend(start: Float, end: Float, t: Float) = start + (end - start) * t

/** Smoothstep with zero velocity at the two joins. */
internal fun ramp(start: Float, end: Float, value: Float): Float {
    val t = ((value - start) / (end - start)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** Position is in tab widths. All stages are reversible, including the wings and reflections. */
internal data class ModePose(
    val vehicle: Mode,
    val position: Float = vehicle.ordinal.toFloat(),
    val facing: Float = 1f,
    val formation: Float = 0f,
    val pitch: Float = 0f,
    val caption: Float = 1f
) {
    val depth get() = ramp(.04f, .92f, formation)
    val detail get() = ramp(.34f, .95f, formation)
    val span get() = ramp(.23f, 1f, formation)

    fun labelAlpha(tab: Int): Float {
        val distance = abs(tab - position)
        val clear = ramp(.73f, .98f, distance)
        val seated = (1f - ramp(.02f, .27f, distance)) * caption
        return blend(seated, 1f, clear)
    }
}

/**
 * A fresh tap samples the current silhouette. Fold that silhouette in place first so a
 * change of vehicle or a reversal of direction always happens on a plain white surface.
 */
internal class ModeMotion(private val start: ModePose, val target: Mode) {
    private val delta = target.ordinal - start.position
    private val foldMs = (148f * start.formation).toInt()
    private val redirect = 1f - start.caption
    private val normalMs = when (target) {
        Mode.CAR -> 1210
        Mode.TRAIN -> 1360
        Mode.PLANE -> 1480
    } + (105 * (abs(delta) - 1f).coerceAtLeast(0f)).toInt()
    private val travelMs = (normalMs * blend(1f, .69f + .13f * min(1f, abs(delta)), redirect)).toInt()
    val durationMs = foldMs + travelMs

    fun at(progress: Float): ModePose {
        if (progress <= 0f) return start
        if (progress >= 1f) return ModePose(target)
        val elapsed = progress * durationMs
        if (elapsed < foldMs) {
            val remaining = 1f - ramp(0f, foldMs.toFloat(), elapsed)
            return start.copy(formation = start.formation * remaining, pitch = start.pitch * remaining)
        }
        val t = (elapsed - foldMs) / travelMs
        val travel = ramp(blend(.105f, .015f, redirect), .905f, t)
        val formation = min(t / blend(.355f, .235f, redirect), (1f - t) / .32f).coerceIn(0f, 1f)
        val pitch = if (target == Mode.PLANE) -6.5f * sin(2f * PI.toFloat() * travel) else 0f
        // Keep the text out of the way when the user changes destination mid-flight.
        val caption = start.caption * (1f - ramp(0f, .117f, t)) + ramp(.893f, 1f, t)
        return ModePose(target, start.position + delta * travel, if (delta < 0f) -1f else 1f,
            formation, pitch, caption)
    }
}

/** Cubic from the centre of a rounded end to its shoulder, in local drawing units. */
internal data class HullEnd(val tip: Float, val tangent: Float, val bend: Float, val shoulder: Float) {
    fun toward(end: HullEnd, fraction: Float) = HullEnd(
        blend(tip, end.tip, fraction), blend(tangent, end.tangent, fraction),
        blend(bend, end.bend, fraction), blend(shoulder, end.shoulder, fraction)
    )
}

internal data class VehicleOutline(val nose: HullEnd, val tail: HullEnd, val radius: Float, val waist: Float = 0f)

private val sedan = VehicleOutline(HullEnd(35f, 11.8f, 31.8f, 19f), HullEnd(35f, 12.9f, 32f, 22f), 15.6f, 1.2f)
private val express = VehicleOutline(HullEnd(56f, 5.3f, 35f, 14f), HullEnd(55f, 10.7f, 54.7f, 51.5f), 11.5f)
private val jet = VehicleOutline(HullEnd(42f, 2.8f, 35.7f, 29f), HullEnd(42f, 1f, 22f, 14f), 5.25f)

internal fun ModePose.outline(halfWidth: Float, halfHeight: Float): VehicleOutline {
    val radius = min(halfWidth, halfHeight)
    val cap = HullEnd(halfWidth, .55228475f * radius, halfWidth - .44771525f * radius, halfWidth - radius)
    val shape = when (vehicle) {
        Mode.CAR -> sedan
        Mode.TRAIN -> express
        Mode.PLANE -> jet
    }
    // Form the bow first. The trailing half takes a little longer to leave the tab.
    return VehicleOutline(cap.toward(shape.nose, ramp(.045f, .82f, formation)),
        cap.toward(shape.tail, ramp(.13f, .98f, formation)),
        blend(radius, shape.radius, depth), shape.waist * depth)
}
