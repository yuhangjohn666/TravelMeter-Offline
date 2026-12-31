package cn.travelmeter

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cn.travelmeter.core.*
import kotlin.math.*

@Composable
fun Analysis(trip: Trip?, track: List<Sample>, now: Long, history: ()->Unit, start: ()->Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Heading("数据分析",trip?.title ?: "地速、加速度与高度变化") {
            Square(Symbol.Back,"返回旅程",action=history)
        }
        if (trip==null) {
            Block {
                Mark(Symbol.Chart,Accent,30)
                Txt("尚未选择旅程",18,TextColor,FontWeight.SemiBold)
                Txt("开始记录后，这里会显示实时曲线。也可以在历史旅程中选择一条记录回看。",14,Dim)
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Button(start) { Text("去测速") }
                    OutlinedButton(history) { Text("查看历史") }
                }
            }
            return@Column
        }
        val duration = if (trip.end==null) now-trip.mono else trip.duration
        val stats=trip.stats
        Block {
            Row {
                Metric("里程 · km",(stats.meters/1000).num(2),Accent)
                Metric("最高 · km/h",stats.peak.kmh())
                Metric("最高椭球高 · m",stats.high.num(0))
            }
            HorizontalDivider(color=Edge)
            PairLine("旅程时长",duration.duration())
            PairLine("有效定位 / 总采样","${stats.valid} / ${stats.count}")
            PairLine("含标记的采样","${stats.flagged}")
        }
        Graph(track,Series.Speed,trip.mono)
        Graph(track,Series.Acceleration,trip.mono)
        Graph(track,Series.Height,trip.mono)
        Txt("加速度取连续 3 至 5 个可靠地速的变化率。断线代表缺测或定位异常，长途记录会抽样显示。手动值单独列在旅程详情和 CSV 中。",12,Dim)
    }
}

private enum class Series(val title: String,val unit: String,val tint: Color) {
    Speed("地速","km/h",Accent),
    Acceleration("加速度","m/s²",Color(0xFF7858A1)),
    Height("GNSS 椭球高","m",Sky)
}

