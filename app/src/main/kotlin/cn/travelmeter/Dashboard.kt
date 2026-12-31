package cn.travelmeter

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import cn.travelmeter.core.*
import kotlin.math.*

fun ScreenState.position(now: Long) =
    if ((permission || approximate) && provider) positions.best(now) else null

fun ScreenState.fresh(now: Long) = position(now)?.cached == false

// A result from a previous mode, provider, or old map query cannot label a new position.
fun ScreenState.matched(now: Long): Frame? {
    val f = position(now)?.measurement?.raw ?: return null
    return frame?.takeIf {
        val r = it.sample.reading
        r.accepted && f.origin == r.raw.origin && f.mono-r.raw.mono in 0..2000
    }
}

fun ScreenState.status(now: Long): String {
    val p = position(now)
    val r = p?.measurement
    return when {
        !permission && !approximate -> "点击开启定位"
        !provider -> "点击打开定位"
        sources.isEmpty() -> "定位不可用"
        p?.cached == true -> if(approximate) "上次大致位置" else "上次位置"
        approximate -> "大致位置"
        p == null -> visibleSatellites?.let { "搜星 ${used ?: 0}/$it" } ?: "等待定位"
        p.fix.mock -> when {
            r!=null && "位移估速" in r.flags -> "模拟 · 位移估速"
            p.fix.origin==Origin.NETWORK -> "模拟 · 网络定位"
            else -> "模拟定位"
        }
        p.fix.origin == Origin.NETWORK -> "网络定位"
        r == null && p.display != null -> "仅地速 · GNSS"
        r == null -> "位置精度低"
        "位移估速" in r.flags -> "位移估速"
        else -> "${p.fix.origin.title}  ±${p.fix.accuracy.num(0)} m"
    }
}

@Composable
fun Dashboard(app: MeterApp, s: ScreenState, now: Long, toggle: ()->Unit, locate: ()->Unit,
              follow: ()->Unit,importFile: ()->Unit,track: List<Sample>,expanded: Boolean,insets: PaddingValues,
              history: ()->Unit,rotate: ()->Unit,expand: (Boolean)->Unit) {
    var editing by rememberSaveable(s.mode) { mutableStateOf(false) }
    var details by rememberSaveable { mutableStateOf(false) }
    val reading=s.position(now)?.measurement
    if (editing) SpeedEditor(s, now, { editing=false }) { kmh,auto ->
        app.setSpeed(kmh,auto)
        editing=false
    }
    if (details) Observations(s,now,app::automatic,{ details=false; locate() }) { details=false }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val layoutDirection = LocalLayoutDirection.current
        val start = insets.calculateStartPadding(layoutDirection)
        val end = insets.calculateEndPadding(layoutDirection)
        val top = insets.calculateTopPadding()
        val bottom = insets.calculateBottomPadding()
        val width = (maxWidth - start - end).coerceAtLeast(1.dp)
        val height = (maxHeight - top - bottom).coerceAtLeast(1.dp)
        val layout = remember(width,height) { LiveLayout(width.value,height.value) }
        val compact = layout.compact
        // Balance the two sides of the notch so the readout stays on the screen centre line.
        val center = (top + layout.pinY.dp) / maxHeight.coerceAtLeast(1.dp)
        val overlay = if (expanded) null else SpeedOverlay(center.coerceIn(.2f,.85f),.5f,insets,layout) { active, recenter ->
            LiveDock(s,layout,active,history,rotate,{ expand(true) },recenter,toggle)
        }
        MapPage(app,s,null,track,emptyList(),now,follow,importFile,overlay,{ expand(false) })
        if (expanded) return@BoxWithConstraints
        val position = s.position(now)
        val kmh=s.manual?.kmh ?: position?.display?.times(3.6)
        SpeedSky(layout,top,s.mode.speedProfile,kmh)
        Box(Modifier.fillMaxSize().padding(horizontal=maxOf(start,end)).padding(top=top,bottom=bottom)) {
            Column(Modifier.align(Alignment.TopCenter).widthIn(max=352.dp).fillMaxWidth()
                .padding(top=layout.topGap.dp),
                horizontalAlignment=Alignment.CenterHorizontally) {
                ModeSelector(s.mode,app::select,compact)
                DigitalSpeed(kmh,layout.speed.dp,s.manual!=null) { editing=true }
                Row(Modifier.height(layout.metrics.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Txt(if (s.mode==Mode.PLANE && s.manual==null) "地速 km/h" else "km/h",
                        if(compact) 13 else 15,Dim,FontWeight.Medium,lines=1)
                    DividerTick()
                    if (s.manual!=null) {
                        Txt("手动参考",13,Amber,FontWeight.SemiBold,lines=1)
                    } else {
                        val acceleration=reading?.acceleration?.takeIf { now-reading.raw.mono<=3000 }
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                            Txt("加速度",if(compact) 11 else 12,Dim,lines=1)
                            Txt(acceleration.signedAcceleration(),if(compact) 14 else 16,
                                if (acceleration==null) Dim else Accent, FontWeight.SemiBold,lines=1)
                            Txt("m/s²",if(compact) 11 else 12,Dim,lines=1)
                        }
                    }
                }
                CompositionLocalProvider(LocalTextStyle provides LocalTextStyle.current.copy(
                    shadow=Shadow(Color.White,blurRadius=5f))) {
                    Row(Modifier.height(layout.source.dp).padding(horizontal=6.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        SourceLink(s,now) {
                            if ((!s.permission && !s.approximate) || !s.provider) locate() else details=true
                        }
                        DividerTick()
                        val manual=s.manual!=null
                        val iconOnly=manual && (width < 345.dp || LocalDensity.current.fontScale>1.1f)
                        Row(Modifier.fillMaxHeight().clip(CircleShape)
                            .semantics { if (iconOnly) contentDescription="更改速度" }
                            .clickable(role=Role.Button) { editing=true }.padding(horizontal=10.dp),
                            horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.CenterVertically) {
                            Mark(Symbol.Edit,if(manual) Amber else Accent,14)
                            if (!iconOnly) Txt(if (manual) "更改速度" else "手动设速",11,TextColor,FontWeight.Medium,lines=1)
                        }
                        if (manual) {
                            DividerTick()
                            Row(Modifier.fillMaxHeight().clip(CircleShape).clickable(role=Role.Button) { app.setSpeed(null) }
                                .padding(horizontal=9.dp),verticalAlignment=Alignment.CenterVertically) {
                                Txt("恢复自动",11,Accent,FontWeight.SemiBold,lines=1)
                            }
                        }
                    }
                }
            }
            s.error?.let { Txt(it,14,Rose,modifier=Modifier.align(Alignment.Center)
                .floatingSurface(Corner).padding(12.dp)) }
        }
    }
}

