package com.omarea.vtools.services

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.omarea.vtools.R
import com.omarea.vtools.popup.FloatMonitorMini

/**
 * 迷你监视器前台保活服务（对应 Scene N1 2026.12 的 KeepAliveService）。
 * 被 root 守护脚本通过 `am start-foreground-service` 拉起时，如果用户之前开着迷你监视器，
 * 会在服务里直接把悬浮窗恢复出来。
 */
class KeepAliveService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val channelId = "vtool-mini-keepalive"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (nm.getNotificationChannel(channelId) == null) {
                    val channel = NotificationChannel(channelId, "迷你监视器保活", NotificationManager.IMPORTANCE_LOW)
                    channel.setShowBadge(false)
                    channel.setSound(null, null)
                    nm.createNotificationChannel(channel)
                }
            }
            val notification = NotificationCompat.Builder(this, channelId)
                .setSmallIcon(R.drawable.linux)
                .setContentTitle("Scene 迷你监视器运行中")
                .setContentText("保持悬浮窗常驻")
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)
                .build()
            startForeground(256, notification)
        } catch (ex: Exception) {
        }

        try {
            if (FloatMonitorMini.show != true && FloatMonitorMini.isEnabled(this)) {
                FloatMonitorMini(applicationContext).showPopupWindow()
            }
        } catch (ex: Exception) {
        }
        return START_STICKY
    }

    companion object {
        @Volatile
        var running = false
    }
}
