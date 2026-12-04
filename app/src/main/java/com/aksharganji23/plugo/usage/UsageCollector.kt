package com.aksharganji23.plugo.usage

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Build
import android.os.Process
import com.aksharganji23.plugo.data.AppUsage

/** Why Plugo suggests restricting an app. */
data class Suggestion(val usage: AppUsage, val repeatCount: Int)

/**
 * Per-app usage for one session, read from Android's own usage records (needs "Usage access").
 * Android doesn't give normal apps exact battery % per app, so Plugo combines:
 *  - screen time (app open on screen),
 *  - background time (foreground-service time: music, sync, location… running while you're elsewhere),
 *  - background data (Wi-Fi + mobile data used while the app wasn't on screen),
 * into an estimated battery impact score.
 * Runs only when asked (end of a session, or when you open the Apps tab) – never in a loop.
 */
object UsageCollector {

    fun hasAccess(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private class Acc {
        var fg = 0L
        var fgs = 0L
        var bg = 0L
        var launches = 0
        val resumed = HashMap<String, Long>()   // activity class -> resume time
        var fgsStart = HashMap<String, Long>()  // service class -> start time
    }

    fun collect(context: Context, start: Long, end: Long): List<AppUsage> {
        if (!hasAccess(context) || end <= start) return emptyList()
        val map = HashMap<String, Acc>()
        fun acc(pkg: String) = map.getOrPut(pkg) { Acc() }

        // ---- screen time + background (foreground service) time ----
        try {
            val usm = context.getSystemService(UsageStatsManager::class.java)
            val events = usm.queryEvents(start, end)
            val e = UsageEvents.Event()
            var lastFgPkg: String? = null
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                val pkg = e.packageName ?: continue
                val cls = e.className ?: ""
                when (e.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> {
                        val a = acc(pkg)
                        if (a.resumed.isEmpty() && lastFgPkg != pkg) a.launches++
                        a.resumed[cls] = e.timeStamp
                        lastFgPkg = pkg
                    }
                    UsageEvents.Event.ACTIVITY_PAUSED, 23 /* ACTIVITY_STOPPED */ -> {
                        val a = acc(pkg)
                        a.resumed.remove(cls)?.let { a.fg += (e.timeStamp - it).coerceAtLeast(0) }
                    }
                    19 /* FOREGROUND_SERVICE_START */ -> acc(pkg).fgsStart[cls] = e.timeStamp
                    20 /* FOREGROUND_SERVICE_STOP */ -> {
                        val a = acc(pkg)
                        a.fgsStart.remove(cls)?.let { a.fgs += (e.timeStamp - it).coerceAtLeast(0) }
                    }
                }
            }
            // Still open / still running at the end of the window
            map.values.forEach { a ->
                a.resumed.values.forEach { a.fg += (end - it).coerceAtLeast(0) }
                a.fgsStart.values.forEach { a.fgs += (end - it).coerceAtLeast(0) }
                a.resumed.clear(); a.fgsStart.clear()
            }
        } catch (_: Exception) {}

        // ---- background data ----
        val pm = context.packageManager
        try {
            val nsm = context.getSystemService(NetworkStatsManager::class.java)
            for (type in intArrayOf(ConnectivityManager.TYPE_WIFI, ConnectivityManager.TYPE_MOBILE)) {
                try {
                    val stats = nsm.querySummary(type, null, start, end)
                    val b = NetworkStats.Bucket()
                    while (stats.hasNextBucket()) {
                        stats.getNextBucket(b)
                        if (b.state != NetworkStats.Bucket.STATE_DEFAULT) continue // STATE_DEFAULT = background
                        val bytes = b.rxBytes + b.txBytes
                        if (bytes <= 0 || b.uid < Process.FIRST_APPLICATION_UID) continue
                        val pkg = pm.getPackagesForUid(b.uid)?.firstOrNull() ?: continue
                        acc(pkg).bg += bytes
                    }
                    stats.close()
                } catch (_: Exception) {}
            }
        } catch (_: Exception) {}

        // ---- only real apps (with a launcher icon), plus Plugo itself ----
        val home = pm.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName
        return map.mapNotNull { (pkg, a) ->
            if (pkg == home) return@mapNotNull null
            if (pkg != context.packageName && pm.getLaunchIntentForPackage(pkg) == null) return@mapNotNull null
            val score = score(a.fg, a.fgs, a.bg)
            if (score < 0.5 && pkg != context.packageName) return@mapNotNull null
            AppUsage(pkg, label(pm, pkg), a.fg, a.fgs, a.bg, a.launches, score)
        }.sortedByDescending { it.score }.take(40)
    }

    /** Whole-phone data used on Wi-Fi and on mobile data in a time window (needs usage access); -1 if unknown. */
    fun deviceBytes(context: Context, start: Long, end: Long): Pair<Long, Long> {
        if (!hasAccess(context) || end <= start) return -1L to -1L
        val nsm = context.getSystemService(NetworkStatsManager::class.java)
        fun total(type: Int): Long = try {
            val b = nsm.querySummaryForDevice(type, null, start, end)
            b.rxBytes + b.txBytes
        } catch (_: Exception) { -1L }
        return total(ConnectivityManager.TYPE_WIFI) to total(ConnectivityManager.TYPE_MOBILE)
    }

    /** Rough battery-impact score: 1 point per screen minute, 0.4 per background minute, 0.5 per background MB. */
    fun score(fgMs: Long, fgsMs: Long, bgBytes: Long): Double =
        fgMs / 60_000.0 + fgsMs / 60_000.0 * 0.4 + bgBytes / 1_000_000.0 * 0.5

    fun label(pm: PackageManager, pkg: String): String = try {
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) {
        pkg.substringAfterLast('.')
    }

    /**
     * Apps that do a lot in the background compared with how much you actually use them.
     * Skips Plugo, ignored apps and apps you mostly use on screen.
     */
    fun suggestions(context: Context, list: List<AppUsage>, ignored: Set<String>, repeat: (String) -> Int): List<Suggestion> =
        list.filter { u ->
            u.pkg != context.packageName && u.pkg !in ignored &&
                ((u.fgsMs > 20 * 60_000 && u.fgsMs > u.fgMs * 2) ||
                    (u.bgBytes > 25_000_000 && u.fgMs < 15 * 60_000) ||
                    (u.fgsMs + u.bgBytes / 1_000_000 * 60_000 > 60 * 60_000 && u.fgMs < 10 * 60_000))
        }.take(5).map { Suggestion(it, repeat(it.pkg)) }
}
