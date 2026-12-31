package cn.travelmeter

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import cn.travelmeter.core.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

val CanvasColor = Color(0xFFF3F7FB)
val Panel = Color.White
val Edge = Color(0xFFDAE6EF)
val Accent = Color(0xFF216DA3)
val Sky = Color(0xFF397CA7)
val Amber = Color(0xFFAC5A16)
val Rose = Color(0xFFBB4244)
val TextColor = Color(0xFF162635)
val Dim = Color(0xFF506779)
val OnAccent = Color.White
val Breeze = Color(0xFFE0F1FF)
val AppColors = lightColorScheme(primary=Accent,onPrimary=OnAccent,secondary=Sky,background=CanvasColor,
    surface=Panel,onSurface=TextColor,onBackground=TextColor,outline=Dim,error=Rose,
    surfaceContainerHigh=Panel, surfaceContainerHighest=CanvasColor, onSurfaceVariant=Dim,
    secondaryContainer=Breeze,onSecondaryContainer=Accent, primaryContainer=Breeze,onPrimaryContainer=Accent,
    inverseSurface=TextColor,inverseOnSurface=Color.White)
val Corner = RoundedCornerShape(22.dp)
fun Modifier.floatingSurface(shape: Shape = CircleShape) = this
    .shadow(5.dp, shape, clip=false, ambientColor=Color(0x55335D64), spotColor=Color(0x44335D64))
    .clip(shape).background(Panel.copy(alpha=.94f)).border(1.dp,Panel.copy(alpha=.84f),shape)
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
val Numerals = FontFamily(listOf(400,500,600,700).map { weight ->
    Font(R.font.manrope,weight=FontWeight(weight),
        variationSettings=FontVariation.Settings(FontVariation.weight(weight)))
})

fun Double?.num(places: Int=1): String =
    this?.takeIf { it.isFinite() }?.let { String.format(Locale.US,"%.${places}f",it) } ?: "—"
fun Double?.kmh() = this?.times(3.6).num()
fun Double?.signedAcceleration(): String = when {
    this == null || !isFinite() -> "—"
    kotlin.math.abs(this)<0.005 -> "0.00"
    this>0 -> "+${num(2)}"
    else -> num(2).replace('-', '−')
}
fun Long.duration(): String {
    val sec = coerceAtLeast(0)/1000
    return "%02d:%02d:%02d".format(Locale.US,sec/3600,sec/60%60,sec%60)
}
fun Long?.clock(pattern: String = "HH:mm:ss") = this?.let {
    DateTimeFormatter.ofPattern(pattern).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(it))
} ?: "—"
fun Double?.lengthText() = when {
    this == null -> "长度未知"
    this >= 1000 -> "${(this/1000).num(2)} km"
    else -> "${num(0)} m"
}
fun Mode.glyph() = listOf(Symbol.Car,Symbol.Train,Symbol.Plane)[ordinal]

enum class Symbol { Play, Edit, Satellite, Network, Resume, Map, Chart, Time, Train, Car, Plane, Arrow, Track, Pin, Plus, Minus, Center, Fit, Close, Bridge, Hill, Back, Save, Folder, Portrait, Landscape, History }