@Composable
private fun DividerTick() {
    Box(Modifier.width(1.dp).height(12.dp).background(Dim.copy(alpha=.27f)))
}

@Composable
private fun RowScope.SourceLink(s: ScreenState, now: Long, click: ()->Unit) {
    val position = s.position(now)
    val origin = position?.fix?.origin
    val icon = when {
        position?.cached==true -> Symbol.Time
        origin==Origin.NETWORK -> Symbol.Network
        origin==Origin.FUSED -> Symbol.Center
        else -> Symbol.Satellite
    }
    val source = when {
        position==null || position.cached || position.fix.mock || s.approximate -> s.status(now)
        "位移估速" in position.measurement?.flags.orEmpty() -> "位移估速"
        origin==Origin.NETWORK -> "网络定位"
        position.measurement==null -> s.status(now)
        origin==Origin.FUSED -> "系统融合"
        else -> "GNSS"
    }
    val color = when {
        position==null || position.cached -> Amber
        origin==Origin.NETWORK -> Color(0xFF26678E)
        position.measurement==null -> Amber
        else -> Accent
    }
    val located = position!=null && !position.cached && !position.fix.mock && !s.approximate &&
        (position.measurement!=null || origin==Origin.NETWORK)
    Row(Modifier.weight(1f,fill=false).fillMaxHeight().clip(CircleShape)
        .clickable(onClickLabel="定位与传感器",role=Role.Button,onClick=click).padding(horizontal=10.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        Mark(icon,color,15)
        Txt(if (located) "$source · 已定位" else source,11,color,FontWeight.SemiBold,lines=1)
    }
}

@Composable
private fun DigitalSpeed(kmh: Double?,target: Dp,manual: Boolean,edit: ()->Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
        val value=kmh.num(1)
        val digits=value.substringBefore('.')
        val density=LocalDensity.current
        val size=with(density) { minOf(target,maxWidth/(digits.length*.67f+.65f)).toSp() }
        val ink=if(manual) Color(0xFF924810) else Color(0xFF132A40)
        val style=TextStyle(fontFamily=Numerals,fontSize=size,fontWeight=FontWeight.SemiBold,
            color=ink,letterSpacing=(-.052).em,fontFeatureSettings="tnum",lineHeight=size*1.08f)
        val number=buildAnnotatedString {
            append(digits)
            if (kmh!=null) withStyle(SpanStyle(fontSize=size*.59f,letterSpacing=(-.035).em)) {
                append(".${value.substringAfter('.')}")
            }
        }
        Box(Modifier.height(target*1.10f).clip(RoundedCornerShape(18.dp))
            .clickable(onClickLabel="手动设速",onClick=edit)
            .semantics { contentDescription=if (kmh==null) "等待速度" else "${if(manual) "手动参考" else "地速"} $value 千米每小时" },
            contentAlignment=Alignment.Center) {
            Text(number,style=style,maxLines=1,softWrap=false,modifier=Modifier.offset(y=target*(-.05f)).padding(horizontal=9.dp))
        }
    }
}

