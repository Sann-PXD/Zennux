package com.zenn.zennmux

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

class KeepService : Service() {
    private var lock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "run")
        else Notification.Builder(this)
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val exit = PendingIntent.getService(
            this, 1, Intent(this, KeepService::class.java).setAction("exit"), PendingIntent.FLAG_IMMUTABLE
        )
        @Suppress("DEPRECATION")
        val notification = builder.setContentTitle("Zennmux running")
            .setContentText("${Terms.sessions.size} sesi")
            .setSmallIcon(R.drawable.ic_fg)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(0, "Exit", exit)
            .build()
        startForeground(1, notification)
        release()
        if (intent?.action == "exit") {
            quit()
        } else if (intent?.getBooleanExtra("wake", false) == true) {
            lock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "zennmux:run").apply { acquire() }
        }
        return START_NOT_STICKY
    }

    private fun quit() {
        Terms.killAll()
        stopForeground(true)
        getSystemService(NotificationManager::class.java).cancel(1)
        stopSelf()
        Terms.onEmpty?.invoke()
    }

    // Aplikasi digeser dari recent: matikan semua sesi dan notif
    override fun onTaskRemoved(rootIntent: Intent?) = quit()

    private fun release() {
        lock?.let { if (it.isHeld) it.release() }
        lock = null
    }

    override fun onDestroy() {
        release()
        super.onDestroy()
    }

    companion object {
        fun channel(manager: NotificationManager) {
            if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
                NotificationChannel("run", "Zennmux", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }
}