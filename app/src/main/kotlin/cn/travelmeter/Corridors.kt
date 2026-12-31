package cn.travelmeter

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import cn.travelmeter.core.Geo
import org.json.JSONArray

internal interface RailProjection {
    val size: IntSize
    val mpp: Double
    fun at(p:Geo): Offset
    fun slices(line:Corridor): List<RailSlice>
    fun vertices(slice:RailSlice)=slice.points
    fun vertex(p:Geo)=at(p)
}

// A compact spatial index for the overview. Adjacent slices share their seam vertex.
internal class RailSlice(val points:List<Geo>) {
    private val nw=Geo(points.maxOf { it.lat },points.minOf { it.lon })
    private val se=Geo(points.minOf { it.lat },points.maxOf { it.lon })
    fun intersects(south:Double,west:Double,north:Double,east:Double) =
        nw.lat>=south && se.lat<=north && se.lon>=west && nw.lon<=east
    fun visible(v:Viewport):Boolean {
        val a=v.at(nw)
        val b=v.at(se)
        return a.x<=v.size.width+12 && b.x>=-12 && a.y<=v.size.height+12 && b.y>=-12
    }
}

// Only follow unambiguous degree-two seams of the same corridor. Never bridge
// nearby coordinates, a junction, or an omitted segment. Keep the source ways intact.
internal fun railChains(parts:List<List<Geo>>):List<List<Geo>> {
    val ends=HashMap<Geo,MutableList<Int>>()
    for ((i,part) in parts.withIndex()) if (part.size>=2) {
        ends.getOrPut(part.first()) { ArrayList(2) }.add(i)
        ends.getOrPut(part.last()) { ArrayList(2) }.add(i)
    }
    val consumed=BooleanArray(parts.size)
    val result=ArrayList<List<Geo>>()
    fun walk(start:Int,origin:Geo) {
        var i=start
        val path=arrayListOf(origin)
        while (!consumed[i]) {
            consumed[i]=true
            val raw=parts[i]
            val part=if (raw.first()==path.last()) raw else raw.asReversed()
            path.addAll(part.subList(1,part.size))
            val adjacent=ends.getValue(path.last())
            if (adjacent.size!=2) break
            i=if (adjacent[0]==i) adjacent[1] else adjacent[0]
        }
        result.add(path)
    }
    for ((i,part) in parts.withIndex()) if (!consumed[i] && part.size>=2) {
        if (ends.getValue(part.first()).size!=2) walk(i,part.first())
        else if (ends.getValue(part.last()).size!=2) walk(i,part.last())
    }
    // Closed rings have no end nodes.
    for ((i,part) in parts.withIndex()) if (!consumed[i] && part.size>=2) walk(i,part.first())
    return result
}

class Corridor(
    val name:String, val parts:List<List<Geo>>, val stops:List<Pair<String,Geo>>, val color:Color,
    val kind:String, val note:String, val alias:String, val active:Boolean,
    val pending:Boolean=false, private val shared:List<List<Geo>> = emptyList(),
    compiled:Boolean=false
) {
    val points by lazy { (parts+shared).flatten() }
    private fun split(paths:List<List<Geo>>) = paths.flatMap { part ->
        (0 until part.lastIndex step 256).map { RailSlice(part.subList(it,minOf(it+257,part.size))) }
    }
    internal val slices = split(if(compiled) parts else railChains(parts))
    private val all by lazy { if(shared.isEmpty()) slices else slices+split(shared) }
    internal fun geometry(selected:Boolean)=if(selected) all else slices
    internal fun visible(selected:Boolean,scale:Double)=selected || ((active || pending) &&
        (kind !in smallGroups || scale<650) && (kind!="枢纽联络" || scale<400))
    internal val primary = stops.filter { StationPolicy.terminal(name,it.first,stops.size) }
    internal val major = stops.filter { it !in primary && StationPolicy.important(it.first) }
    internal val minor = stops.filterNot { it in primary || it in major }
    val search = listOf(name,alias,kind).plus(stops.map { it.first }).joinToString(" ")
}
class MapTarget(val line: Corridor,val stop: Pair<String,Geo>?=null)

private val smallGroups=setOf("香港轨道","澳门轻轨","市郊铁路")

fun corridors(app: MeterApp): List<Corridor> {
    val existing=readCorridors { name -> app.assets.open(name).bufferedReader().use { it.readText() } }
    val national=readNational(app.assets.open("national.bin"))
    val replacements=national.map { it.name }.toSet()
    return existing.filterNot { it.name in replacements }+national
}

