package cn.travelmeter

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import cn.travelmeter.core.Mode
import kotlin.math.min

private val rim = Color(0xFF7299A8)
private val ice = Color(0xFFDAF2FF)
private val azure = Color(0xFF4BA9E3)
private val deep = Color(0xFF204D73)
private val coral = Color(0xFFEB6467)
private val white = Color.White

/** One closed, opaque path throughout the motion, including the idle white tab. */
private fun VehicleOutline.path() = Path().apply {
    val h = radius
    moveTo(nose.tip, 0f)
    cubicTo(nose.tip, -nose.tangent, nose.bend, -h, nose.shoulder, -h)
    cubicTo(nose.shoulder * .41f, -h + waist, -tail.shoulder * .41f, -h + waist, -tail.shoulder, -h)
    cubicTo(-tail.bend, -h, -tail.tip, -tail.tangent, -tail.tip, 0f)
    cubicTo(-tail.tip, tail.tangent, -tail.bend, h, -tail.shoulder, h)
    cubicTo(-tail.shoulder * .41f, h - waist, nose.shoulder * .41f, h - waist, nose.shoulder, h)
    cubicTo(nose.bend, h, nose.tip, nose.tangent, nose.tip, 0f)
    close()
}

/** Lighting comes from above the control. Reversing direction must not invert the light. */
internal fun DrawScope.drawVehicleSurface(pose: ModePose, compact: Boolean) {
    val slot = size.width / 3f
    val flightScale = if (compact && pose.vehicle == Mode.PLANE) .84f else 1f
    val unit = min(density * flightScale, slot / 103f)
    if (unit <= 0f || size.height <= 0f) return
    val shape = pose.outline((slot - density) / (2f * unit), size.height / (2f * unit))
    val x = (pose.position + .5f) * slot
    val rise = pose.depth * when (pose.vehicle) {
        Mode.CAR -> 1.35f
        Mode.TRAIN -> 1.7f
        Mode.PLANE -> 1.95f
    }
    withTransform({
        translate(x, size.height / 2f - unit * rise)
        rotate(pose.pitch, Offset.Zero)
        scale(pose.facing * unit, unit, Offset.Zero)
    }) {
        val body = shape.path()
        val depth = pose.depth
        val h = shape.radius
        shadow(body, 1.25f + 1.9f * rise, depth)
        if (pose.vehicle == Mode.PLANE && pose.span > 0f) wings(pose)

        drawPath(body, white)
        if (depth == 0f) return@withTransform
        // Pearl lacquer and a cool lower edge grow out of the white surface.
        drawPath(body, Brush.verticalGradient(
            0f to Color(0xFFB4D0D8), .085f to Color(0xFFF1FFFF), .27f to white,
            .54f to Color(0xFFF6FCFC), .76f to Color(0xFFD9E9F0),
            .91f to Color(0xFFC1DCE4), 1f to Color(0xFF81A8B8),
            startY = -h, endY = h
        ), alpha = depth)
        drawPath(body, rim, .63f * depth, Stroke(.66f))
        clipPath(body) {
            drawPath(body, white, .62f * depth, Stroke(1.95f))
            if (pose.detail > 0f) when (pose.vehicle) {
                Mode.CAR -> carRoof(pose)
                Mode.TRAIN -> trainRoof(pose, shape)
                Mode.PLANE -> fuselage(pose)
            }
            // A soft travelling reflection catches the curved surface on lift and landing.
            val edge = blend(-51f, 68f, pose.formation)
            val light = Brush.linearGradient(
                0f to white.copy(0f), .40f to white.copy(.59f), .7f to ice.copy(.48f),
                1f to ice.copy(0f), start = Offset(edge - 19f, -7f), end = Offset(edge + 12f, 5f)
            )
            drawPath(body, light, depth)
        }
        if (pose.vehicle == Mode.CAR && pose.detail > 0f) mirrors(pose.detail)
    }
}

private fun DrawScope.shadow(path: Path, offset: Float, depth: Float) {
    // A wide ambient shadow and a tighter contact shadow also work on Android 8.
    for (layer in 5 downTo 1) {
        val spread = layer * (.005f + .009f * depth)
        translate(0f, offset * (.42f + layer * .18f)) {
            scale(1f + spread, 1f + 2.8f * spread, Offset.Zero) {
                drawPath(path, Color(0xFF275C67), alpha = (.042f + .025f * depth) * (6 - layer) / 5f)
            }
        }
    }
}

private inline fun DrawScope.bothSides(crossinline draw: DrawScope.() -> Unit) {
    draw()
    scale(1f, -1f, Offset.Zero) { draw() }
}

