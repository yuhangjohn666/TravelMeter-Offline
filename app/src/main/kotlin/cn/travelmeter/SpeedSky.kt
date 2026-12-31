package cn.travelmeter

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.abs
import kotlin.math.min

private data class SkyColors(val zenith: Color, val lower: Color, val core: Color, val horizon: Color,
                             val glow: Color, val tail: Float, val lanes: Float)

private val palettes = mapOf(
    SpeedBand.SKY to SkyColors(Color(0xFFB9DDFB),Color(0xFFCFEAFC),Color(0xFFF6FBFF),
        Color.Transparent,Color(0xFF71AEDD),46f,0f),
    SpeedBand.TRAILS to SkyColors(Color(0xFF90C6F6),Color(0xFFB9E3FF),Color(0xFFF0F9FF),
        Color.Transparent,Color(0xFF4587CD),62f,6f),
    SpeedBand.LAVENDER to SkyColors(Color(0xFF9D93ED),Color(0xFFDDCBFA),Color(0xFFF6F1FF),
        Color(0x65EADFFF),Color(0xFF7750CF),71f,7f),
    SpeedBand.GLACIER to SkyColors(Color(0xFF958BE1),Color(0xFF9BE2FB),Color(0xFFEDF5FF),
        Color(0x84C7C5FF),Color(0xFF5F58CC),82f,8f),
    SpeedBand.DAWN to SkyColors(Color(0xFFA191E1),Color(0xFFFFD3BA),Color(0xFFFFF5F3),
        Color(0xC6FFE5AC),Color(0xFF9564C4),101f,9f),
    SpeedBand.CRUISE to SkyColors(Color(0xFF6066A5),Color(0xFF8FD4F8),Color(0xFFECF6FF),
        Color(0xFFFFE5C8),Color(0xFF6867C6),148f,12f)
)

/** A shared overlay for both maps. Its alpha goes to zero above the fix and map credits. */
@Composable
internal fun SpeedSky(layout: LiveLayout, top: Dp, profile: SpeedProfile, kmh: Double?) {
    val band=profile.band(kmh)
    val colors=palettes.getValue(band)
    val upper by animateColorAsState(colors.zenith,tween(620),label="upper")
    val lower by animateColorAsState(colors.lower,tween(620),label="lower")
    val core by animateColorAsState(colors.core,tween(620),label="core")
    val rim by animateColorAsState(colors.horizon,tween(620),label="horizon")
    val cruise by animateFloatAsState(if (band==SpeedBand.CRUISE) 1f else 0f,tween(720),label="cruise")
    val mid=layout.topGap+layout.modes+layout.speedHeight*.48f
    val end=min(layout.fadeEnd,layout.pinY-12f).coerceAtLeast(mid+1f)
    val halfWidth=if (layout.wide) 330f else 278f
    Box(Modifier.fillMaxWidth().height(top+end.dp),contentAlignment=Alignment.TopCenter) {
        Canvas(Modifier.matchParentSize().graphicsLayer()) {
            val w=halfWidth*density
            val y=top.toPx()+mid*density
            val h=size.height-y
            val midX=center.x
            val line=layout.speedHeight*density
            // Diffuse light under the controls, then two overlapping washes either side of the digits.
            haze(midX,y,w,h,core,lower.copy(alpha=.88f),.74f)
            val bandY=y-line*.14f
            haze(midX,bandY-line*.27f,w*1.03f,line*.94f,upper.copy(.88f),upper.copy(.56f),.52f)
            haze(midX,y+line*.27f,w*.97f,min(line*.69f,h-line*.28f),
                lower,lower.copy(.79f),.64f)
            val horizon=y+line*(.32f-.15f*cruise)
            haze(midX,horizon,w,line*(.34f-.19f*cruise),rim,rim.copy(alpha=rim.alpha*.86f),.53f)
            if (cruise>.001f) {
                haze(midX,horizon-line*.105f,w,line*.115f,
                    Color.White.copy(.96f*cruise),Color.White.copy(.81f*cruise),.55f)
            }
            haze(midX,y,w*.61f,line*.70f,core,core.copy(.59f),.50f)
        }
        if (band!=SpeedBand.SKY) {
            MeteorLayer(colors,profile.meteorRate(kmh),Modifier
                .padding(top=top+(layout.topGap+layout.modes).dp)
                .widthIn(max=(halfWidth*1.98f).dp).fillMaxWidth().height(layout.speedHeight.dp))
        }
    }
}