@Composable
private fun LiveDock(s: ScreenState, layout: LiveLayout, active: Boolean, history: ()->Unit,
                     rotate: ()->Unit, map: ()->Unit, locate: ()->Unit, toggle: ()->Unit) {
    val recording=s.trip!=null
    val enabled=recording || (s.progress==null && s.error==null)
    val label=when {
        recording -> "结束旅程"
        s.progress!=null -> "正在载入"
        else -> "开始旅程"
    }
    val colors=when {
        !enabled -> listOf(Dim,Dim)
        recording -> listOf(Color(0xFF243B51),Color(0xFF365066))
        else -> listOf(Color(0xFF2168A3),Color(0xFF3587B9))
    }
    val turn=turnIcon()
    Row(Modifier.width(layout.dockWidth.dp).height(layout.dockHeight.dp)
        .floatingSurface().padding(3.dp),verticalAlignment=Alignment.CenterVertically) {
        DockIcon(Symbol.History,"历史旅程",history)
        DockIcon(turn,turn.turnLabel,rotate)
        DockIcon(Symbol.Fit,"展开地图",map)
        DockIcon(Symbol.Center,"跟随当前位置",locate,active)
        Row(Modifier.fillMaxHeight().weight(2.35f).clip(CircleShape).background(Brush.horizontalGradient(colors))
            .clickable(enabled=enabled,role=Role.Button,onClick=toggle),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(5.dp,Alignment.CenterHorizontally)) {
            if (layout.dockWidth>=260f && LocalDensity.current.fontScale<=1.25f) {
                if(recording) Box(Modifier.size(9.dp).background(Color(0xFFFFB19B),RoundedCornerShape(2.dp)))
                else Mark(Symbol.Play,Color.White,15)
            }
            Txt(label,if (layout.compact) 12 else 13,Color.White,FontWeight.SemiBold,lines=1)
        }
    }
}

@Composable
private fun RowScope.DockIcon(icon: Symbol, label: String, click: ()->Unit, selected: Boolean=false) {
    Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
        .semantics { contentDescription=label }.clickable(role=Role.Button,onClick=click),
        contentAlignment=Alignment.Center) {
        if (selected) Box(Modifier.size(32.dp).background(Breeze,CircleShape))
        Mark(icon,if(selected) Accent else TextColor,20)
    }
}

@Composable
fun PassageBadge(s: ScreenState,now: Long) {
    val frame=s.frame ?: return
    val p=frame.encounter.current?.takeIf { it.leave==null } ?: return
    val predicted=s.position(now)?.measurement==null && p.tunnel && p.enter!=null &&
        now-frame.sample.reading.raw.mono in 5001..90000 && s.provider
    if (!predicted && s.matched(now)==null) return
    val status=if(predicted) "推测仍在隧道内" else p.status
    var info by remember(p.wayId) { mutableStateOf(false) }
    if(info) PassageInfo(p,status) { info=false }
    Row(Modifier.clip(CircleShape).background(Panel).clickable { info=true }
        .padding(horizontal=11.dp,vertical=7.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        Mark(Symbol.Bridge,Amber,15)
        Txt("$status · ${p.name ?: p.type}",12,Amber,FontWeight.Medium,Modifier.weight(1f,fill=false),lines=1)
        Mark(Symbol.Arrow,Dim,12)
    }
}

@Composable
fun RowScope.Metric(label: String,value: String,tint: Color=TextColor) {
    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(1.dp)) {
        Txt(label,12,Dim,lines=1)
        Txt(value,22,tint,FontWeight.SemiBold,lines=1)
    }
}