@Composable
fun Mark(symbol: Symbol, color: Color=Accent, size: Int=21) {
    Canvas(Modifier.size(size.dp)) {
        val scale = this.size.minDimension / 24
        fun p(x: Int,y: Int) = Offset(scale*x,scale*y)
        val w = scale*1.85f
        val style = Stroke(w,cap=StrokeCap.Round,join=StrokeJoin.Round)
        fun line(vararg coords: Int) {
            val path = Path()
            path.moveTo(coords[0]*scale,coords[1]*scale)
            for (i in 2 until coords.size step 2) path.lineTo(coords[i]*scale,coords[i+1]*scale)
            drawPath(path,color,style=style)
        }
        fun rect(x: Int,y: Int,a: Int,b: Int,r: Int=2) =
            drawRoundRect(color,p(x,y),Size(a*scale,b*scale),CornerRadius(r*scale),style=style)
        fun circle(x: Int,y: Int,r: Int) = drawCircle(color,r*scale,p(x,y),style=style)
        when(symbol) {
            Symbol.Play -> line(7,4,20,12,7,20,7,4)
            Symbol.Edit -> { line(4,16,17,3,21,7,8,20,3,21,4,16); line(14,6,18,10) }
            Symbol.Satellite -> {
                line(8,10,14,4,20,10,14,16,8,10)
                line(10,8,5,3,2,6,7,11)
                line(16,14,21,19,18,22,13,17)
                line(17,7,21,3)
                for(r in listOf(4,8)) drawArc(color,270f,90f,false,p(3-r,21-r),Size(r*2*scale,r*2*scale),style=style)
            }
            Symbol.Network -> {
                circle(12,9,2)
                line(8,21,12,11,16,21)
                line(9,19,15,19)
                for(r in listOf(6,10)) for(a in listOf(-37f,143f))
                    drawArc(color,a,74f,false,p(12-r,9-r),Size(r*2*scale,r*2*scale),style=style)
            }
            Symbol.Resume -> { line(4,10,2,5,8,5); line(3,6,12,6,17,11,17,17,11,21,5,18) }
            Symbol.Map -> { line(2,6,9,3,15,6,22,3,22,18,15,21,9,18,2,21,2,6); line(9,3,9,18); line(15,6,15,21) }
            Symbol.Chart -> { line(3,3,3,21,22,21); line(7,15,11,10,15,13,21,5); line(17,5,21,5,21,9) }
            Symbol.Portrait, Symbol.Landscape -> {
                // Show the destination orientation, with a quarter turn around the corner.
                if (symbol==Symbol.Portrait) {
                    rect(11,3,11,18,3); line(15,18,18,18)
                    drawArc(color,180f,82f,false,p(2,4),Size(13*scale,13*scale),style=style)
                    line(1,10,3,13,6,11)
                } else {
                    rect(2,11,20,11,3); line(10,19,14,19)
                    drawArc(color,218f,118f,false,p(5,2),Size(14*scale,14*scale),style=style)
                    line(14,6,19,8,21,4)
                }
            }
            Symbol.History -> {
                drawArc(color,195f,316f,false,p(3,3),Size(18*scale,18*scale),style=style)
                line(2,5,3,10,7,9); line(12,7,12,12,16,14)
            }
            Symbol.Time -> { circle(12,12,9); line(12,6,12,12,16,14) }
            Symbol.Train -> {
                val nose=Path().apply {
                    moveTo(6.5f*scale,21f*scale)
                    lineTo(6.5f*scale,11f*scale)
                    cubicTo(6.5f*scale,5.5f*scale,10f*scale,1.5f*scale,12f*scale,1.5f*scale)
                    cubicTo(14f*scale,1.5f*scale,17.5f*scale,5.5f*scale,17.5f*scale,11f*scale)
                    lineTo(17.5f*scale,21f*scale); close()
                }
                drawPath(nose,color,style=style)
                line(10,10,12,6,14,10,10,10)
                line(7,16,17,16)
            }
            Symbol.Car -> {
                rect(5,2,14,20,5); line(3,9,5,8); line(21,9,19,8)
                line(8,8,12,7,16,8,15,10,9,10,8,8); line(9,16,8,18,16,18,15,16)
            }
            Symbol.Plane -> line(2,13,10,7,10,4,12,1,14,4,14,7,22,13,22,15,14,12,13,18,16,21,16,22,12,21,8,22,8,21,11,18,10,12,2,15,2,13)
            Symbol.Arrow -> line(9,5,16,12,9,19)
            Symbol.Back -> line(15,5,8,12,15,19)
            Symbol.Track -> { circle(6,5,3); circle(18,19,3); line(6,8,6,16,9,19,14,19); line(18,16,18,8,15,5,10,5) }
            Symbol.Pin -> { circle(12,9,6); circle(12,9,2); line(7,13,12,21,17,13) }
            Symbol.Plus -> { line(4,12,20,12); line(12,4,12,20) }
            Symbol.Minus -> line(4,12,20,12)
            Symbol.Center -> { circle(12,12,7); circle(12,12,2); line(12,2,12,5); line(12,19,12,22); line(2,12,5,12); line(19,12,22,12) }
            Symbol.Fit -> { line(3,9,3,3,9,3); line(15,3,21,3,21,9); line(3,15,3,21,9,21); line(15,21,21,21,21,15) }
            Symbol.Close -> { line(5,5,19,19); line(19,5,5,19) }
            Symbol.Bridge -> { line(2,16,22,16); line(6,5,6,20); line(18,5,18,20); line(2,10,6,6,12,11,18,6,22,10) }
            Symbol.Hill -> line(2,19,9,6,14,14,17,10,22,19,2,19)
            Symbol.Save -> { line(12,3,12,16); line(7,11,12,16,17,11); line(3,16,3,21,21,21,21,16) }
            Symbol.Folder -> line(2,6,10,6,12,8,22,8,22,20,2,20,2,6)
        }
    }
}