internal fun readNational(stream:java.io.InputStream):List<Corridor> = java.io.DataInputStream(stream.buffered()).use { input ->
    fun text()=String(ByteArray(input.readUnsignedShort()).also { input.readFully(it) },Charsets.UTF_8)
    fun point():Geo {
        val lon=input.readInt()/1e7
        return Geo(input.readInt()/1e7,lon)
    }
    fun paths()=List(input.readInt()) { List(input.readInt()) { point() } }
    List(input.readInt()) {
        val title=text()
        val kind=text()
        val alias=text()
        val note=text()
        val dashed=input.readInt()!=0
        val stops=List(input.readInt()) { text() to point() }
        val color=when(kind) {
            "高速铁路" -> Color(0xFF476CC4)
            "城际铁路" -> Sky
            "待开通" -> Amber
            "枢纽联络" -> Dim
            in smallGroups -> Color(0xFF008759)
            else -> Accent
        }
        val commonNames=title.replace("高速铁路","高铁").replace("高速线","高铁")
            .replace("客运专线","高铁").replace("客专线","高铁")
        Corridor(title,paths(),stops,color,kind,note,"$alias $commonNames",!dashed,dashed,paths(),true)
    }.also { check(input.read()==-1) }
}

internal fun readCorridors(asset:(String)->String):List<Corridor> {
    fun path(points:JSONArray)=List(points.length()) {
        val p=points.getJSONArray(it)
        Geo(p.getDouble(1),p.getDouble(0))
    }
    fun read(rows:JSONArray)=List(rows.length()) { i ->
        val row=rows.getJSONObject(i)
        val parts=row.optJSONArray("parts")
        val stops=row.getJSONArray("stops")
        val kind=row.optString("group",if(i==0) "普速铁路" else "高速铁路")
        val color=when(kind) {
            "高速铁路" -> Color(0xFF476CC4)
            "城际铁路" -> Sky
            "市郊铁路","市域快线" -> Color(0xFF008759)
            "枢纽联络","货运铁路" -> Dim
            "试验铁路","试运行" -> Amber
            else -> Accent
        }
        Corridor(row.getString("title"),
            if(parts==null) listOf(path(row.getJSONArray("points")))
            else List(parts.length()) { path(parts.getJSONArray(it)) },
            List(stops.length()) {
                val p=stops.getJSONArray(it)
                p.getString(0) to Geo(p.getDouble(2),p.getDouble(1))
            },color,kind,row.optString("note",if(i==0) "北京西至深圳，含香港红磡衔接段。" else "北京西至广州南，含京西联络线。"),
            row.optString("alias",if(i==0) "京九铁路" else "京广高速线"),row.optBoolean("active",true),kind=="试运行")
    }
    val original=read(JSONArray(asset("overview.json")))
    fun pack(name:String)=read(org.json.JSONObject(asset(name)).getJSONArray("lines"))
    return original+pack("capital.json")+pack("west.json")
}

