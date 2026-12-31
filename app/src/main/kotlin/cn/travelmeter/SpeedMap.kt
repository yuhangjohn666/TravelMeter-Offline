package cn.travelmeter

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.runtime.Composable
import cn.travelmeter.core.Position

/** Only the composition of the map changes when the speed display is collapsed. */
class SpeedOverlay internal constructor(
    val center: Float, val centerX: Float, val controls: PaddingValues,
    internal val layout: LiveLayout,
    val dock: @Composable (Boolean, () -> Unit) -> Unit
)

fun Position.coordinates(includeAccuracy: Boolean = true): String {
    val label=if (cached) "上次位置" else "WGS84"
    val coordinates = "$label  ${fix.pos.lon.num(5)}, ${fix.pos.lat.num(5)}"
    return if (includeAccuracy && fix.accuracy != null) "$coordinates   ±${fix.accuracy.num(0)} m" else coordinates
}

fun DrawScope.mapBackground() {
    drawRect(Brush.linearGradient(listOf(Color(0xFFDCEAF6),Color(0xFFE6F1FC),Color(0xFFD7E7F4)),
        Offset(size.width*.05f,size.height*.5f),Offset(size.width,size.height)))
}

fun DrawScope.locationMarker(pin: Offset, data: MapData) {
    val tint=when {
        data.current==null -> Dim
        data.uncertain -> Amber
        else -> Accent
    }
    drawCircle(tint.copy(alpha=.13f),24*density,pin)
    drawCircle(tint.copy(alpha=.14f),17*density,pin)
    if (data.heading==null) {
        drawCircle(Color.White,10*density,pin)
        drawCircle(tint,7*density,pin)
    } else rotate(data.heading.toFloat(),pin) {
        val pointer=Path().apply {
            moveTo(pin.x,pin.y-15*density)
            lineTo(pin.x+11*density,pin.y+11*density)
            lineTo(pin.x,pin.y+6*density)
            lineTo(pin.x-11*density,pin.y+11*density)
            close()
        }
        drawPath(pointer,Color.White,style=Stroke(5*density,join=StrokeJoin.Round))
        drawPath(pointer,tint)
    }
}
