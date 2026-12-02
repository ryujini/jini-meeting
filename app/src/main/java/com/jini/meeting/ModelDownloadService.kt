package com.jini.meeting

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 온디바이스 음성 모델(음성 인식 약 228MB + 화자 구분 약 27MB)을 화면이 꺼지거나
 * 다른 앱으로 넘어가도 끝까지 받도록 하는 포그라운드 서비스.
 *
 * - **핵심 모델 먼저**: 음성 인식(`asr`)·토큰표(`tokens`)·내장 VAD 만 받으면
 *   [ModelDownloadBus.coreReady] 를 올려 회의를 바로 시작할 수 있게 합니다.
 * - 화자 구분(`speaker`)은 그 뒤에 이어서 받습니다(회의를 막지 않습니다).
 * - 받는 동안 알림바에 `내려받는 중 42% (240MB / 555MB)` 와 진행 막대를 보여 줍니다.
 * - 이미 유효하게 받아 둔 파일은 다시 받지 않습니다(최초 1회만).
 * - 끝나거나 실패하면 알림을 지우고 서비스를 스스로 멈춥니다.
 */
class ModelDownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var lastShownPercent: Int = -1
    private var lastShownAt: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        // '외부 인터넷 연결'을 꺼 두었으면 내려받지 않습니다(폰에 있는 모델로만 동작).
        if (!InternetGate.isAllowed(applicationContext)) {
            startForegroundCompat(buildNotification(InternetGate.NOTICE, indeterminate = true))
            ModelDownloadBus.finish(InternetGate.NOTICE, success = false)
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        // 다른 다운로드가 이미 돌고 있으면 겹쳐 받지 않습니다.
        if (ModelDownloadBus.isRunning()) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        ModelDownloadBus.start("모델 준비 중…")
        startForegroundCompat(buildNotification("모델 준비 중…", indeterminate = true))

        scope.launch {
            val result = runCatching { work() }
            val error = result.exceptionOrNull()?.message
            val success = error == null
            val message = if (success) {
                "음성 모델을 준비했습니다. 이제 회의를 바로 시작할 수 있습니다."
            } else {
                error ?: "음성 모델을 준비하지 못했습니다."
            }
            ModelDownloadBus.finish(message, success)
            withContext(Dispatchers.Main) {
                ServiceCompat.stopForeground(
                    this@ModelDownloadService,
                    ServiceCompat.STOP_FOREGROUND_REMOVE
                )
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    /**
     * 핵심 모델을 먼저 받고, 이어서 화자 구분 모델을 받습니다.
     * 핵심 모델을 받지 못하면 예외를 던져 알림과 안내에 남깁니다.
     */
    private suspend fun work() {
        val store = ModelStore(applicationContext)

        if (!InternetGate.isAllowed(applicationContext)) {
            throw IllegalStateException(InternetGate.NOTICE)
        }

        if (!store.isCoreReady()) {
            publish(DownloadProgress.of("음성 인식 모델 내려받는 중", 0L, Models.core.sumOf { it.expectedBytes }))
            val ok = store.ensureFiles(Models.core) { done, total, _ ->
                publish(DownloadProgress.of("음성 인식 모델 내려받는 중", done, total))
            }
            if (!ok) {
                throw IllegalStateException(
                    "음성 인식 모델을 받지 못했습니다. 인터넷 연결을 확인한 뒤 다시 시도해 주세요."
                )
            }
        }
        // 여기서부터는 화자 구분 없이도 회의를 시작할 수 있습니다.
        ModelDownloadBus.coreReady("회의를 시작할 수 있습니다 · 화자 구분 모델 준비 중")
        publish(DownloadProgress.of("화자 구분 모델 내려받는 중", 0L, Models.speaker.expectedBytes))

        if (!store.isReady(Models.speaker)) {
            val ok = store.ensureFiles(Models.optional) { done, total, _ ->
                publish(DownloadProgress.of("화자 구분 모델 내려받는 중", done, total))
            }
            if (!ok) {
                // 화자 구분은 나중에 다시 받을 수 있으므로 회의를 막지 않습니다.
                publish(ProgressText("화자 구분 모델은 나중에 다시 받습니다", null))
            }
        }
    }

    private fun publish(text: ProgressText) {
        ModelDownloadBus.progress(text)
        val percent = text.percent
        val now = System.currentTimeMillis()
        // 알림은 1초에 한 번 정도만 새로 그립니다(너무 자주 그리면 배터리를 씁니다).
        val shown = percent?.let { (it * 100).toInt() } ?: -1
        if (shown == lastShownPercent && now - lastShownAt < 1000L) return
        lastShownPercent = shown
        lastShownAt = now
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(
            NOTIFICATION_ID,
            buildNotification(text.label, indeterminate = percent == null)
        )
    }

    private fun startForegroundCompat(notification: android.app.Notification) {
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
        )
    }

    private fun buildNotification(label: String, indeterminate: Boolean): android.app.Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_model)
            .setContentTitle("지니회의 · 모델 준비")
            .setContentText(label)
            .setStyle(NotificationCompat.BigTextStyle().bigText(label))
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        val percent = ModelDownloadBus.state.value.percent
        if (indeterminate || percent == null) {
            builder.setProgress(0, 0, true)
        } else {
            builder.setProgress(100, (percent * 100).toInt().coerceIn(0, 100), false)
        }
        return builder.build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "모델 다운로드",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "온디바이스 음성 모델을 내려받는 동안 진행률을 보여 줍니다."
                setShowBadge(false)
            }
        )
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val ACTION_ENSURE_MODELS = "com.jini.meeting.action.ENSURE_MODELS"
        private const val CHANNEL_ID = "model_download"
        private const val NOTIFICATION_ID = 4101

        /** 부족한 음성 모델을 백그라운드(포그라운드 서비스)로 받기 시작합니다. */
        fun ensureModels(context: Context) {
            start(context, Intent(context, ModelDownloadService::class.java).apply {
                action = ACTION_ENSURE_MODELS
            })
        }

        /** 핵심 모델이 아직 없을 때만 시작합니다(이미 다 받아 뒀으면 아무 일도 하지 않습니다). */
        fun ensureModelsIfNeeded(context: Context) {
            if (ModelDownloadBus.isRunning()) return
            if (ModelStore(context).isCoreReady()) return
            ensureModels(context)
        }

        private fun start(context: Context, intent: Intent) {
            if (ModelDownloadBus.isRunning()) return
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                // 안드로이드가 백그라운드 시작을 막는 경우에도 앱이 죽지 않게 안내만 남깁니다.
                ModelDownloadBus.finish(
                    "모델 다운로드를 시작하지 못했습니다: ${e.message ?: e.javaClass.simpleName}",
                    success = false
                )
            }
        }
    }
}
