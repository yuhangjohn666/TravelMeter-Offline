package cn.travelmeter

import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.LayoutDirection

/** All map layers share this frame's label reservations, including the live controls. */
internal class MapLabels(data: MapData, v: RailProjection, private val d:Float, direction:LayoutDirection) {
    private val field=LabelField(v.size.width.toFloat(),v.size.height.toFloat(),d)
    private class Line(val name:String, val span:RailSpan, var color:Color, var active:Boolean)
    private val rails=mutableMapOf<String,Line>()
    private val names=mutableSetOf<String>()
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize=12*d
        isFakeBoldText=true
        strokeJoin=Paint.Join.ROUND
        textAlign=Paint.Align.CENTER
    }
    private val live=data.overlay!=null
    private val showRails=v.mpp*d<=350.0
    private var placed=0

    init {
        val w=field.width
        val h=field.height
        fun block(l:Float,t:Float,r:Float,b:Float) = field.exclude(LabelBox(l,t,r,b))
        val hud=data.overlay
        if (hud==null) {
            if (v is Viewport) block(0f,0f,144*d,46*d) else block(0f,0f,208*d,60*d)
            block(w-61*d,h/2-108*d,w,h/2+108*d)
            block(0f,h-58*d,122*d,h)
        } else {
            val pad=hud.controls
            val start=pad.calculateLeftPadding(direction).value*d
            val end=w-pad.calculateRightPadding(direction).value*d
            val top=pad.calculateTopPadding().value*d
            val bottom=h-pad.calculateBottomPadding().value*d
            block(0f,0f,w,top)
            block(0f,bottom,w,h)
            block(0f,top,start,bottom)
            block(end,top,w,bottom)
            val l=hud.layout
            val center=w*hud.centerX
            val half=if (l.compact) 152*d else 166*d
            block(center-half,top,center+half,top+l.readout*d)
            block(start,bottom-l.dockBottom*d,end,bottom)
            val right=end-l.dockInset*d
            block(right-l.dockWidth*d,top+l.dockTop*d,right,bottom)
            if (l.sideInfo) block(start,bottom-106*d,right-l.dockWidth*d,bottom)
            else block(start,top+(l.dockTop-58)*d,end,top+l.dockTop*d)
        }
        (data.current ?: data.recent)?.let {
            val a=v.at(it)
            block(a.x-21*d,a.y-21*d,a.x+21*d,a.y+21*d)
        }
    }

    fun rail(name:String?, color:Color, active:Boolean): RailSpan? {
        if (!showRails || name.isNullOrBlank() || name.length>24) return null
        val line=rails.getOrPut(name) { Line(name,RailSpan(field),color,active) }
        if (active) { line.color=color; line.active=true }
        return line.span
    }

    // A small station cluster gets one symbol. Never let a dot cover the current position.
    fun station(p:Offset):Boolean {
        val b=LabelBox(p.x-5*d,p.y-5*d,p.x+5*d,p.y+5*d)
        if (!field.free(b)) return false
        field.exclude(b)
        return true
    }

    fun railNames(canvas: Canvas) {
        val sorted=rails.values.sortedWith(compareByDescending<Line> { it.active }.thenByDescending { it.span.length })
        for (line in sorted) {
            if (placed >= (if(live) 4 else 9)) break
            val box=line.span.place(paint.measureText(line.name)+16*d) ?: continue
            // The opaque inset masks only this frame's pixels. Never cut, mutate or join the way.
            val ink=lerp(line.color,TextColor,.36f)
            fun pill(b:LabelBox,c:Color) {
                paint.color=c.toArgb()
                canvas.drawRoundRect(b.left,b.top,b.right,b.bottom,7*d,7*d,paint)
            }
            pill(box.pad(2*d),Color.White)
            pill(box,lerp(line.color,Color.White,.23f))
            pill(box.pad(-1.1f*d),lerp(Color.White,line.color,if(line.active) .14f else .075f))
            paint.color=ink.toArgb()
            canvas.drawText(line.name,box.x,box.y-(paint.ascent()+paint.descent())*.5f,paint)
            names.add(line.name)
            placed++
        }
    }

    fun point(canvas:Canvas,name:String?,p:Offset,ink:Color=TextColor,priority:Boolean=false) {
        if (placed >= (if(live) 10 else 26) || name.isNullOrBlank() || name.length>15 || name in names) return
        if (p.x !in 0f..field.width || p.y !in 0f..field.height) return
        val box=field.pointLabel(p.x,p.y,paint.measureText(name),priority) ?: return
        val y=box.y-(paint.ascent()+paint.descent())*.5f
        paint.color=Color.White.toArgb()
        paint.style=Paint.Style.STROKE
        paint.strokeWidth=3.5f*d
        canvas.drawText(name,box.x,y,paint)
        paint.style=Paint.Style.FILL
        paint.color=ink.toArgb()
        canvas.drawText(name,box.x,y,paint)
        names.add(name)
        placed++
    }
}
