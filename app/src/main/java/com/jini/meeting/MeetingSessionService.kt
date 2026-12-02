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
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * 회의가 도는 동안 앱을 살려 두는 포그라운드 서비스(`microphone`).
 *
 * 다른 앱으로 넘어가거나 화면이 꺼져도 마이크 녹음·음성 인식·자막 저장이 끊기지 않도록
 * [MeetingSession] 을 붙들고 있으면서, 알림바에 경과 시간과 '회의 끝내기' 버튼을 보여 줍니다.
 *
 * 녹음은 [MeetingSession] 안의 엔진이 실제로 마이크를 열기 때문에, 이 서비스가 `microphone`
 * 유형으로 선언되어 있어야 백그라운드에서도 마이크를 계속 쓸 수 있습니다.
 */
class MeetingSessionService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                MeetingSession.finish("회의를 마쳤습니다")
                stopForegroundCompat()
                stopSelf(startId)
                return START_NOT_STICKY
            }

            ACTION_START -> {
                startForegroundCompat(buildNotification())
                val started = MeetingSession.begin(applicationContext)
                if (!started) {
                    // 모델이 아직 없거나 저장 폴더를 못 만들었습니다(안내는 화면이 보여 줍니다).
                    stopForegroundCompat()
                    stopSelf(startId)
                }
                return START_NOT_STICKY
            }
        }
        stopSelf(startId)
        return START_NOT_STICKY
    }

    private fun startForegroundCompat(notification: android.app.Notification) {
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                0
            }
        )
    }

    private fun stopForegroundCompat() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    private fun buildNotification(): android.app.Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, MeetingSessionService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val startedAt = MeetingSession.currentStartedAt().takeIf { it > 0L }
            ?: System.currentTimeMillis()
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_meeting)
            .setContentTitle("지니회의 · 회의 녹음 중")
            .setContentText("자막과 녹음을 폰에 저장하고 있어요")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "자막과 녹음을 폰에 저장하고 있어요. 다른 앱을 열거나 화면을 꺼도 회의가 이어집니다."
                )
            )
            .setContentIntent(open)
            .addAction(0, "회의 끝내기", stop)
            .setUsesChronometer(true)
            .setShowWhen(true)
            .setWhen(startedAt)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "회의 녹음",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "회의가 도는 동안 알림바에 경과 시간과 끝내기 버튼을 보여 줍니다."
                setShowBadge(false)
                setSound(null, null)
            }
        )
    }

    companion object {
        private const val TAG = "MeetingService"
        private const val ACTION_START = "com.jini.meeting.action.MEETING_START"
        private const val ACTION_STOP = "com.jini.meeting.action.MEETING_STOP"
        private const val CHANNEL_ID = "meeting_session"
        private const val NOTIFICATION_ID = 4201

        /** 회의를 시작합니다(포그라운드 서비스를 띄우고 그 안에서 엔진을 켭니다). */
        fun start(context: Context): Boolean = try {
            ContextCompat.startForegroundService(
                context,
                Intent(context, MeetingSessionService::class.java).apply { action = ACTION_START }
            )
            true
        } catch (e: Exception) {
            Log.w(TAG, "회의 서비스를 시작하지 못했습니다", e)
            false
        }

        /** 회의를 끝냅니다(녹음 마무리·기록 저장은 서비스 안에서 처리합니다). */
        fun stop(context: Context) {
            val intent = Intent(context, MeetingSessionService::class.java).apply { action = ACTION_STOP }
            try {
                context.startService(intent)
            } catch (e: Exception) {
                Log.w(TAG, "회의 서비스를 멈추지 못해 직접 마무리합니다", e)
                MeetingSession.finish("회의를 마쳤습니다")
                runCatching { context.stopService(intent) }
            }
        }

        /** 이미 끝난 회의의 서비스만 조용히 내립니다(엔진이 스스로 멈췄을 때). */
        fun stopQuietly(context: Context?) {
            val app = context ?: return
            runCatching {
                app.stopService(Intent(app, MeetingSessionService::class.java))
            }
        }
    }
}
