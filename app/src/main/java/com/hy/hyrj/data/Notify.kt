package com.hy.hyrj.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.json.JSONObject
import java.io.File

/** 消息通知（对齐 Flutter 版 NotificationService 的开关与点开行为）。 */
object Notify {
    private const val CHANNEL = "messages"
    private var enabled = true

    fun isEnabled(): Boolean = enabled

    fun setEnabled(ctx: android.content.Context, v: Boolean) {
        enabled = v
        runCatching {
            val f = File(ctx.filesDir, "chat/chat_notify.json")
            f.parentFile?.mkdirs()
            f.writeText(JSONObject().put("enabled", v).toString())
        }
    }

    fun init(ctx: Context) {
        val f = File(ctx.filesDir, "chat/chat_notify.json")
        if (f.isFile) {
            runCatching {
                val o = JSONObject(f.readText())
                enabled = o.optBoolean("enabled", true)
            }
        }
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "消息", NotificationManager.IMPORTANCE_HIGH)
            )
        }
    }

    fun granted(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
                ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED

    fun show(ctx: Context, title: String, body: String, peerId: String) {
        if (!enabled || !granted(ctx)) return
        val intent = Intent(ctx, com.hy.hyrj.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_peer", peerId)
        }
        val pi = PendingIntent.getActivity(
            ctx, peerId.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching {
            NotificationManagerCompat.from(ctx).notify(peerId.hashCode(), n)
        }
    }
}