private fun DrawScope.haze(x: Float,y: Float,rx: Float,ry: Float,inner: Color,outer: Color,stop: Float) {
    if (ry<=0f || inner.alpha==0f) return
    val origin=Offset(x,y)
    scale(rx/ry,1f,origin) {
        drawCircle(Brush.radialGradient(0f to inner,stop*.65f to lerp(inner,outer,.56f),
            stop to outer,stop+(1f-stop)*.55f to outer.copy(alpha=outer.alpha*.38f),
            1f to outer.copy(alpha=0f),center=origin,radius=ry),ry,origin)
    }
}

// Frame updates are read only by this small drawing layer, never by the map or the text.
@Composable
private fun MeteorLayer(colors: SkyColors, rate: Float, modifier: Modifier) {
    val owner=LocalLifecycleOwner.current
    val pace by animateFloatAsState(rate,tween(450),label="pace")
    val length by animateFloatAsState(colors.tail,tween(550),label="tail")
    val lanes by animateFloatAsState(colors.lanes,tween(450),label="lanes")
    val tint by animateColorAsState(colors.glow,tween(550),label="trail light")
    var cycles by remember { mutableDoubleStateOf(0.0) }
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val motion=coroutineContext[MotionDurationScale]
            var last=withFrameNanos { it }
            while (true) {
                withFrameNanos { frame ->
                    if (motion?.scaleFactor!=0f) cycles+=(frame-last).coerceIn(0L,80_000_000L)*1e-9*pace
                    last=frame
                }
            }
        }
    }
    Spacer(modifier.graphicsLayer().drawWithCache {
        val dpScale=density
        val span=size.width
        val beam=Path().apply {
            moveTo(0f,-.92f); quadraticTo(32f,-.44f,100f,0f)
            quadraticTo(32f,.44f,0f,.92f); close()
        }
        val white=Color.White
        val light=tint
        val streak=Brush.horizontalGradient(0f to white, .22f to white.copy(.92f),
            .61f to white.copy(.56f), 1f to white.copy(0f),endX=100f)
        val lightWash=Brush.radialGradient(0f to light.copy(.79f),.48f to light.copy(.40f),
            1f to light.copy(0f),center=Offset.Zero,radius=1f)
        val head=Brush.radialGradient(0f to white,.34f to white.copy(.8f),1f to white.copy(0f),
            center=Offset.Zero,radius=1f)
        val spark=Brush.radialGradient(listOf(white,white.copy(.45f),white.copy(0f)),center=Offset.Zero,radius=8f)
        val travel=span+182*density
        onDrawBehind {
            val phase=cycles
            val count=lanes
            val tail=length
            for ((index,m) in meteors.withIndex()) {
                val t=m.progress(phase)
                val x=span+5f*density-travel*t
                val width=tail*m.length*density
                if (x+width+9f*density<0f || count<=index) continue
                val across=abs(x+width*.24f-span*.5f)/(span*.5f)
                val focus=((across-.19f)/.37f).coerceIn(0f,1f)
                val mask=if (span>500*density) ((1.05f-across)/.26f).coerceIn(0f,1f) else 1f
                val alpha=m.brightness*(.19f+.81f*focus)*mask*(count-index).coerceIn(0f,1f)
                val y=size.height*m.lane+(t-.5f)*size.height*.09f
                withTransform({
                    translate(x,y)
                    rotate(-1.8f,Offset.Zero)
                    scale(dpScale,dpScale,Offset.Zero)
                }) {
                    scale(tail*m.length/100f,1f,Offset.Zero) {
                        // Broad feathered bloom, a narrow core, and a few uneven specks trailing it.
                        scale(66f,5.7f,Offset.Zero) {
                            translate(.46f,0f) { drawCircle(lightWash,1f,Offset.Zero,alpha) }
                        }
                        scale(42f,1.85f,Offset.Zero) {
                            translate(.68f,0f) { drawCircle(head,1f,Offset.Zero,alpha*.44f) }
                        }
                        drawPath(beam,streak,alpha)
                    }
                    for (j in 1..7) {
                        val k=(index*7+j*13)%17
                        val dx=(j*j*1.73f+1f)*tail*m.length/100f
                        val dy=(k-8)*.39f
                        drawCircle(white,.51f+k*.023f,Offset(dx,dy),alpha*(.97f-.068f*j))
                    }
                    drawCircle(spark,8f,Offset.Zero,alpha*.76f)
                    drawCircle(white,2.12f,Offset.Zero,alpha)
                }
            }
        }
    })
}