@Composable
fun CorridorChooser(lines: List<Corridor>,close: ()->Unit,show: (MapTarget)->Unit) {
    var selected by remember { mutableStateOf<Corridor?>(null) }
    var query by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("全部") }
    val line=selected
    val results=remember(query,kind,lines) {
        lines.filter { (kind=="全部" || kind==it.kind) && it.search.contains(query.trim(),ignoreCase=true) }
    }
    val scroll=rememberLazyListState()
    LaunchedEffect(query,kind) { scroll.scrollToItem(0) }
    AlertDialog(onDismissRequest={ if (line!=null) selected=null else close() },
        title={ Txt(line?.name ?: "离线铁路",20,TextColor,FontWeight.Bold) },
        text={
            Column(if(line==null) Modifier.fillMaxWidth() else Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement=Arrangement.spacedBy(6.dp)) {
                if(line==null) {
                    OutlinedTextField(query,{ query=it },singleLine=true,
                        placeholder={ Text("搜索线路、别名或车站") },modifier=Modifier.fillMaxWidth())
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        for (k in (listOf("全部","待开通","高速铁路","城际铁路","市郊铁路","香港轨道","澳门轻轨")+lines.map { it.kind }).distinct())
                            FilterChip(kind==k,{ kind=k },label={ Text(k) })
                    }
                    Txt(if(results.isEmpty()) "没有符合条件的线路" else "${results.size} 条结果 · 选择线路查看轨道和站点",12,Dim)
                    LazyColumn(Modifier.fillMaxWidth().weight(1f,fill=false),state=scroll) {
                    items(results) { l -> Row(Modifier.fillMaxWidth().clickable { selected=l }.heightIn(min=46.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        Mark(Symbol.Train,l.color,17)
                        Txt(l.name,14,modifier=Modifier.weight(1f),lines=2)
                        Txt(if(l.pending) "┄ 待开通" else l.kind,11,l.color)
                        Mark(Symbol.Arrow,Dim,14)
                    } } }
                } else {
                    Txt(line.kind,13,line.color,FontWeight.SemiBold)
                    Txt(line.note,14,TextColor)
                    Txt("图示按已收录轨道绘制。车站供定位，具体停靠以当日公告为准。",12,Dim)
                    for(stop in line.stops) Row(Modifier.fillMaxWidth().clickable { show(MapTarget(line,stop)) }
                        .heightIn(min=45.dp),verticalAlignment=Alignment.CenterVertically) {
                        Mark(Symbol.Pin,line.color,17)
                        Spacer(Modifier.width(10.dp))
                        Txt(stop.first,15,modifier=Modifier.weight(1f))
                        Mark(Symbol.Arrow,Dim,16)
                    }
                }
            }
        },confirmButton={ if(line!=null) Button({ show(MapTarget(line)) }) { Text("查看线路") } },
        dismissButton={ TextButton({ if(line==null) close() else selected=null }) {
            Text(if(line==null) "关闭" else "返回列表")
        } })
}

internal fun DrawScope.drawAtlas(data:MapData,v:RailProjection,d:Float,labels:MapLabels,track:()->Unit,
                                drawGeometry:Boolean=true) {
    val target=data.target?.line
    val lines=data.atlas.filter { it.visible(it===target,v.mpp*d) }.sortedBy { it===target }
    for (line in lines) {
        val highlight=target==null || line===target
        val c=if (highlight) line.color else line.color.copy(alpha=.22f)
        val span=if (highlight) labels.rail(line.name,line.color,line===target) else null
        if (!drawGeometry && span==null) continue
        val path=if (drawGeometry) Path() else null
        for (slice in v.slices(line)) {
            val pts=v.vertices(slice)
            var last=v.vertex(pts.first())
            path?.moveTo(last.x,last.y)
            for (i in 1..pts.lastIndex) {
                val p=v.vertex(pts[i])
                if (i!=pts.lastIndex && (p-last).getDistanceSquared()<d*d*.45f) continue
                span?.segment(last.x,last.y,p.x,p.y)
                path?.lineTo(p.x,p.y)
                last=p
            }
        }
        if (path==null || path.isEmpty) continue
        val dash=if(line.pending) PathEffect.dashPathEffect(floatArrayOf(7*d,6*d)) else null
        drawPath(path,Color.White,style=Stroke(5*d,cap=StrokeCap.Round,pathEffect=dash))
        drawPath(path,c,style=Stroke((if (highlight) 3f else 1.8f)*d,cap=StrokeCap.Round,join=StrokeJoin.Round,pathEffect=dash))
    }

    track()
    val visible=mutableListOf<Pair<String,Offset>>()
    fun stations(line:Corridor, stops:List<Pair<String,Geo>>,minor:Boolean=false) {
        for ((name,geo) in stops) {
            val p=v.at(geo)
            if (p.x !in 0f..size.width || p.y !in 0f..size.height) continue
            if (!labels.station(p)) {
                if (!minor && line===target && (name to geo) in line.primary)
                    visible.add(name to p)
                continue
            }
            drawCircle(line.color,(if(minor) 3.2f else 4.2f)*d,p)
            drawCircle(Color.White,(if(minor) 1.7f else 2.3f)*d,p)
            visible.add(name to p)
        }
    }
    val relevant=if (target!=null) listOf(target) else lines
    data.target?.stop?.let { stations(data.target.line,listOf(it)) }
    for (line in relevant) stations(line,line.primary)
    for (line in relevant) stations(line,line.major)
    labels.railNames(drawContext.canvas.nativeCanvas)
    if (StationPolicy.showMinor(v.mpp*d)) for (line in relevant) stations(line,line.minor,true)
    for ((name,p) in visible) labels.point(drawContext.canvas.nativeCanvas,name,p,priority=target!=null)
}
