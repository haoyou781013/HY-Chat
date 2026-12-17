package com.hy.hyrj

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder

/** 后台常驻前台服务：保持局域网/中继连接与消息接收。 */
class ChatFgs : Service() {
    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel("chat_fgs", "后台常驻", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val n = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, "chat_fgs")
                .setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle("HY聊天室")
                .setContentText("后台保持连接中")
                .setOngoing(true)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle("HY聊天室")
                .setContentText("后台保持连接中")
                .setOngoing(true)
                .build()
        }
        startForeground(1001, n)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null
}
