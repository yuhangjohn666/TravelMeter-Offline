package cn.travelmeter

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import cn.travelmeter.core.*
import kotlinx.coroutines.*
import kotlin.math.*

const val OSM_URL = "https://www.openstreetmap.org/copyright/zh-CN"
@Composable
fun Attribution(short: Boolean=false, size: Int=11) {
    val ctx=LocalContext.current
    val link=Modifier.clickable {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(OSM_URL))) }
            .onFailure { (ctx.applicationContext as MeterApp).message(OSM_URL) }
    }.padding(vertical=3.dp)
    if (short) MapCaption("© OpenStreetMap contributors",size,link)
    else Txt("© OpenStreetMap contributors · ODbL 1.0",size,Dim,modifier=link)
}

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
@Composable
private fun MapCaption(text: String, size: Int, modifier: Modifier=Modifier) {
    val density=LocalDensity.current
    val style = androidx.compose.ui.text.TextStyle(fontFamily=Numerals,fontWeight=FontWeight.Medium,
        fontSize=with(density) { size.dp.toSp() }, color=Color(0xFF2C454C))
    Box(modifier) {
        // Stroke the glyphs only. Map detail stays visible around the attribution.
        Text(text,Modifier.clearAndSetSemantics {},color=Color.White,
            style=style.copy(drawStyle=Stroke(width=2.4f*density.density,join=StrokeJoin.Round)),
            maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Text(text,style=style,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

fun wayColor(w: Way) = when {
    w.structure==Structure.BRIDGE -> Amber
    w.structure==Structure.TUNNEL -> Color(0xFF7652A3)
    w.mode==Mode.TRAIN -> Sky
    w.mode==Mode.CAR -> Color(0xFF546779)
    else -> TextColor
}

data class MapData(
    val app: MeterApp, val pack: Pack?, val current: Geo?, val recent: Geo?,
    val track: List<List<Geo>>, val reviewing: Boolean, val routeId: String?,
    val locate: ()->Unit = {},
    val atlas: List<Corridor> = emptyList(), val target: MapTarget? = null,
    val overlay: SpeedOverlay? = null, val heading: Double? = null, val uncertain: Boolean = false,
    val flight: Boolean, val open: (Way)->Unit
) {
    val anchor get() = current ?: recent ?: track.lastOrNull()?.lastOrNull()
    // Initial overview only. Never treat the fallback camera centre as a fix.
    val focus get() = anchor ?: target?.line?.points?.firstOrNull() ?: Geo(35.0,105.0)
    val hasTrack get() = track.isNotEmpty()
}
fun trackParts(track: List<Sample>): List<List<Geo>> {
    val parts = mutableListOf<MutableList<Geo>>()
    var split = true
    for (s in track) {
        val r=s.reading
        if (!r.accepted) { split=true; continue }
        if (split || r.breakBefore) parts.add(mutableListOf())
        parts.last().add(r.raw.pos)
        split=false
    }
    return parts
}

@Composable
fun MapPage(app: MeterApp,s: ScreenState,saved: Trip?,track: List<Sample>,events: List<Passage>,now: Long,
            locate: ()->Unit,importFile: ()->Unit,overlay: SpeedOverlay?=null,collapse: ()->Unit) {
    var manage by remember { mutableStateOf(false) }
    var choose by remember { mutableStateOf(false) }
    var target by remember(saved?.id) { mutableStateOf<MapTarget?>(null) }
    var atlas by remember(app) { mutableStateOf(emptyList<Corridor>()) }
    LaunchedEffect(app) {
        atlas=withContext(Dispatchers.IO) { app.atlas }
    }
    if (choose) CorridorChooser(atlas,{ choose=false }) { target=it; choose=false }
    var way by remember { mutableStateOf<Way?>(null) }
    val pack=s.pack
    val position = s.position(now)?.takeIf { saved==null }
    val recent = position?.fix?.pos
    val live=recent?.takeUnless { position.cached }
    val path=remember(track) { trackParts(track) }
    val full=overlay==null
    val currentSpeed=s.manual?.kmh ?: position?.display?.times(3.6)
    val reading=position?.measurement
    val frame=s.matched(now)?.takeIf { live!=null }
    val sample=frame?.sample
    val center = recent ?: path.lastOrNull()?.lastOrNull()
    val nearby=frame?.nearby?.firstOrNull { it.way.mode==null && it.way.name!=null }
    if (manage) {
        AlertDialog(onDismissRequest={ manage=false },title={ Txt("离线地理数据",20,TextColor,FontWeight.Bold) },
            text={
                Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(11.dp)) {
                    Txt("内置铁路 · ${atlas.size} 个线路条目",14,Accent)
                    Txt("补充包 · ${pack?.title ?: "未载入"}  ·  ${pack?.count ?: 0} 条要素",13)
                    Txt("点「线路」搜索内地国铁、城际、市郊及港澳客运轨道。橙色虚线为待开通项目，仅供浏览。共线段无法确定车次。",14)
                    Txt("客运核对 · Jeremy Gao (wensimehrp) 中国铁路 GTFS · 2026-12-29 · CC BY 4.0，已筛选和关联轨道。点击查看来源。",12,Dim,
                        modifier=Modifier.clickable { runCatching { app.startActivity(Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://github.com/wensimehrp/chinese-railway-gtfs")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } })
                    Txt("导入 GeoJSON 或 GeoJSONL 只替换补充包，保留内置铁路和旅程记录。定位测速无需线路覆盖。",13,Dim)
                    if (s.trip!=null) Txt("请先结束旅程再切换数据包。",13,Amber)
                    Txt("当前使用离线矢量图。",13,Dim)
                    Attribution()
                    TextButton({ manage=false; app.loadPack(null) },enabled=s.trip==null && s.progress==null) { Text("恢复北京样例") }
                }
            },confirmButton={ Button({ manage=false; importFile() },enabled=s.trip==null && s.progress==null) { Text("导入文件") } },
            dismissButton={ TextButton({ manage=false }) { Text("关闭") } })
    }
    way?.let { w ->
        val p=if (saved==null) frame?.encounter?.current?.takeIf { it.wayId==w.id }
              else events.lastOrNull { it.wayId==w.id && it.source==w.source }
        AlertDialog(onDismissRequest={ way=null },title={ Txt(w.title,19,TextColor,FontWeight.Bold) },
            text={ Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                PairLine("类别",w.label,wayColor(w))
                if (w.mode!=null) PairLine("线路",w.route)
                if (w.lines.isNotEmpty()) {
                    PairLine("收录线路",w.lines.joinToString(" / "))
                    if(w.services.isNotEmpty()) Txt("经由此轨道的线路仅供参考，无法据此确定乘坐的列车。",12,Dim)
                }
                if (w.structure!=null) PairLine("标注长度",w.lengthM.lengthText())
                if (p!=null) {
                    PairLine(if (saved==null) "当前状态" else "历史匹配",if (saved!=null && p.leave==null) "离开未确认" else p.status,Amber)
                    PairLine("进入 / 离开","${p.enter.clock()} / ${p.leave.clock()}")
                    PairLine("匹配置信度","${p.confidence}%")
                } else if (w.structure!=null) Txt("地图标记仅表示设施位置，无法确认正在经过。",12,Dim)
                PairLine("要素编号",w.id)
                Txt(w.source,12,Dim)
                if (w.source.contains("OpenStreetMap")) Attribution()
            } },confirmButton={ TextButton({ way=null }) { Text("关闭") } })
    }
    val info = when {
        target!=null -> "${target!!.line.name}  ·  ${target!!.stop?.first ?: target!!.line.kind}  ·  点准星返回实时"
        saved!=null -> "全程回看 · ${(saved.stats.meters/1000).num(2)} km"
        !s.permission && !s.approximate -> "点准星并允许精确位置，即可在任何地区测速"
        !s.provider -> "点准星开启系统定位"
        center==null -> "等待手机返回坐标 · 请靠窗或移至开阔处"
        recent==null -> "信号中断 · 保留上次轨迹"
        else -> position.coordinates()
    }
    Column(Modifier.fillMaxSize().then(if (full) Modifier.padding(horizontal=12.dp,vertical=6.dp) else Modifier),
        verticalArrangement=Arrangement.spacedBy(if (full) 6.dp else 0.dp)) {
        if (full) Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Square(Symbol.Back,if(saved==null) "收起地图" else "返回旅程",action=collapse)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Txt(if (saved!=null) "全程地图" else "${currentSpeed.num()} km/h",17,
                    if(s.manual!=null && saved==null) Amber else TextColor, FontWeight.Bold,lines=1)
                Txt(when {
                    saved!=null -> saved.title
                    s.manual!=null -> "手动参考"
                    else -> s.status(now)
                },11,Dim,lines=1)
            }
            FilledTonalButton({ choose=true },enabled=atlas.isNotEmpty(),contentPadding=PaddingValues(10.dp)) {
                Mark(Symbol.Train,Accent,17); Spacer(Modifier.width(4.dp)); Text("线路")
            }
            TextButton({ manage=true },contentPadding=PaddingValues(6.dp)) { Text("数据包") }
        }
        Box(Modifier.fillMaxWidth().weight(1f).clipToBounds().then(
            if (full) Modifier.clip(Corner).background(Panel).border(1.dp,Edge,Corner) else Modifier)) {
            key(saved?.id) {
                val data=MapData(app,pack,live,recent,path,saved!=null,sample?.routeId,{
                    target=null
                    locate()
                },atlas,target,overlay,reading?.heading?.takeIf { (reading.speed ?: 0.0)>1.0 },reading==null,
                    flight=saved==null && s.mode==Mode.PLANE) { way=it }
                MapBackend(data)
            }
            if (overlay!=null) {
                val l=overlay.layout
                Box(Modifier.fillMaxSize().padding(overlay.controls)) {
                    Box(Modifier.align(Alignment.BottomEnd).padding(start=109.dp,end=10.dp,bottom=2.dp)) {
                        Attribution(short=true,size=if(l.width<285) 9 else 10)
                    }
                    val side=l.sideInfo
                    val margin=if (side) l.dockBottom else l.dockBottom+l.dockHeight+6f
                    val room=l.infoRoom
                    Column(Modifier.align(if(side) Alignment.BottomStart else Alignment.BottomCenter)
                        .padding(start=12.dp,end=12.dp,bottom=margin.dp).widthIn(max=room.coerceAtLeast(1f).dp),
                        horizontalAlignment=if (side) Alignment.Start else Alignment.CenterHorizontally,
                        verticalArrangement=Arrangement.spacedBy(3.dp)) {
                        PassageBadge(s,now)
                        val route=target?.line?.let { "浏览 · ${it.name}" }
                            ?: sample?.route?.substringBefore(" · 可经由")
                        val stats=s.trip?.let { "${(it.stats.meters/1000).num(2)} km   ${(now-it.mono).duration()}" }
                        if (side && room<230f) {
                            if (route!=null) MapCaption(route,12)
                            if (stats!=null) MapCaption(stats,12)
                        } else if (route!=null || stats!=null) {
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                if (route!=null) MapCaption(route,12,Modifier.weight(1f,fill=false))
                                if (stats!=null) MapCaption(stats,12)
                            }
                        }
                    }
                }
            }
        }
        if (full) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceAround) {
                listOf("轨迹" to Accent,"铁路" to Sky,"道路" to Dim,"桥梁" to Amber,"隧道" to Color(0xFF7652A3)).forEach { (key,c) ->
                    Txt("● $key",11,c)
                }
                Txt("┄ 待开通",11,Amber)
            }
            Txt(info,12,TextColor,lines=2)
            if (target==null && sample?.route!=null && sample.route!!.contains("可经由"))
                Txt(sample.route!!,12,Accent,lines=2)
            if(target==null && nearby!=null) Txt("附近 · ${nearby.way.title}  ${nearby.distance.num(0)} m",12,Dim,lines=1)
            Attribution()
        }
    }
}

@Composable
internal fun BoxScope.MapButtons(overlay: SpeedOverlay, active: Boolean, locate: () -> Unit) {
    val l=overlay.layout
    Box(Modifier.align(Alignment.BottomEnd).padding(overlay.controls)
        .padding(end=l.dockInset.dp,bottom=l.dockBottom.dp)) {
        overlay.dock(active,locate)
    }
}

@Composable
fun localWays(data: MapData,center: Geo): List<Way> {
    if (data.pack==null) return emptyList()
    var items by remember(data.pack) { mutableStateOf(emptyList<Way>()) }
    LaunchedEffect(data.pack,(center.lat*250).roundToInt(),(center.lon*250).roundToInt()) {
        delay(130)
        items=withContext(data.app.worker) {
            runCatching {
                data.app.store.near(center,2100.0).map { project(center,it) }.filter { it.distance<2200 }
                    .sortedBy { it.distance }.take(1200).map { it.way }
            }.getOrElse {
                data.app.message("无法加载附近图层，定位与测速仍可用")
                emptyList()
            }
        }
    }
    return items
}

private const val METERS = 111195.08
private fun deltaLon(lon: Double) = ((lon+540)%360)-180
private fun wrap(lon: Double) = ((lon%360)+540)%360-180
internal class Viewport(val center: Geo,override val mpp: Double,override val size: IntSize,val originY: Double=.5,val originX: Double=.5,private val target:Corridor?=null):RailProjection {
    override fun slices(line:Corridor)=line.geometry(line===target).filter { it.visible(this) }
    val origin = Offset((size.width*originX).toFloat(),(size.height*originY).toFloat())
    val sx = METERS*cos(Math.toRadians(center.lat)).coerceAtLeast(.01)
    override fun at(p: Geo)=Offset((size.width*originX+deltaLon(p.lon-center.lon)*sx/mpp).toFloat(),
        (size.height*originY+(center.lat-p.lat)*METERS/mpp).toFloat())
    fun move(pan: Offset) = Geo((center.lat+pan.y*mpp/METERS).coerceIn(-89.99,89.99),wrap(center.lon-pan.x*mpp/sx))
}

@Composable
fun LocalMap(data: MapData) {
    val density = LocalDensity.current.density
    val overlay=data.overlay
    if (data.anchor==null && data.target==null) {
        Box(Modifier.fillMaxSize()) {
            Canvas(Modifier.fillMaxSize()) { mapBackground() }
            if (overlay==null) Box(Modifier.align(Alignment.Center)) {
                Square(Symbol.Center,"跟随当前位置",active=true,action=data.locate)
            } else MapButtons(overlay,true,data.locate)
        }
        return
    }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var center by remember { mutableStateOf(data.focus) }
    val flightZoom=remember { FlightZoom(data.flight) }
    var mpp by remember { mutableDoubleStateOf(FlightZoom.metersPerDp(FlightZoom.initial(data.flight))/density) }
    LaunchedEffect(data.flight) {
        flightZoom.switch(data.flight,FlightZoom.level(mpp*density),data.reviewing || data.target!=null)?.let {
            mpp=FlightZoom.metersPerDp(it)/density
        }
    }
    var follow by remember { mutableStateOf(!data.reviewing && data.target==null) }
    val projection=Viewport(center,mpp,size,overlay?.center?.toDouble() ?: .5,overlay?.centerX?.toDouble() ?: .5,data.target?.line)
    val overview=data.atlas.isNotEmpty() && (mpp*density>14 ||
        (data.target!=null && mpp*max(size.width,size.height)>3700))
    val items=if (overview) emptyList() else localWays(data,center)
    fun zoom(scale: Float) { mpp=(mpp/scale).coerceIn(.15/density,120000.0/density) }
    fun zoomIn() {
        // A corridor's bounding-box center can lie far from the actual track. Keep the
        // visible section in frame on +, without snapping back after a user pans away.
        val target=data.target
        if (overview && target!=null && target.stop==null && size.width>0 && size.height>0) {
            val near=target.line.points.minByOrNull { p ->
                val delta=projection.at(p)-projection.origin
                max(abs(delta.x)/size.width,abs(delta.y)/size.height)
            }
            if (near!=null) {
                val delta=projection.at(near)-projection.origin
                val edge=max(abs(delta.x)/size.width,abs(delta.y)/size.height)
                if (edge in 0.19f..0.5f) center=near
            }
        }
        zoom(1.65f)
    }
    fun locate() {
        follow=true
        if (data.current==null || data.target!=null) data.locate()
        (data.current ?: data.recent)?.let { center=it }
        mpp=FlightZoom.metersPerDp(FlightZoom.initial(data.flight))/density
    }
    fun fit(pts: List<Geo> = data.track.flatten()) {
        if (pts.isEmpty() || size.width==0 || size.height==0) return
        follow=false
        val ref=pts.first().lon
        val west=pts.minOf { deltaLon(it.lon-ref) }
        val east=pts.maxOf { deltaLon(it.lon-ref) }
        val north=pts.maxOf { it.lat }
        val south=pts.minOf { it.lat }
        center=Geo((north+south)/2,wrap(ref+(west+east)/2))
        val w=(east-west)*METERS*cos(Math.toRadians(center.lat))
        val h=(north-south)*METERS
        val inset=if (data.target!=null) minOf(50*density,size.width*.15f) else 0f
        mpp=max(1.8/density,max(w/(size.width-inset),h/size.height)*1.48)
        if(inset>0) center=Viewport(center,mpp,size).move(Offset(-inset/2,0f))
    }
    LaunchedEffect(follow,data.focus) { if (follow) center=data.focus }
    LaunchedEffect(size,data.hasTrack && data.reviewing,data.target) {
        val target=data.target
        if (target!=null) {
            follow=false
            if (target.stop==null) fit(target.line.points)
            else { center=target.stop.second; mpp=4.2/density }
        } else if (data.reviewing && data.hasTrack) fit()
    }
    val selectedStop=data.target?.stop
    val showMinor=StationPolicy.showMinor(mpp*density)
    val terminals=remember(data.atlas) {
        data.atlas.asSequence().filter { it.active }.flatMap { it.primary.asSequence() }
            .map { StationPolicy.key(it.first) }.toSet()
    }
    val pinItems=remember(items,terminals,selectedStop,showMinor) {
        items.filter { w ->
            when {
                w.category!="铁路车站" -> w.structure!=null || w.mode==null
                showMinor || selectedStop!=null && w.name==selectedStop.first -> true
                else -> w.name?.let { StationPolicy.important(it) || StationPolicy.key(it) in terminals }==true
            }
        }.sortedBy { if (it.mode==null) 0 else 1 }
    }
    val pins=remember(pinItems,center,mpp,size,overlay?.center,overlay?.centerX) {
        // Cull off-screen pins and keep dense chains of bridges from turning into a dotted line.
        val cells=HashSet<Long>()
        pinItems.filter {
            val p=projection.at(it.anchor)
            val step=14*density
            val cell=(floor(p.x/step).toLong() shl 32) or (floor(p.y/step).toLong() and 0xffffffffL)
            p.x in 0f..size.width.toFloat() && p.y in 0f..size.height.toFloat() && cells.add(cell)
        }
    }
    val currentView by rememberUpdatedState(projection)
    val currentPins by rememberUpdatedState(pins)
    val currentItems by rememberUpdatedState(items)
    val currentData by rememberUpdatedState(data)
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFFECF5FF),Color(0xFFD8EAF9))))) {
        Canvas(Modifier.fillMaxSize().onSizeChanged { size=it }
            .pointerInput(size,overlay?.center,overlay?.centerX) {
                detectTransformGestures { centroid,pan,scale,_ ->
                    follow=false
                    val v=currentView
                    val before=mpp
                    zoom(scale)
                    // Keep the location under the fingers fixed, including when the HUD shifts the origin.
                    val offset=(centroid-v.origin)*((before-mpp)/mpp).toFloat()
                    center=Viewport(center,mpp,size).move(pan-offset)
                }
            }.pointerInput(Unit) {
                detectTapGestures(onDoubleTap={ tap ->
                    val v=currentView
                    follow=false
                    zoom(2f)
                    center=v.move((v.origin-tap)*(1-mpp/v.mpp).toFloat())
                }) { tap ->
                    val v=currentView
                    val pin = currentPins.minByOrNull { (v.at(it.anchor)-tap).getDistance() }
                    if (pin!=null && (v.at(pin.anchor)-tap).getDistance()<20*density) currentData.open(pin)
                    else {
                        val loc=v.move(v.origin-tap)
                        val near=currentItems.asSequence().filter { it.mode!=null }.map { project(loc,it) }.minByOrNull { it.distance }
                        if (near!=null && near.distance < 10*density*v.mpp) currentData.open(near.way)
                    }
                }
            }) {
            if (overlay!=null) mapBackground()
            if (!overview && items.isEmpty()) {
                val meters=10.0.pow(floor(log10(180*mpp*density)))
                val grid=(meters/mpp).toFloat()
                val dx=(projection.origin.x-(center.lon*projection.sx % meters)/mpp).toFloat() % grid
                val dy=(projection.origin.y+(center.lat*METERS % meters)/mpp).toFloat() % grid
                val ink=Color(0x22527896)
                for (i in 0..(this.size.width/grid).toInt()+1)
                    drawLine(ink,Offset(dx+grid*i,0f),Offset(dx+grid*i,this.size.height),.6f*density)
                for (i in 0..(this.size.height/grid).toInt()+1)
                    drawLine(ink,Offset(0f,dy+grid*i),Offset(this.size.width,dy+grid*i),.6f*density)
            }
            val labels=MapLabels(data,projection,density,layoutDirection)
            fun line(points: List<Geo>,c: Color,w: Float,span:RailSpan?=null) {
                if (points.isEmpty()) return
                if (points.size==1) { drawCircle(c,w,projection.at(points[0])); return }
                val path=Path()
                var previous=Offset.Zero
                points.forEachIndexed { i,p ->
                    val a=projection.at(p)
                    if (i==0) path.moveTo(a.x,a.y) else {
                        span?.segment(previous.x,previous.y,a.x,a.y)
                        path.lineTo(a.x,a.y)
                    }
                    previous=a
                }
                drawPath(path,c,style=Stroke(w,cap=StrokeCap.Round,join=StrokeJoin.Round))
            }
            fun track() = data.track.forEach { line(it,CanvasColor,6*density); line(it,Accent,3.3f*density) }
            if (overview) drawAtlas(data,projection,density,labels,::track)
            val selectedName=data.target?.line?.name
            val ordered=if(selectedName==null) items.asReversed()
                else items.asReversed().sortedBy { selectedName in it.lines }
            for (w in ordered) {
                if (w.mode==null) continue
                val active=data.target?.let { it.line.name in w.lines } ?: (data.routeId==w.id)
                if (w.mode==Mode.CAR && !active && w.structure==null) {
                    line(w.points,Color(0xFFD0DCDF),5*density)
                    line(w.points,Color.White,3.8f*density)
                    continue
                }
                if (active) line(w.points,Color.White,7*density)
                val color=when {
                    active -> data.target?.line?.color ?: Color(0xFF51BDAA)
                    overlay!=null && w.mode==Mode.TRAIN && w.structure==null -> Color(0xFF98B3BE)
                    else -> wayColor(w).copy(alpha=.72f)
                }
                val span=if(w.mode==Mode.TRAIN) {
                    val name=if (active && selectedName!=null) selectedName else w.name ?: w.lines.singleOrNull()
                    labels.rail(name,if (active) data.target?.line?.color ?: Accent else Sky,active)
                } else null
                line(w.points,color,(if (active) 4.5f else if (w.structure!=null) 3f else if (w.mode==Mode.TRAIN) 2f else 1.4f)*density,span)
            }
            if (!overview) for (pending in data.atlas) if (pending.pending) {
                for (slice in projection.slices(pending)) {
                    val path=Path()
                    val span=labels.rail(pending.name,Amber,pending===data.target?.line)
                    var prev=projection.at(slice.points.first())
                    path.moveTo(prev.x,prev.y)
                    for (i in 1..slice.points.lastIndex) {
                        val p=projection.at(slice.points[i])
                        span?.segment(prev.x,prev.y,p.x,p.y)
                        path.lineTo(p.x,p.y)
                        prev=p
                    }
                    drawPath(path,Amber,style=Stroke(3*density,cap=StrokeCap.Round,
                        pathEffect=PathEffect.dashPathEffect(floatArrayOf(7*density,6*density))))
                }
            }
            if (!overview) data.target?.line?.let { selected ->
                if (!selected.active && !selected.pending) for (part in selected.parts)
                    line(part,selected.color,3.2f*density,labels.rail(selected.name,selected.color,true))
            }
            if (!overview && selectedStop!=null) {
                val p=projection.at(selectedStop.second)
                if (labels.station(p)) {
                    drawCircle(data.target.line.color,5*density,p)
                    drawCircle(Color.White,2.5f*density,p)
                }
            }
            if (mpp*density<15) for (pin in pins) {
                val a=projection.at(pin.anchor)
                if (pin.category=="铁路车站" && !labels.station(a)) continue
                drawCircle(CanvasColor,5*density,a)
                drawCircle(wayColor(pin),3.5f*density,a)
            }
            if (!overview) {
                track()
                val canvas=drawContext.canvas.nativeCanvas
                labels.railNames(canvas)
                selectedStop?.let { labels.point(canvas,it.first,projection.at(it.second),priority=true) }
                for (pin in pins) {
                    val name=if (pin.structure!=null) pin.structureName else pin.name
                    labels.point(canvas,name,projection.at(pin.anchor))
                }
                for (road in items) if (road.mode==Mode.CAR)
                    labels.point(canvas,road.name,projection.at(road.anchor),Dim)
            }
            (data.current ?: data.recent)?.let { locationMarker(projection.at(it),data) }
        }
        if (overlay!=null) {
            MapButtons(overlay,follow || data.current==null,::locate)
            return@Box
        }
        Row(Modifier.align(Alignment.TopStart).padding(11.dp).background(CanvasColor.copy(alpha=.88f),Corner)
            .padding(horizontal=11.dp,vertical=6.dp)) {
            Txt("离线矢量图  ·  北 ↑",11,Dim)
        }
        Column(Modifier.align(Alignment.CenterEnd).padding(end=9.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Square(Symbol.Plus,"放大",action=::zoomIn)
            Square(Symbol.Minus,"缩小") { zoom(1/1.65f) }
            Square(Symbol.Center,"跟随当前位置",active=follow || data.current==null,action=::locate)
            Square(Symbol.Fit,"查看全程",data.hasTrack) { fit() }
        }
        val limit=mpp*density*88
        val power=10.0.pow(floor(log10(limit)))
        val scale=listOf(5.0,2.0,1.0).first { it*power<=limit }*power
        Column(Modifier.align(Alignment.BottomStart).padding(11.dp).background(CanvasColor.copy(alpha=.82f),RoundedCornerShape(9.dp))
            .padding(8.dp)) {
            Txt(if (scale>=1000) "${(scale/1000).num(0)} km" else "${scale.num(0)} m",10)
            Box(Modifier.width((scale/mpp/density).dp).height(2.dp).background(TextColor))
        }
        if (!overview && items.isEmpty() && data.current!=null && !data.hasTrack)
            Txt("已定位 · 此处无离线图层",12,Dim,modifier=Modifier.align(Alignment.BottomEnd).padding(12.dp))
    }
}