@Composable
private fun Graph(samples: List<Sample>, series: Series,start: Long) {
    var raw by remember { mutableStateOf(false) }
    var fraction by remember(samples.size) { mutableStateOf<Float?>(null) }
    val color=series.tint
    val unit=series.unit
    val velocity=series==Series.Speed
    val accel=series==Series.Acceleration
    val digits=if (accel) 2 else 1
    val points=remember(samples,series,raw) {
        samples.map { s ->
            val r=s.reading
            val v=when {
                accel -> r.acceleration
                raw && velocity -> r.raw.speed?.times(3.6)
                raw -> r.raw.altitude
                velocity -> r.display?.times(3.6)
                else -> r.height
            }
            v?.takeIf { it.isFinite() }
        }
    }
    val min=points.filterNotNull().minOrNull()
    val max=points.filterNotNull().maxOrNull()
    val span=maxOf(1L,(samples.lastOrNull()?.reading?.raw?.mono ?: start)-start)
    val x=remember(samples,span) {
        samples.map { ((it.reading.raw.mono-start).toDouble()/span).toFloat().coerceIn(0f,1f) }
    }
    val cursor=fraction?.let { f -> x.indices.minByOrNull { abs(x[it]-f) } }
    Block {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Txt(series.title,17,TextColor,FontWeight.Bold)
                Txt(if (accel) "连续地速变化率 · m/s²" else if (velocity) "单位 km/h" else "WGS84 · m",12,Dim)
            }
            if (!accel) FilterChip(raw,{ raw=!raw },label={ Text("原始值") })
        }
        if (min==null || max==null) {
            Box(Modifier.fillMaxWidth().height(90.dp),contentAlignment=Alignment.Center) {
                Txt(if (accel) "暂无加速度记录 · 需要连续有效地速" else "暂无有效采样",13,Dim)
            }
            return@Block
        }
        val base=if (velocity) minOf(0.0,min) else min
        val range=if (accel) 2*maxOf(abs(min),abs(max),.1) else (max-base).coerceAtLeast(1.0)
        val bottom=if (accel) -range*.5 else if (max==min && !velocity) base-.5 else base
        Row(Modifier.fillMaxWidth().height(154.dp)) {
            Column(Modifier.fillMaxHeight().width(54.dp),verticalArrangement=Arrangement.SpaceBetween) {
                for (i in 0..2) Txt((bottom+range*(1-i*.5)).num(if (accel) 2 else if (range<3) 1 else 0),11,Dim)
            }
            Canvas(Modifier.weight(1f).fillMaxHeight().padding(vertical=8.dp)
                .pointerInput(Unit) { detectTapGestures { fraction=it.x/size.width } }) {
                for (row in 0..4) {
                    val py = size.height*row/4
                    drawLine(if (accel && row==2) color.copy(alpha=.45f) else Edge,Offset(0f,py),Offset(size.width,py),1.dp.toPx())
                }
                val path=Path()
                var last=false
                for (i in points.indices) {
                    val v=points[i]
                    if (v==null) { last=false; continue }
                    val px=x[i]*size.width
                    val py=size.height*(1-((v-bottom)/range).toFloat())
                    if (!last || samples[i].reading.breakBefore) {
                        path.moveTo(px,py)
                        drawCircle(color,2.dp.toPx(),Offset(px,py))
                    } else path.lineTo(px,py)
                    last=true
                }
                drawPath(path,color,style=Stroke(2.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round))
                cursor?.let {
                    val px=x[it]*size.width
                    drawLine(TextColor.copy(alpha=.5f),Offset(px,0f),Offset(px,size.height),1.dp.toPx())
                    points[it]?.let { v ->
                        drawCircle(TextColor,4.dp.toPx(),Offset(px,size.height*(1-((v-bottom)/range).toFloat())))
                    }
                }
            }
        }
        Row(Modifier.padding(start=54.dp).fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Txt("00:00:00",11,Dim)
            Txt(span.duration(),11,Dim)
        }
        if (cursor==null) Txt("最低 ${min.num(digits)}  ·  最高 ${max.num(digits)} $unit    轻点曲线读数",12,color)
        else Txt("${samples[cursor].reading.raw.time.clock()}   ${points[cursor].num(digits)} $unit",14,color)
    }
}

