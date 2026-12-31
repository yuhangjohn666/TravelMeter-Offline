package cn.travelmeter

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.*
import android.location.*
import android.net.Uri
import android.os.*
import android.provider.OpenableColumns
import cn.travelmeter.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executors

data class ScreenState(
    val mode: Mode = Mode.TRAIN, val trip: Trip? = null, val history: List<Trip> = emptyList(),
    val frame: Frame? = null, val pack: Pack? = null, val progress: String? = "载入离线数据…",
    val permission: Boolean = false, val provider: Boolean = false,
    val approximate: Boolean = false, val sources: Set<Origin> = emptySet(),
    val positions: Positions = Positions(),
    val used: Int? = null, val visibleSatellites: Int? = null,
    val error: String? = null, val message: String? = null,
    val manual: ManualSpeed? = null, val lastKmh: Double? = null,
    val recent: List<Sample> = emptyList(), val automatic: Boolean = true
)

class MeterApp : Application(), SensorEventListener {
    val ui = MutableStateFlow(ScreenState())
    val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + worker)
    val store by lazy { Store(this) }
    val atlas by lazy { corridors(this) }
    private val gps by lazy { getSystemService(LocationManager::class.java)!! }
    private val sensors by lazy { getSystemService(SensorManager::class.java)!! }
    private val prefs by lazy { getSharedPreferences("meter",MODE_PRIVATE) }
    private var visible = false
    private val main = Handler(Looper.getMainLooper())
    // Binder calls can block on a device's GNSS HAL. Serialize them away from UI and map I/O.
    private val locationScope = CoroutineScope(SupervisorJob() + Executors.newSingleThreadExecutor().asCoroutineDispatcher())
    private val listeners = mutableMapOf<Origin,LocationListener>()
    private val listening get() = listeners.isNotEmpty()
    private var engine = PositionEngine(Mode.TRAIN)
    private val satellites=object: GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            if (!listening) return
            val n=status.satelliteCount
            val used=(0 until n).count { status.usedInFix(it) }
            ui.update { it.copy(used=used,visibleSatellites=n) }
        }
        override fun onStopped() {
            ui.update { it.copy(used=null,visibleSatellites=null) }
        }
    }
    private var recording = false
    private var pressure: Double? = null
    private var pressureAt = 0L
    private var journey = Journey(Mode.TRAIN,0)
    private var running: Trip? = null

    override fun onCreate() {
        super.onCreate()
        val mode = Mode.valueOf(prefs.getString("mode",Mode.TRAIN.name)!!)
        ui.update { it.copy(mode=mode,automatic=prefs.getBoolean("automatic",true)) }
        engine = PositionEngine(mode)
        journey = Journey(mode,0)
        scope.launch {
            try {
                store.recover()
                val history = store.history()
                val pack = store.currentPack() ?: store.defaultPack()
                ui.update { it.copy(history=history,pack=pack,progress=null) }
            } catch (e: Exception) {
                ui.update { it.copy(progress=null,error="本地数据初始化失败 · ${e.message}") }
            }
        }
    }
    fun message(value: String?) = ui.update { it.copy(message=value) }
    fun automatic(enabled: Boolean) {
        prefs.edit().putBoolean("automatic",enabled).apply()
        engine.select(ui.value.mode)
        ui.update { it.copy(automatic=enabled) }
    }
    fun select(mode: Mode) {
        if (mode==ui.value.mode) return
        prefs.edit().putString("mode",mode.name).apply()
        engine.select(mode)
        switchMode(ModeChange(System.currentTimeMillis(),SystemClock.elapsedRealtime(),ui.value.mode,mode,false))
    }
    // Run on the same callback thread as receive. Queue the matcher reset before the next sample.
    private fun switchMode(change: ModeChange) {
        val mode=change.to
        val wasManual=ui.value.manual!=null
        val threshold=if (mode==Mode.PLANE) "达到 500" else "超过 150"
        val hint=if (change.automatic) "地速连续 10 秒$threshold km/h，已切换到${mode.title}模式" else null
        ui.update { it.copy(mode=mode,frame=null,manual=null,message=hint ?: it.message) }
        scope.launch {
            journey.select(mode)
            try {
                val updated=running?.let { t ->
                    if (wasManual) saveNote(t,SpeedNote(change.time,change.mono,null,"切换模式，恢复自动测速"))
                    store.switchMode(t,change)
                }
                running=updated
                ui.update { it.copy(trip=updated,frame=null,manual=null) }
            } catch (_: Exception) { message("模式已切换，记录变更时写入失败") }
        }
    }

    fun setSpeed(kmh: Double?, autoResume: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        val wall = System.currentTimeMillis()
        scope.launch {
            val prev = ui.value
            if (kmh != null && kmh !in 0.0..prev.mode.limit*3.6) return@launch
            val manual = kmh?.let { ManualSpeed(it, autoResume, now) }
            if (manual == null && prev.manual == null) return@launch
            val reason = if (kmh == null) "手动恢复自动测速" else "手动参考"
            running?.let { t -> saveNote(t,SpeedNote(wall,now,kmh,reason)) }
            ui.update { it.copy(manual=manual) }
        }
    }

    private fun saveNote(t: Trip, note: SpeedNote) {
        try { store.note(t,note) }
        catch (_: Exception) { message("手动设速记录未能保存") }
    }

    fun visible(value: Boolean) {
        visible = value
        listenIfNeeded()
    }
    fun allowed() = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED
    fun enabled() = runCatching {
        if (Build.VERSION.SDK_INT >= 28) gps.isLocationEnabled
        else gps.isProviderEnabled(LocationManager.GPS_PROVIDER) || gps.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
    }.getOrDefault(false)

    fun reacquire() {
        listenIfNeeded(retry=true)
        if (listening) message("已重新请求定位，建议靠窗或到开阔处等候")
    }

    private fun stopListening() {
        val old = listeners.toMap()
        listeners.clear()
        locationScope.launch {
            if (Origin.GNSS in old) runCatching { gps.unregisterGnssStatusCallback(satellites) }
            old.values.forEach { runCatching { gps.removeUpdates(it) } }
        }
        sensors.unregisterListener(this)
        pressure=null
        resetFix()
        ui.update { it.copy(used=null,visibleSatellites=null,sources=emptySet()) }
    }

    private fun resetFix() {
        engine = PositionEngine(ui.value.mode,ui.value.trip?.mono ?: 0L)
        ui.update { it.copy(positions=engine.positions,frame=null,manual=it.manual?.copy(streak=0,last=null)) }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun listenIfNeeded(retry: Boolean = false) {
        val permission = allowed()
        val approximate = !permission &&
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED
        val provider = enabled()
        val needed = (visible || recording) && (permission || approximate)
        if (listening && (!needed || ui.value.permission != permission)) stopListening()
        if (!provider && ui.value.provider) resetFix()
        val refresh = retry || (provider && !ui.value.provider)
        ui.update { it.copy(permission=permission,approximate=approximate,provider=provider) }
        if (!needed || (listening && !refresh)) return

        // Subscribe independently. A missing optional provider must not cancel GPS or vice versa.
        if (permission) subscribe(LocationManager.GPS_PROVIDER,Origin.GNSS,1000L)
        if (Build.VERSION.SDK_INT >= 31) subscribe(LocationManager.FUSED_PROVIDER,Origin.FUSED,1000L)
        subscribe(LocationManager.NETWORK_PROVIDER,Origin.NETWORK,5000L)
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun subscribe(name: String, origin: Origin, interval: Long) {
        val existing = listeners[origin]
        val listener = existing ?: object : LocationListener {
            override fun onLocationChanged(location: Location) {
                if (listeners[origin] !== this || !ui.value.provider) return
                // The fused provider often repeats the same GPS fix. Give the native callback priority.
                if (origin == Origin.FUSED && Origin.GNSS in listeners && ui.value.permission) {
                    val copy = Location(location)
                    val session = engine
                    main.postDelayed({
                        if (listeners[origin] === this && ui.value.provider && session===engine) receive(copy,origin)
                    },300L)
                } else receive(location,origin)
            }
            override fun onProviderDisabled(provider: String) {
                if (listeners[origin] !== this) return
                val on = enabled()
                if (!on) resetFix() else engine.disable(origin)
                ui.update { it.copy(provider=on,positions=engine.positions) }
            }
            override fun onProviderEnabled(provider: String) {
                if (listeners[origin] === this) ui.update { it.copy(provider=enabled()) }
            }
            @Deprecated("Legacy Android callback")
            override fun onStatusChanged(provider: String?,status: Int,extras: Bundle?) = Unit
        }
        listeners[origin]=listener
        locationScope.launch {
            val registered = runCatching {
                gps.requestLocationUpdates(name,interval,0f,listener,Looper.getMainLooper())
            }.isSuccess
            if (registered && origin==Origin.GNSS && existing==null)
                runCatching { gps.registerGnssStatusCallback(satellites,main) }
            val cached = if (registered) runCatching { gps.getLastKnownLocation(name) }.getOrNull() else null
            main.post {
                if (listeners[origin] !== listener) return@post
                if (!registered) {
                    if (existing==null) listeners.remove(origin)
                    if (!listening) message("系统未提供可用定位源，请检查定位权限与位置服务")
                    return@post
                }
                if (ui.value.sources.isEmpty() && ui.value.permission) {
                    sensors.getDefaultSensor(Sensor.TYPE_PRESSURE)?.let {
                        sensors.registerListener(this@MeterApp,it,SensorManager.SENSOR_DELAY_NORMAL)
                    }
                }
                ui.update { it.copy(sources=it.sources + origin) }
                if (cached!=null && ui.value.provider) receive(cached,origin,cached=true)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?,accuracy: Int) = Unit
    override fun onSensorChanged(event: SensorEvent) {
        pressure = event.values.firstOrNull()?.toDouble()?.takeIf { it in 200.0..1150.0 }
        pressureAt = event.timestamp / 1_000_000
    }
    @Suppress("DEPRECATION")
    private fun receive(location: Location, origin: Origin, cached: Boolean = false) {
        val f = with(location) {
            Fix(time,elapsedRealtimeNanos / 1_000_000,Geo(latitude,longitude),
                if (hasAccuracy()) accuracy.toDouble() else null,
                if (hasSpeed()) speed.toDouble() else null,
                if (hasSpeedAccuracy()) speedAccuracyMetersPerSecond.toDouble() else null,
                if (hasBearing()) bearing.toDouble() else null,
                if (origin==Origin.GNSS && hasAltitude()) altitude else null,
                if (origin==Origin.GNSS && hasVerticalAccuracy()) verticalAccuracyMeters.toDouble() else null,
                pressure?.takeIf { SystemClock.elapsedRealtime()-pressureAt in 0..5000 },
                if (Build.VERSION.SDK_INT >= 31) isMock else isFromMockProvider,origin)
        }
        // Publish first. Even an empty, busy or unreadable geography store cannot hide a fix.
        val before=ui.value
        val reading = engine.receive(f,SystemClock.elapsedRealtime(),before.permission,cached,
            automatic=before.automatic && before.manual==null)
        if (engine.mode!=before.mode) switchMode(ModeChange(f.time,f.mono,before.mode,engine.mode,true))
        ui.update { it.copy(positions=engine.positions,lastKmh=reading?.display?.times(3.6) ?: it.lastKmh) }
        if (reading == null) return
        scope.launch {
            try {
                val frame = journey.record(reading) { pos ->
                    // A corrupt or unavailable map must never suppress a GPS measurement.
                    runCatching { store.near(pos) }.getOrElse {
                        if (ui.value.message==null) message("离线地图查询失败，仍在测速")
                        emptyList()
                    }
                }
                val updated = running?.let { t ->
                    val u = t.copy(duration=maxOf(t.duration,f.mono-t.mono),stats=journey.stats)
                    store.append(u,frame)
                    running = u
                    u
                }
                val now=SystemClock.elapsedRealtime()
                val previous=ui.value.manual
                val next=previous?.after(frame.sample.reading,now)
                if (previous != null && next == null && updated != null)
                    saveNote(updated,SpeedNote(System.currentTimeMillis(),now,null,"信号稳定，自动恢复 GNSS"))
                ui.update { state ->
                    state.copy(trip=updated,frame=frame.takeIf { journey.mode==state.mode },manual=next,
                        recent=if (updated!=null) state.recent.takeLast(179)+frame.sample else emptyList(),
                        message=if (previous!=null && next==null) "GNSS 已稳定，已恢复自动测速" else state.message)
                }
            } catch (e: Exception) {
                message("定位记录写入失败 · ${e.message}")
                if (running != null) withContext(Dispatchers.Main) { stopService(Intent(this@MeterApp,RecorderService::class.java)) }
            }
        }
    }

    fun begin() {
        if (recording) return
        recording = true
        val mono = SystemClock.elapsedRealtime()
        val now = System.currentTimeMillis()
        val mode = ui.value.mode
        engine = PositionEngine(mode,mono,engine.positions)
        listenIfNeeded()
        scope.launch {
            try {
                val t = store.create(mode,now,mono)
                running = t
                journey = Journey(mode,mono)
                ui.value.manual?.let { saveNote(t,SpeedNote(now,mono,it.kmh,"手动参考")) }
                ui.update { it.copy(trip=t,frame=null,progress=null,recent=emptyList()) }
            } catch (e: Exception) {
                message("无法建立旅程 · ${e.message}")
                withContext(Dispatchers.Main) { stopService(Intent(this@MeterApp,RecorderService::class.java)) }
            }
        }
    }

    fun finish() {
        if (!recording) return
        recording = false
        engine = PositionEngine(ui.value.mode,initial=engine.positions)
        val mono = SystemClock.elapsedRealtime()
        val end = System.currentTimeMillis()
        scope.launch {
            val t = running ?: return@launch
            running = null
            journey = Journey(ui.value.mode,0)
            try {
                store.finish(t.copy(end=end,duration=maxOf(t.duration,mono-t.mono)))
                val history = store.history()
                ui.update { it.copy(trip=null,history=history,frame=null,manual=null,recent=emptyList(),message="旅程已存入历史记录") }
            } catch (e: Exception) {
                ui.update { it.copy(trip=null,frame=null,manual=null,recent=emptyList(),error="无法完成保存 · ${e.message}") }
            }
        }
        listenIfNeeded()
    }
    fun loadPack(uri: Uri?) {
        if (recording || ui.value.progress != null) return
        ui.update { it.copy(progress="正在建立离线空间索引…") }
        scope.launch {
            try {
                val pack = if (uri == null) store.defaultPack() else {
                    val title = contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE),null,null,null)
                        ?.use { c ->
                            if (!c.moveToFirst()) return@use null
                            if (!c.isNull(1)) require(c.getLong(1)<=160_000_000) { "请选择小于 160 MB 的线路数据包" }
                            c.getString(0)
                        } ?: "本地数据"
                    contentResolver.openInputStream(uri)!!.bufferedReader().use { store.importPack(it,title.take(70)) }
                }
                journey = Journey(ui.value.mode,0)
                ui.update { it.copy(pack=pack,frame=null,message="已载入 ${pack.count} 条地理要素") }
            } catch (e: Exception) { message("导入失败，原有数据保留 · ${e.message?.take(100)}") }
            finally { ui.update { it.copy(progress=null) } }
        }
    }
    fun delete(id: Long) {
        scope.launch {
            try {
                store.remove(id)
                val history = store.history()
                ui.update { it.copy(history=history,message="旅程已删除") }
            } catch (_: Exception) { message("删除失败") }
        }
    }
    fun export(id: Long,csv: Boolean,uri: Uri) {
        val t = ui.value.history.firstOrNull { it.id == id } ?: return
        scope.launch {
            try {
                contentResolver.openOutputStream(uri,"wt")!!.bufferedWriter().use { store.export(t,csv,it) }
                message("${if (csv) "CSV" else "GPX"} 已导出")
            } catch (e: Exception) { message("导出失败 · ${e.message?.take(80)}") }
        }
    }
}
