package cn.travelmeter

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.*
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.travelmeter.core.*
import kotlinx.coroutines.*

class MainActivity : ComponentActivity() {
    private val meter get() = application as MeterApp
    private val turns by lazy { ScreenTurns(this) }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle=SystemBarStyle.light(android.graphics.Color.TRANSPARENT,android.graphics.Color.TRANSPARENT),
            navigationBarStyle=SystemBarStyle.light(android.graphics.Color.TRANSPARENT,android.graphics.Color.WHITE)
        )
        setContent { MaterialTheme(colorScheme=AppColors) { MeterRoot(this,meter,turns) } }
    }
    override fun onStart() { super.onStart(); meter.visible(true) }
    override fun onResume() { super.onResume(); meter.visible(true); turns.updateWindow() }
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        turns.updateWindow()
    }
    override fun onMultiWindowModeChanged(inMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(inMultiWindowMode, newConfig)
        turns.updateWindow()
    }
    override fun onStop() { meter.visible(false); super.onStop() }
}

private enum class Page { Speed, History, Analysis, Route }
private val pages = listOf("实时测速","历史旅程")
private val symbols = listOf(Symbol.Track,Symbol.Time)

@Composable
private fun MeterRoot(activity: MainActivity, app: MeterApp, turns: ScreenTurns) {
    val s by app.ui.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf(Page.Speed) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<Long?>(null) }
    val saved = s.history.find { it.id == selected }
    val t = saved ?: s.trip
    var stopping by rememberSaveable { mutableStateOf(false) }
    var askSettings by rememberSaveable { mutableStateOf(false) }
    var time by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) { while (isActive) { time=SystemClock.elapsedRealtime(); delay(1000) } }
    // A fix may reach the UI between two one-second ticks.
    val now = maxOf(time,SystemClock.elapsedRealtime())
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(s.message) { s.message?.let { snack.showSnackbar(it); app.message(null) } }
    fun start() {
        if (!app.enabled()) {
            activity.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            return
        }
        runCatching { activity.startForegroundService(Intent(activity,RecorderService::class.java)) }
            .onFailure { app.message("无法启动记录，请确认已授予精确定位权限") }
    }
    val request = rememberLauncherForActivityResult(RequestMultiplePermissions()) {
        app.visible(true)
        if (app.allowed()) start() else askSettings=true
    }
    val preview = rememberLauncherForActivityResult(RequestMultiplePermissions()) {
        app.visible(true)
        if (!app.allowed()) askSettings=true
        else if (!app.enabled()) activity.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
    }
    fun locate() {
        when {
            !app.allowed() -> preview.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.ACCESS_FINE_LOCATION))
            !app.enabled() -> activity.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            else -> app.reacquire()
        }
    }
    fun toggle() {
        if (s.trip != null) { stopping=true; return }
        val permissions = buildList {
            if (!app.allowed()) {
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
                add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
            if (Build.VERSION.SDK_INT>=33 && activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
                add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (permissions.isNotEmpty()) request.launch(permissions.toTypedArray()) else start()
    }
    if (askSettings) Confirm("测速需要精确位置","大致位置仅供查看坐标。请在系统设置中允许使用期间访问位置，并开启「精确位置」。","应用设置",
        { askSettings=false }) {
        askSettings=false
        activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:${activity.packageName}")))
    }
    if (stopping && s.trip != null) Confirm("结束本次旅程？","停止采样并保存到本机。之后可以从历史旅程查看详情或导出。","结束并保存",
        { stopping=false }) {
        stopping=false
        activity.stopService(Intent(activity,RecorderService::class.java))
    }

    val importFile = rememberLauncherForActivityResult(OpenDocument()) { it?.let(app::loadPack) }
    var exportId by rememberSaveable { mutableLongStateOf(-1L) }
    val csv = rememberLauncherForActivityResult(CreateDocument("text/csv")) { it?.let { app.export(exportId,true,it) } }
    val gpx = rememberLauncherForActivityResult(CreateDocument("application/gpx+xml")) { it?.let { app.export(exportId,false,it) } }
    fun export(trip: Trip,asCsv: Boolean) {
        exportId=trip.id
        val name = "TravelMeter-${trip.start.clock("yyyyMMdd-HHmmss")}"
        if (asCsv) csv.launch("$name.csv") else gpx.launch("$name.gpx")
    }
    var detail by remember(saved?.id) { mutableStateOf<Detail?>(null) }
    LaunchedEffect(saved?.id) {
        if (saved != null) detail=withContext(app.worker) { app.store.detail(saved) }
    }
    // Refresh the older path periodically. Incoming points fill the last part in between reads.
    val active=s.trip
    var older by remember(active?.id) { mutableStateOf(emptyList<Sample>()) }
    LaunchedEffect(active?.id,active?.stats?.count?.div(120)) {
        if (active!=null && active.stats.count>=120)
            older=withContext(app.worker) { app.store.samples(active) }
    }
    val liveTrack=remember(older,s.recent) {
        val last=older.lastOrNull()?.reading?.raw?.mono
        if (last==null) s.recent else older + s.recent.filter { it.reading.raw.mono>last }
    }
    fun goLive() {
        selected=null
        page=Page.Speed
        expanded=false
    }
    fun back() {
        when {
            page==Page.Speed -> expanded=false
            page!=Page.History -> page=Page.History
            selected!=null -> selected=null
            else -> goLive()
        }
    }
    BackHandler(enabled=page!=Page.Speed || expanded) { back() }
    fun openFile() = importFile.launch(arrayOf("*/*"))
    fun follow() { if (!s.fresh(now) || !s.permission) locate() }
    fun history() { selected=null; page=Page.History }
    val tab=if (page==Page.Speed) 0 else 1
    val floating = page == Page.Speed && !expanded

    Scaffold(containerColor=CanvasColor,contentWindowInsets=WindowInsets.safeDrawing,snackbarHost={ SnackbarHost(snack) },
        bottomBar={
            if (!floating) Column(Modifier.fillMaxWidth().background(Panel).navigationBarsPadding()) {
                HorizontalDivider(color=Edge,thickness=.6.dp)
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    pages.forEachIndexed { i, title ->
                        if (i==1) {
                            val icon=turnIcon()
                            IconButton(onClick=turns::toggle, modifier=Modifier.semantics {
                                contentDescription=icon.turnLabel
                            }) { Mark(icon,Accent,23) }
                        }
                        val color = if (i==tab) Accent else Dim
                        Column(Modifier.weight(1f).clip(Corner).clickable {
                            if (i==0) goLive() else history()
                        }.heightIn(min=50.dp).padding(vertical=4.dp),
                            horizontalAlignment=Alignment.CenterHorizontally,
                            verticalArrangement=Arrangement.spacedBy(2.dp,Alignment.CenterVertically)) {
                            Mark(symbols[i],color,19)
                            Txt(title,11,color,if (i==tab) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
            }
        }
    ) { padding ->
        Box((if(floating) Modifier else Modifier.padding(padding)).fillMaxSize(),contentAlignment=Alignment.TopCenter) {
            Column((if(floating) Modifier else Modifier.widthIn(max=if(page==Page.Speed) 1280.dp else 720.dp)).fillMaxSize()) {
                if (!floating) s.error?.let { Txt(it,14,Rose,modifier=Modifier.padding(16.dp)) }
                when (page) {
                    Page.Speed -> Dashboard(app,s,now,::toggle,::locate,::follow,::openFile,liveTrack,expanded,
                        WindowInsets.safeDrawing.asPaddingValues(),::history,turns::toggle) { expanded=it }
                    Page.History -> History(s.history,active,saved,detail,{ selected=it },::goLive,
                        { selected=it; page=Page.Analysis },{ page=Page.Route },::export,
                        { app.delete(it); selected=null })
                    Page.Analysis -> Analysis(t,if(saved!=null) detail?.samples.orEmpty() else liveTrack,
                        now,::back,::goLive)
                    Page.Route -> if (saved!=null) {
                        MapPage(app,s,saved,detail?.samples.orEmpty(),detail?.events.orEmpty(),now,
                            { goLive(); follow() },::openFile,collapse=::back)
                    } else LaunchedEffect(Unit) { back() }
                }
            }
        }
    }
}
