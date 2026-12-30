package com.zenn.zennmux

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder

class KeepService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel("run", "Zennmux", NotificationManager.IMPORTANCE_LOW))
            Notification.Builder(this, "run")
        } else Notification.Builder(this)
        startForeground(1, builder.setContentTitle("Zennmux running").setSmallIcon(R.drawable.ic_zennmux_logo).build())
        return START_NOT_STICKY
    }
}