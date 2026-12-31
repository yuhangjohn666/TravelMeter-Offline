package cn.travelmeter

import android.app.*
import android.content.Intent
import android.os.IBinder
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

class RecorderService : Service() {
    private val meter get() = application as MeterApp
    private var observeMode: Job? = null
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "cn.travelmeter.END") {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!meter.allowed() || !meter.enabled()) {
            meter.message("需要精确位置与系统定位服务")
            stopSelf()
            return START_NOT_STICKY
        }
        val channel = "journey"
        val nm = getSystemService(NotificationManager::class.java)!!
        nm.createNotificationChannel(NotificationChannel(channel,"旅程记录",NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this,1,Intent(this,RecorderService::class.java)
            .setAction("cn.travelmeter.END"),PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this,channel).setSmallIcon(R.drawable.ic_record)
            .setOnlyAlertOnce(true)
            .setContentTitle("TravelMeter · 正在记录${meter.ui.value.mode.title}旅程")
            .setContentText("定位轨迹保存在此设备上").setOngoing(true).setUsesChronometer(true)
            .setContentIntent(open).addAction(Notification.Action.Builder(
                android.graphics.drawable.Icon.createWithResource(this,R.drawable.ic_record),"结束并保存",stop).build())
        try {
            startForeground(41,notification.build())
            meter.begin()
            observeMode?.cancel()
            observeMode=CoroutineScope(Dispatchers.Main.immediate).launch {
                meter.ui.map { it.mode }.distinctUntilChanged().drop(1).collect { mode ->
                    notification.setContentTitle("TravelMeter · 已切换到${mode.title}模式")
                    runCatching { startForeground(41,notification.build()) }
                }
            }
        } catch (_: Exception) {
            meter.message("前台记录无法启动，请回到应用检查定位权限")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        observeMode?.cancel()
        meter.finish()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