@Composable
fun Txt(value: String, size: Int=14, tint: Color=TextColor, weight: FontWeight=FontWeight.Normal,
        modifier: Modifier=Modifier, lines: Int=Int.MAX_VALUE) {
    Text(value,modifier,color=tint,fontSize=size.sp,fontWeight=weight,maxLines=lines,fontFamily=Numerals,
        overflow=TextOverflow.Ellipsis,lineHeight=(size*1.38f).sp)
}
@Composable
fun Block(modifier: Modifier=Modifier, inner: Int=16, content: @Composable ColumnScope.()->Unit) {
    Column(modifier.fillMaxWidth().clip(Corner).background(Panel)
        .padding(inner.dp),verticalArrangement=Arrangement.spacedBy(10.dp),content=content)
}
@Composable
fun Tag(value: String,color: Color=Accent) {
    Row(Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha=0.10f))
        .padding(horizontal=10.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(6.dp).background(color,RoundedCornerShape(50)))
        Txt(value,12,color,FontWeight.Medium,lines=1)
    }
}
@Composable
fun Heading(title: String, subtitle: String?=null, end: @Composable RowScope.()->Unit = {}) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Txt(title,22,TextColor,FontWeight.Bold)
            subtitle?.let { Txt(it,12,Dim,lines=2) }
        }
        end()
    }
}
@Composable
fun PairLine(label: String,value: String,tint: Color=TextColor) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,
        verticalAlignment=Alignment.CenterVertically) {
        Txt(label,13,Dim)
        Spacer(Modifier.width(14.dp))
        Box(Modifier.weight(1f),contentAlignment=Alignment.CenterEnd) { Txt(value,14,tint,FontWeight.Medium) }
    }
}
@Composable
fun Square(symbol: Symbol,text: String,enabled: Boolean=true,active: Boolean=false,small: Boolean=false,action: ()->Unit) {
    IconButton(action,enabled=enabled,modifier=Modifier.size(if (small) 39.dp else 46.dp).clip(RoundedCornerShape(14.dp))
        .background(if (active) Accent else Panel).border(1.dp,Edge,RoundedCornerShape(14.dp))
        .semantics { contentDescription = text }) {
        Mark(symbol,if (!enabled) Edge else if (active) OnAccent else TextColor,if (small) 18 else 21)
    }
}
@Composable
fun Confirm(title: String,message: String,ok: String,close: ()->Unit,accept: ()->Unit) {
    AlertDialog(onDismissRequest=close, title={ Txt(title,20,TextColor,FontWeight.Bold) },
        text={ Txt(message,14,Dim) }, confirmButton={ TextButton(accept) { Txt(ok,15,Accent,FontWeight.Bold) } },
        dismissButton={ TextButton(close) { Txt("取消",15,Dim) } })
}

@Composable
fun PassageInfo(p: Passage, status: String, close: ()->Unit) {
    AlertDialog(onDismissRequest=close, title={ Txt(p.name ?: "名称暂无数据",20,TextColor,FontWeight.Bold) },
        text={ Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(9.dp)) {
            PairLine("设施",p.type)
            PairLine("状态",status,Amber)
            PairLine("所属线路",p.route ?: "暂无数据")
            PairLine("标注长度",p.length.lengthText())
            PairLine("首次匹配",p.enter.clock())
            PairLine("离开时间",p.leave.clock())
            PairLine("匹配置信度","${p.confidence}%")
            Txt(p.source,12,Dim)
            Txt("进出时间取采样点，信号中断时可能存在延迟。置信度反映几何匹配，名称与长度取自数据标签。",12,Dim)
        } }, confirmButton={ TextButton(close) { Text("关闭") } })
}