@Composable
fun InfoLine(symbol: Symbol,title: String,sub: String,color: Color,action: ()->Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick=action).heightIn(min=46.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(38.dp).background(color.copy(alpha=.10f),RoundedCornerShape(12.dp)),
            contentAlignment=Alignment.Center) { Mark(symbol,color,20) }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            Txt(title,15,TextColor,FontWeight.SemiBold,lines=2)
            Txt(sub,12,Dim,lines=2)
        }
        Mark(Symbol.Arrow,Dim,17)
    }
}

@Composable
private fun Observations(s: ScreenState, now: Long, automatic: (Boolean)->Unit,retry: ()->Unit,dismiss: ()->Unit) {
    val position=s.position(now)
    val f=position?.fix
    val reading=position?.measurement
    val stats=s.trip?.stats
    AlertDialog(onDismissRequest=dismiss,title={ Txt("定位与传感器",20,TextColor,FontWeight.Bold) },
        text={ Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(9.dp)) {
            PairLine("状态",s.status(now))
            PairLine("已请求",s.sources.joinToString(" / ") { it.title }.ifBlank { "无可用定位源" })
            if (f!=null) {
                PairLine("来源",f.origin.title + if(position.cached) " · 上次位置" else "")
                PairLine("更新于","${(now-f.mono)/1000} 秒前")
            }
            PairLine("参与定位 / 可见卫星","${s.used ?: "—"} / ${s.visibleSatellites ?: "—"}")
            val tip=when {
                !s.permission -> "当前仅允许大致位置。点下方按钮启用精确位置后可测速。"
                f==null -> "手机还未返回坐标。请检查系统位置服务，在开阔处重试。定位无需靠近铁路。"
                position.cached -> "仅显示上一次的位置，等待新定位。旧速度与坐标不计入旅程。"
                reading==null && position.display!=null -> "卫星地速连续且可靠，但位置精度较低。仅显示地速，不计入里程、最高速度或有效轨迹。"
                reading==null -> "此位置仅供参考，不计入轨迹。请靠窗或到室外等候精确定位。"
                reading.display==null -> "已定位，正在等待可靠地速或连续的移动坐标。"
                else -> null
            }
            if(tip!=null) Txt(tip,13,Amber)
            PairLine("经度 / 纬度","${f?.pos?.lon.num(6)} / ${f?.pos?.lat.num(6)}")
            PairLine("水平精度","± ${f?.accuracy.num()} m")
            if (position?.reading!=null) {
                PairLine("原始地速","${position.fix.speed.kmh()} km/h")
                PairLine("速度精度","± ${position.fix.speedAccuracy.num(2)} m/s")
            }
            if (reading!=null) {
                PairLine("当前椭球高","${reading.height.num()} m")
                PairLine("垂直精度","± ${reading.raw.verticalAccuracy.num()} m")
                PairLine("气压计",if (reading.raw.pressure==null) "无读数" else "${reading.raw.pressure.num()} hPa")
            }
            s.matched(now)?.sample?.let { sample ->
                sample.route?.let { PairLine("当前线路",it) }
                sample.confidence?.let { PairLine("匹配置信度","$it%") }
            }
            if (stats!=null) {
                PairLine("本次最高速度","${stats.peak.kmh()} km/h")
                PairLine("最高 / 最低椭球高","${stats.high.num(0)} / ${stats.low.num(0)} m")
            }
            position?.reading?.flags?.takeIf { it.isNotEmpty() }?.let { Txt(it.joinToString(" · "),12,Amber) }
            Txt("高度为 GNSS 的 WGS84 椭球高，未换算成海平面高程。加速度取连续 3 至 5 个可靠地速值的变化率，正值加速，负值减速。",13,Dim)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Txt("自动切换交通模式",14,TextColor,FontWeight.SemiBold,Modifier.weight(1f))
                Switch(s.automatic,onCheckedChange=automatic)
            }
            Txt("可靠地速连续 10 秒超过 150 km/h 时从汽车切到火车，达到 500 km/h 时优先切到飞机。手动设速期间暂停判断。减速不自动降级，可随时点顶部切换。",12,Dim)
            Txt("预览时不保存轨迹。开始记录后可以锁屏，切换模式会保留本次旅程。",12,Dim)
            Attribution()
        } },dismissButton={ TextButton(dismiss) { Text("关闭") } },
        confirmButton={ Button(retry) { Text(if(s.permission) "重新定位" else "启用精确位置") } })
}