@Composable
fun History(history: List<Trip>,active: Trip?,saved: Trip?,detail: Detail?,choose: (Long?)->Unit,
            speed: ()->Unit,analysis: (Long?)->Unit,route: ()->Unit,
            export: (Trip,Boolean)->Unit,delete: (Long)->Unit) {
    var removing by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf<Passage?>(null) }
    info?.let { PassageInfo(it,if (it.leave==null) "离开未确认" else "已经通过") { info=null } }
    if (removing && saved!=null) Confirm("删除这次旅程？","所有原始定位、线路和设施记录都将从本机永久删除。","确认删除",
        { removing=false }) { removing=false; delete(saved.id) }
    if (saved==null) {
        LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            item {
                val hint=when {
                    active!=null -> "记录中  ·  查看实时曲线"
                    history.isNotEmpty() -> "${history.size} 次记录  ·  分析最近一次"
                    else -> "旅程保存在本机"
                }
                Heading("历史旅程",hint) {
                    FilledTonalButton({ analysis(if(active!=null) null else history.firstOrNull()?.id) }) {
                        Mark(Symbol.Chart,Accent,17)
                        Spacer(Modifier.width(6.dp))
                        Text("数据分析")
                    }
                }
            }
            if (history.isEmpty() && active==null) item {
                Block {
                    Mark(Symbol.Time,Accent,30)
                    Txt("还没有旅程",18,TextColor,FontWeight.Bold)
                    Txt("结束记录后，路线、速度和经过的设施将出现在这里。",14,Dim)
                    Button(speed) { Text("去测速") }
                }
            }
            items(history,key={ it.id }) { t ->
                Block(Modifier.clickable { choose(t.id) }) {
                    InfoLine(t.mode.glyph(),t.title,t.start.clock("yyyy-MM-dd HH:mm:ss"),Accent) { choose(t.id) }
                    HorizontalDivider(color=Edge)
                    Row {
                        Metric("里程 · km",(t.stats.meters/1000).num(2),Accent)
                        Metric("最高 · km/h",t.stats.peak.kmh())
                        Column(Modifier.weight(1.1f)) {
                            Txt("时长",12,Dim)
                            Txt(t.duration.duration(),17,TextColor,FontWeight.Medium)
                        }
                    }
                    if (t.interrupted) Txt("意外中断 · 保存至最后采样",12,Amber)
                }
            }
        }
        return
    }
    val t=saved
    val stats=t.stats
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(17.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Square(Symbol.Back,"全部旅程") { choose(null) }
                Txt(t.title,19,TextColor,FontWeight.Bold)
            }
        }
        item {
            Block {
                PairLine("开始时间",t.start.clock("yyyy-MM-dd HH:mm:ss"))
                PairLine(if (t.interrupted) "中断前最后记录" else "结束时间",t.end.clock("yyyy-MM-dd HH:mm:ss"))
                PairLine("旅程时长",t.duration.duration())
                PairLine("累计距离","${(stats.meters/1000).num(2)} km",Accent)
                PairLine("最高地速","${stats.peak.kmh()} km/h")
                PairLine("最高 / 最低椭球高","${stats.high.num()} / ${stats.low.num()} m")
                PairLine("采样点","${stats.count}")
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Button(route,Modifier.weight(1f)) { Text("全程地图") }
                    Button({ analysis(t.id) },Modifier.weight(1f)) { Text("数据分析") }
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    OutlinedButton({ export(t,false) },Modifier.weight(1f)) { Text("导出 GPX") }
                    OutlinedButton({ export(t,true) },Modifier.weight(1f)) { Text("导出 CSV") }
                }
                Txt("GPX 只含有效轨迹。CSV 包含全部采样、识别结果和手动设速记录。导出文件含敏感位置，请妥善保存。",12,Dim)
            }
        }
        if (detail!=null && detail.modes.isNotEmpty()) {
            item { Txt("交通模式",17,TextColor,FontWeight.Bold) }
            items(detail.modes) { PairLine(it.time.clock(),it.description,Accent) }
        }
        if (detail!=null && detail.notes.isNotEmpty()) {
            item { Txt("手动设速 · 仅作参考",17,TextColor,FontWeight.Bold) }
            items(detail.notes) { note ->
                PairLine(note.time.clock(),note.kmh?.let { "${it.num()} km/h" } ?: note.reason,
                    if (note.kmh!=null) Amber else Accent)
            }
        }
        item { Txt("桥梁与隧道 · ${detail?.events?.size ?: 0}",17,TextColor,FontWeight.Bold) }
        if (detail==null) item { Txt("正在读取记录…",13,Dim) }
        else {
            if (detail.events.isEmpty()) item { Txt("没有确认经过的设施",13,Dim) }
            items(detail.events) { e ->
                Block(inner=12) {
                    InfoLine(Symbol.Bridge,e.name ?: "名称暂无数据",
                        "${e.type}  ·  ${e.enter.clock()} – ${e.leave?.clock() ?: "离开未确认"}",Amber) { info=e }
                }
            }
            item { Txt("线路区段 · ${detail.segments.size}",17,TextColor,FontWeight.Bold) }
            if (detail.segments.isEmpty()) item { Txt("没有可靠的线路匹配",13,Dim) }
            items(detail.segments) { seg ->
                Column {
                    Txt("${seg.route ?: "名称暂无数据"}  ·  ${seg.category}",15)
                    Txt("${seg.start.clock()} – ${seg.end.clock()}  ·  ${seg.id}",12,Dim)
                }
            }
        }
        item { Attribution() }
        item { TextButton({ removing=true }) { Txt("删除这次旅程",14,Rose) } }
    }
}
