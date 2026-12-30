package com.zenn.zennmux

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

class KeepService : Service() {
    private var lock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel("run", "Zennmux", NotificationManager.IMPORTANCE_LOW))
            Notification.Builder(this, "run")
        } else Notification.Builder(this)
        startForeground(1, builder.setContentTitle("Zennmux running").setSmallIcon(R.drawable.ic_fg).build())
        release()
        if (intent?.getBooleanExtra("wake", false) == true) {
            lock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "zennmux:run").apply { acquire() }
        }
        return START_NOT_STICKY
    }

    private fun release() {
        lock?.let { if (it.isHeld) it.release() }
        lock = null
    }

    override fun onDestroy() {
        release()
        super.onDestroy()
    }
}