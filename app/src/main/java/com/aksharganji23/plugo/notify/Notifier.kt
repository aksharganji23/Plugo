package com.aksharganji23.plugo.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.aksharganji23.plugo.MainActivity
import com.aksharganji23.plugo.R
import com.aksharganji23.plugo.data.Prefs
import java.util.Calendar

/**
 * Plugo's notifications. Rules:
 *  - at most [DAILY_CAP] alerts per day,
 *  - nothing between 11 PM and 7 AM (quiet hours) except critical battery,
 *  - the tracker's own notification is silent, minimised and has no status-bar icon.
 */
object Notifier {
    const val CH_TRACKER = "tracker"
    const val CH_ALERTS = "alerts"
    const val CH_UPDATES = "updates"
    const val CH_SUMMARY = "summary"

    const val ID_TRACKER = 1
    const val ID_ALERT = 2
    const val ID_UPDATE = 3
    const val ID_SUMMARY = 4

    const val DAILY_CAP = 3

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_TRACKER, "Background tracking (silent)", NotificationManager.IMPORTANCE_MIN).apply {
                description = "Keeps Plugo tracking. Silent and hidden – you can collapse it."
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_ALERTS, "Battery alerts", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Low battery, unplug reminder, critical battery – only when needed."
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_SUMMARY, "Session summary", NotificationManager.IMPORTANCE_LOW).apply {
                description = "One quiet, swipe-away line when you plug in: how long the battery lasted."
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_UPDATES, "App updates", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown only after you tap Update."
                setShowBadge(false)
            }
        )
    }

    fun canPost(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun openApp(context: Context, tab: Int = 0): PendingIntent = PendingIntent.getActivity(
        context, 100 + tab,
        Intent(context, MainActivity::class.java).putExtra("tab", tab).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    /** The silent "tracking" notification: a chronometer counts up from the unplug time without any updates from us. */
    fun trackerNotification(context: Context, since: Long?, level: Int, charging: Boolean): Notification {
        val b = Notification.Builder(context, CH_TRACKER)
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(since != null && !charging)
            .setContentIntent(openApp(context))
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(Notification.VISIBILITY_SECRET)
        if (charging || since == null) {
            b.setContentTitle("Plugo · charging $level% ⚡").setContentText("Unplug chesthe session start avtundi")
        } else {
            b.setContentTitle("Plugo · $level%").setContentText("Last charge nundi running")
                .setWhen(since).setUsesChronometer(true)
        }
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_DEFERRED)
        return b.build()
    }

    private fun quietNow(): Boolean {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return h >= 23 || h < 7
    }

    private fun todayKey(): Long {
        val c = Calendar.getInstance()
        return c.get(Calendar.YEAR) * 1000L + c.get(Calendar.DAY_OF_YEAR)
    }

    /**
     * Posts a battery alert if the rules allow it. Returns true when shown.
     * @param urgent critical battery: ignores quiet hours (still counts towards the daily cap, but may exceed it).
     */
    fun alert(context: Context, title: String, text: String, urgent: Boolean = false, test: Boolean = false): Boolean {
        if (!canPost(context)) return false
        val s = Prefs.settings.value
        if (!test) {
            if (!urgent && s.quietOn && quietNow()) return false
            val day = todayKey()
            val sameDay = Prefs.getLong(context, "cap_day") == day
            val count = if (sameDay) Prefs.getLong(context, "cap_count") else 0L
            if (!urgent && count >= DAILY_CAP) return false
            Prefs.putLong(context, "cap_day", day)
            Prefs.putLong(context, "cap_count", count + 1)
        }
        val n = Notification.Builder(context, CH_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .setCategory(if (urgent) Notification.CATEGORY_ALARM else Notification.CATEGORY_REMINDER)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ID_ALERT, n)
        return true
    }

    /** True when the user has hidden the always-on tracking notification (channel turned off). */
    fun trackerHidden(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java).getNotificationChannel(CH_TRACKER)?.importance ==
            NotificationManager.IMPORTANCE_NONE

    /** Opens Android's settings for the tracking notification, where one switch hides it. Tracking keeps running. */
    fun openTrackerChannelSettings(context: Context) {
        val i = Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, CH_TRACKER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { context.startActivity(i) } catch (_: Exception) {
            try {
                context.startActivity(
                    Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) {}
        }
    }

    /**
     * The one-per-session line when you plug in. Quiet (no sound), swipe-away, replaces the previous one,
     * and doesn't count towards the daily alert limit.
     */
    fun summary(context: Context, title: String, text: String) {
        if (!canPost(context)) return
        val n = Notification.Builder(context, CH_SUMMARY)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(openApp(context, 1))
            .setAutoCancel(true)
            .setOngoing(false)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ID_SUMMARY, n)
    }

    fun update(context: Context, title: String, text: String, intent: PendingIntent) {
        if (!canPost(context)) return
        val n = Notification.Builder(context, CH_UPDATES)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(intent)
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ID_UPDATE, n)
    }
}

/** Formatting helpers shared by notifications and screens. */
object Fmt {
    fun dur(ms: Long): String {
        val totalMin = (ms / 60_000).coerceAtLeast(0)
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h >= 24 -> "${h / 24}d ${h % 24}h"
            h > 0 -> "${h}h ${m}m"
            else -> "${m}m"
        }
    }

    /** Exact time: "1h 05m 12s", "41m 23s", "38s". */
    fun exact(ms: Long): String {
        val t = (ms / 1000).coerceAtLeast(0)
        val h = t / 3600; val m = (t % 3600) / 60; val sec = t % 60
        return when {
            h > 0 -> String.format(java.util.Locale.US, "%dh %02dm %02ds", h, m, sec)
            m > 0 -> String.format(java.util.Locale.US, "%dm %02ds", m, sec)
            else -> "${sec}s"
        }
    }

    fun rate(r: Double): String = if (r <= 0.0) "–" else String.format(java.util.Locale.US, "%.1f", r)

    fun bytes(b: Long): String = when {
        b >= 1_000_000_000 -> String.format(java.util.Locale.US, "%.1f GB", b / 1e9)
        b >= 1_000_000 -> String.format(java.util.Locale.US, "%.0f MB", b / 1e6)
        b >= 1_000 -> String.format(java.util.Locale.US, "%.0f KB", b / 1e3)
        else -> "$b B"
    }
}
