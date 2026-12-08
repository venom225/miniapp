package com.duckqueue.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

object Notifier {
    const val CH_ALERTS = "alerts"
    const val CH_SERVICE = "service"
    const val ONGOING_ID = 1
    private const val AUTH_ID = 2

    fun ensureChannels(c: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val alerts = NotificationChannel(CH_ALERTS, L.t("تنبيهات البطة", "Duck alerts"), NotificationManager.IMPORTANCE_HIGH)
        alerts.description = L.t("لما بطة تقرب دورها", "When a duck is about to reach its turn")
        alerts.enableVibration(true)
        nm.createNotificationChannel(alerts)
        val svc = NotificationChannel(CH_SERVICE, L.t("التطبيق شغال", "App running"), NotificationManager.IMPORTANCE_LOW)
        svc.description = L.t("إشعار صغير بيخلي التنبيهات توصلك فورًا", "A small notice that keeps alerts instant")
        svc.setShowBadge(false)
        nm.createNotificationChannel(svc)
    }

    private fun canNotify(c: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun openApp(c: Context): PendingIntent {
        val i = Intent(c, MainActivity::class.java)
        i.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        return PendingIntent.getActivity(c, 0, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** One alert coming from the server. */
    fun show(c: Context, id: Int, title: String, text: String) {
        if (!canNotify(c)) return
        ensureChannels(c)
        val n = NotificationCompat.Builder(c, CH_ALERTS)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text.replace("\n", "  "))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(openApp(c))
            .build()
        NotificationManagerCompat.from(c).notify(id, n)
    }

    /** The silent notice every foreground service must show. */
    fun ongoing(c: Context): android.app.Notification {
        ensureChannels(c)
        val settings = Intent(c, SettingsActivity::class.java)
        settings.flags = Intent.FLAG_ACTIVITY_NEW_TASK
        val settingsPi = PendingIntent.getActivity(c, 1, settings, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(c, CH_SERVICE)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(L.t("التنبيهات شغالة", "Alerts are on"))
            .setContentText(L.t("هتوصلك إشعارات البطط على الهاتف", "Duck alerts will reach this phone"))
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openApp(c))
            .addAction(0, L.t("الإعدادات", "Settings"), settingsPi)
            .build()
    }

    fun authLost(c: Context) {
        if (!canNotify(c)) return
        ensureChannels(c)
        val n = NotificationCompat.Builder(c, CH_ALERTS)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(L.t("سجّل دخولك تاني", "Please sign in again"))
            .setContentText(L.t("انتهت الجلسة، افتح التطبيق عشان التنبيهات ترجع.", "Your session ended. Open the app to get alerts again."))
            .setAutoCancel(true)
            .setContentIntent(openApp(c))
            .build()
        NotificationManagerCompat.from(c).notify(AUTH_ID, n)
    }
}