private fun DrawScope.accent(path: Path, color: Color, width: Float, alpha: Float) {
    drawPath(path, color, alpha, Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private val canopy = Brush.linearGradient(
    0f to Color(0xFF204252), .24f to Color(0xFF397081), .36f to Color(0xFF6D9AA6),
    .42f to Color(0xFF466F82), .70f to Color(0xFF1E3D51), 1f to Color(0xFF3D717C),
    start = Offset(-12f, -14f), end = Offset(9f, 15f)
)

private fun DrawScope.carRoof(p: ModePose) {
    val a = p.detail
    val glass = ramp(.36f, .89f, p.formation)
    val trim = ramp(.56f, 1f, p.formation)
    // A continuous panoramic roof edged with narrow white pillars.
    scale(.58f + .42f * glass, .15f + .85f * glass, Offset.Zero) {
        val roof = Path().apply {
            moveTo(19f, 0f)
            cubicTo(19f, -11.8f, 15.7f, -12.4f, 10.5f, -12.3f)
            lineTo(-13f, -12.3f)
            cubicTo(-22f, -12.3f, -28.2f, -10.4f, -28.2f, 0f)
            cubicTo(-28.2f, 10.4f, -22f, 12.3f, -13f, 12.3f)
            lineTo(10.5f, 12.3f)
            cubicTo(15.7f, 12.4f, 19f, 11.8f, 19f, 0f)
            close()
        }
        drawPath(roof, canopy, glass)
        drawPath(roof, deep, .77f * trim, Stroke(.72f))
        drawRoundRect(Color(0xFF113143), Offset(-16f, -9.2f), Size(23f, 18.4f),
            CornerRadius(4.1f), alpha = .56f * trim)
        bothSides {
            accent(Path().apply {
                moveTo(-23.5f, 9.6f)
                cubicTo(-11f, 10.7f, 1f, 10.3f, 6f, 9.7f)
                quadraticTo(11f, 10.1f, 15.5f, 11.6f)
            }, white, 1.38f, trim)
        }
        accent(Path().apply {
            moveTo(6.2f, -9.6f)
            quadraticTo(10.2f, 0f, 6.2f, 9.6f)
        }, ice, .8f, .75f * trim)
        accent(Path().apply {
            moveTo(-16f, -9f)
            quadraticTo(-19.3f, 0f, -16f, 9f)
        }, ice, .76f, .60f * trim)
    }
    bothSides {
        accent(Path().apply {
            moveTo(18.4f, 7.6f)
            quadraticTo(25f, 7.8f, 29f, 10.3f)
        }, rim, .7f, .62f * a)
        drawLine(deep, Offset(32.3f, 5.8f), Offset(27.8f, 12.2f), 1.9f, StrokeCap.Round, alpha = trim)
        drawLine(ice, Offset(32.4f, 5.7f), Offset(28.5f, 11.5f), 1.06f, StrokeCap.Round, alpha = trim)
    }
    accent(Path().apply {
        moveTo(-29f, -11.4f)
        cubicTo(-33f, -7.7f, -33f, 7.7f, -29f, 11.4f)
    }, coral, 1.55f, trim)
}

private fun DrawScope.mirrors(a: Float) = bothSides {
    val extent = Offset(11f - 1.35f * a, 14f + 3.7f * a)
    drawLine(rim, Offset(12f, 13.9f), extent, 3.3f, StrokeCap.Round, alpha = a)
    drawLine(white, Offset(12f, 13.6f), extent, 2.05f, StrokeCap.Round, alpha = a)
}

private fun DrawScope.trainRoof(p: ModePose, shape: VehicleOutline) {
    val glass = ramp(.33f, .89f, p.formation)
    val stripe = ramp(.44f, .96f, p.formation)
    val rear = ramp(.56f, .99f, p.formation)
    val joint = -17f
    val end = -shape.tail.tip + 2.2f
    val rail = shape.radius - 2f
    // Extend the second coach and let the coral ribbons flow back from the windscreen.
    bothSides {
        val y = rail * (.62f + .38f * stripe)
        val side = Path().apply {
            moveTo(48f, 2.45f)
            cubicTo(40f, 5.9f, 26f, y, 12f, y)
            lineTo(blend(12f, end, stripe), y)
        }
        accent(side, white, 2.95f, .82f * stripe)
        accent(side, coral, 1.48f, stripe)
        accent(Path().apply {
            moveTo(51f, 1.85f)
            quadraticTo(44.7f, 6.1f, 35.6f, 7.9f)
        }, rim, .9f, rear)
        drawLine(ice, Offset(45.5f, 5.35f), Offset(39.2f, 7.4f), 1.32f,
            StrokeCap.Round, alpha = rear)
    }
    drawRoundRect(rim, Offset(joint - 1.5f, -rail - 1.5f), Size(3f, 2f * rail + 3f),
        CornerRadius(1f), alpha = .75f * rear)
    drawLine(ice, Offset(joint, -rail), Offset(joint, rail), 1.08f, alpha = rear)
    fun vent(x: Float, a: Float) {
        drawRoundRect(Color(0xFFB3CFD8), Offset(x - 5.2f, -5.7f), Size(10.4f, 11.4f),
            CornerRadius(1.8f), alpha = a)
        for (i in -2..2) {
            val dx = x + i * 1.76f
            drawLine(white, Offset(dx, -4.2f), Offset(dx, 4.2f), .91f, alpha = a * .84f)
        }
    }
    vent(-5.2f, stripe)
    vent(end + 14f, rear)
    // The lens swells lengthwise from a small pool of colour in the front half.
    translate(24f, 0f) {
        scale(.32f + .68f * glass, .18f + .82f * glass, Offset.Zero) {
            val screen = Path().apply {
                moveTo(-16.8f, -6.45f)
                cubicTo(-4f, -8.9f, 15f, -6f, 22.3f, 0f)
                cubicTo(15f, 6f, -4f, 8.9f, -16.8f, 6.45f)
                cubicTo(-20.2f, 4.8f, -20.2f, -4.8f, -16.8f, -6.45f)
                close()
            }
            drawPath(screen, canopy, glass)
            drawPath(screen, deep, .75f * stripe, Stroke(.7f))
            accent(Path().apply {
                moveTo(-3.4f, -6.3f)
                quadraticTo(3.7f, 0f, -3.4f, 6.3f)
            }, ice, 1.08f, .83f * stripe)
            accent(Path().apply {
                moveTo(.5f, -5f)
                quadraticTo(7f, -4.8f, 14.7f, -2.4f)
            }, white, .93f, .73f * rear)
        }
    }
}

private val wingLight = Brush.linearGradient(
    0f to Color(0xFF97B8C8), .32f to Color(0xFFD2E7EC), .54f to white,
    .68f to white, 1f to Color(0xFFB4DCD9),
    start = Offset(-14f, 3f), end = Offset(10f, 19f)
)

private fun DrawScope.wings(p: ModePose) {
    val span = p.span
    val sweep = ramp(.38f, 1f, p.formation)
    val tail = ramp(.40f, .91f, p.formation)
    // The root remains inside the body. Tips travel out before curving back.
    val x = blend(2f, -15.2f, sweep)
    val y = 2.6f + 31.2f * span
    val wing = Path().apply {
        moveTo(14.4f, 1.6f)
        cubicTo(10.8f, 3f + 9f * span, x + 8f, y - 5.5f * span, x, y)
        quadraticTo(x - 1.6f, y + 1.05f * span, x - 5.6f, y + 1.94f * span)
        cubicTo(x - 1.8f, y - 4f * span, -7f, 3.7f + 11f * span, -8f, 2f)
        close()
    }
    val stabilizer = Path().apply {
        moveTo(-23f, 0f)
        quadraticTo(-26f - 6f * tail, 2f + 8f * tail, -37.5f, 2f + 11.7f * tail)
        lineTo(-41.6f, 2f + 12.1f * tail)
        lineTo(-36f, .1f)
        close()
    }
    val finish = ramp(.56f, .99f, p.formation)
    // Drop both shadows in the same world direction, even on the mirrored wing.
    translate(0f, 5.3f * span) {
        bothSides {
            drawPath(wing, deep, .13f * span)
            drawPath(stabilizer, deep, .12f * tail)
        }
    }
    bothSides {
        drawPath(stabilizer, Brush.horizontalGradient(listOf(azure, ice, white), -42f, -24f), tail)
        drawPath(stabilizer, rim, .76f * tail, Stroke(.61f))
        translate(5.4f, 2.3f + 13.4f * span) {
            scale(.58f + .42f * sweep, .44f + .56f * sweep, Offset.Zero) {
                drawRoundRect(deep, Offset(-5f, -3.25f), Size(12.5f, 6.5f),
                    CornerRadius(2.45f), alpha = sweep)
                drawRoundRect(Brush.verticalGradient(listOf(ice, white, Color(0xFF72A7B5)), -3f, 3f),
                    Offset(-5.3f, -3.13f), Size(11.6f, 6.26f), CornerRadius(2f), alpha = sweep)
                drawLine(azure, Offset(4.4f, -2.9f), Offset(4.4f, 2.9f), 1.45f, alpha = finish)
            }
        }
        drawPath(wing, wingLight)
        drawPath(wing, rim, .89f * span, Stroke(.72f))
        accent(Path().apply {
            moveTo(-4.2f, 6f)
            quadraticTo(-5.8f, 17.8f, x + 2.5f, y - 5f)
        }, rim, .72f, finish * .76f)
        drawLine(azure, Offset(x, y), Offset(x - 5.3f, y + 1.84f), 1.57f,
            StrokeCap.Round, alpha = finish)
    }
}

private fun DrawScope.fuselage(p: ModePose) {
    val a = p.detail
    val trim = ramp(.59f, 1f, p.formation)
    val tail = Path().apply {
        moveTo(-42f, 0f)
        lineTo(-16.5f, -5.3f)
        quadraticTo(-31.5f, 0f, -16.5f, 5.3f)
        close()
    }
    drawPath(tail, Brush.horizontalGradient(listOf(deep, azure, ice), -41f, -17f), a)
    drawLine(deep, Offset(-39f, 0f), Offset(-25f, 0f), 1.4f, StrokeCap.Round, alpha = a)
    bothSides {
        drawLine(azure, Offset(-15f, 4.18f), Offset(28f, 4.18f), .92f, alpha = .90f * trim)
        accent(Path().apply {
            moveTo(34.9f, .85f + 2.15f * a)
            quadraticTo(37.1f, 2.4f * a, 38f, .42f)
        }, deep, 1.95f, a)
    }
}
