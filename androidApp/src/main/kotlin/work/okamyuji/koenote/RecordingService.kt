package work.okamyuji.koenote

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.IBinder
import android.os.PowerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import work.okamyuji.koenote.core.RecordingState
import work.okamyuji.koenote.core.RecordingStatus
import work.okamyuji.koenote.core.SAMPLE_RATE

private const val CHANNEL = "recording"
private const val NOTIFICATION_ID = 1
private const val ACTION_STOP = "work.okamyuji.koenote.STOP"

/** 画面を閉じてもロックしても、録音と残りの文字起こしが終わるまでアプリを動かし続ける */
class RecordingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val controller get() = (application as KoenoteApplication).model.controller
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private lateinit var wakeLock: PowerManager.WakeLock
    private var lastStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "録音の状態", NotificationManager.IMPORTANCE_LOW),
        )
        startForeground(NOTIFICATION_ID, notification(controller.state.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "koenote:recording")
        wakeLock.acquire()
        scope.launch {
            var shown: RecordingStatus? = null
            controller.state.collect { state ->
                stopIfIdle(state)
                // 経過時間は通知側の時計が進めるので、状態が変わったときだけ作り直す
                if (state.status != shown) notifications.notify(NOTIFICATION_ID, notification(state))
                shown = state.status
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        if (intent?.action == ACTION_STOP) controller.stop()
        stopIfIdle(controller.state.value)
        return START_NOT_STICKY
    }

    /** 番号を渡すと、次の録音の開始がすでに届いているときは止まらない */
    private fun stopIfIdle(state: RecordingState) {
        if (state.status == RecordingStatus.Stopped) stopSelf(lastStartId)
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
        wakeLock.release()
    }

    private fun notification(state: RecordingState): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 0, Intent(this, RecordingService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = Notification.Builder(this, CHANNEL)
            .setContentTitle(state.status.title)
            .setSmallIcon(state.status.icon)
            .setContentIntent(open)
            .setOngoing(true)
        if (state.id != null) {
            builder.addAction(Notification.Action.Builder(null as Icon?, "録音を止める", stop).build())
        }
        if (state.status == RecordingStatus.Recording) {
            builder.setUsesChronometer(true).setShowWhen(true)
                .setWhen(System.currentTimeMillis() - state.samples * 1000 / SAMPLE_RATE)
        }
        return builder.build()
    }

    private val RecordingStatus.title: String
        get() = when (this) {
            RecordingStatus.Recording -> "録音中"
            RecordingStatus.Interrupted -> "中断中"
            RecordingStatus.Transcribing, RecordingStatus.Stopped -> "文字起こし中"
        }

    private val RecordingStatus.icon: Int
        get() = when (this) {
            RecordingStatus.Recording -> R.drawable.ic_status_recording
            RecordingStatus.Interrupted -> R.drawable.ic_status_interrupted
            RecordingStatus.Transcribing, RecordingStatus.Stopped -> R.drawable.ic_status_transcribing
        }
}
