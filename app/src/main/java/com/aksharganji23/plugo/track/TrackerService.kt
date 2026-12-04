package com.aksharganji23.plugo.track

import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.aksharganji23.plugo.data.Db
import com.aksharganji23.plugo.data.Prefs
import com.aksharganji23.plugo.notify.Fmt
import com.aksharganji23.plugo.notify.MessageBank
import com.aksharganji23.plugo.notify.Notifier
import com.aksharganji23.plugo.usage.UsageCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.Executors

/** Live battery state for the Home screen. */
data class Live(val level: Int = -1, val charging: Boolean = false, val tempC: Float = 0f)

/**
 * The whole tracker. It never polls and never sets timers: it only wakes up when Android
 * tells it something happened – plug in, unplug, screen on/off, or a 1% battery change.
 * Per-app usage is calculated once, when you plug in (end of the session).
 */
class TrackerService : Service() {

    private val io = Executors.newSingleThreadExecutor()
    private var lastLevel = -1
    private var lastCharging: Boolean? = null
    private var screenOnSince = 0L

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_BATTERY_CHANGED -> onBattery(intent)
                Intent.ACTION_SCREEN_ON -> io.execute { screenOnSince = System.currentTimeMillis() }
                Intent.ACTION_SCREEN_OFF -> io.execute { flushScreen() }
                // Plug events: the battery broadcast follows right after, but handle them straight away too.
                Intent.ACTION_POWER_CONNECTED, Intent.ACTION_POWER_DISCONNECTED -> {
                    registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { sticky ->
                        val charging = intent.action == Intent.ACTION_POWER_CONNECTED
                        onBattery(sticky, forceCharging = charging)
                    }
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        Notifier.createChannels(this)
        val n = Notifier.trackerNotification(this, Db.get(this).openSession()?.startMs, currentLevel(), false)
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(Notifier.ID_TRACKER, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(Notifier.ID_TRACKER, n)
            }
        } catch (e: Exception) {
            // Android refused (rare: started from the background on a strict OEM). Try again next app open.
            stopSelf()
            return
        }
        running.value = true
        val pm = getSystemService(PowerManager::class.java)
        if (pm.isInteractive) screenOnSince = System.currentTimeMillis()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        running.value = false
        try { unregisterReceiver(receiver) } catch (_: Exception) {}
        io.execute { flushScreen() }
        io.shutdown()
        super.onDestroy()
    }

    private fun currentLevel(): Int =
        getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)

    private fun onBattery(intent: Intent, forceCharging: Boolean? = null) {
        val raw = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        if (raw < 0) return
        val level = raw * 100 / scale
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val charging = forceCharging ?: plugged
        val temp = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
        live.value = Live(level, charging, temp)
        // BATTERY_CHANGED also fires for tiny voltage/temperature changes – ignore those.
        if (level == lastLevel && charging == lastCharging) return
        val stateChanged = charging != lastCharging
        lastLevel = level
        lastCharging = charging
        io.execute { handle(level, charging, stateChanged) }
    }

    /** Runs on the single background thread. */
    private fun handle(level: Int, charging: Boolean, stateChanged: Boolean) {
        val db = Db.get(this)
        val now = System.currentTimeMillis()
        var open = db.openSession()
        val knownBefore = Prefs.getLong(this, "last_plugged", -1L) // -1 unknown, 0 unplugged, 1 plugged
        Prefs.putLong(this, "last_plugged", if (charging) 1 else 0)

        if (charging) {
            if (open != null) {
                endSession(open.id, now, level)
                open = null
            }
            if (stateChanged) Prefs.putLong(this, "charge_start", now)
            checkUnplugAlert(level)
        } else {
            if (open == null) {
                // A real unplug if we saw it plugged before; otherwise Plugo started mid-way.
                val partial = knownBefore != 1L
                val id = db.startSession(now, level, partial)
                if (getSystemService(PowerManager::class.java).isInteractive) screenOnSince = now
                open = db.session(id)
            } else if (!stateChanged) {
                db.addReading(open.id, now, level)
                Db.bump()
            }
            open?.let { checkLowAlerts(it.id, level, it) }
        }
        updateNotification(open?.startMs, level, charging)
    }

    private fun flushScreen() {
        val since = screenOnSince
        if (since == 0L) return
        screenOnSince = 0L
        val open = Db.get(this).openSession() ?: return
        val from = maxOf(since, open.startMs)
        Db.get(this).addScreenOn(open.id, System.currentTimeMillis() - from)
    }

    private fun endSession(id: Long, now: Long, level: Int) {
        flushScreen()
        val db = Db.get(this)
        db.endSession(id, now, level)
        val s = db.session(id) ?: return
        // Per-app usage – calculated once, here.
        try {
            db.saveUsage(id, UsageCollector.collect(this, s.startMs, now))
        } catch (_: Exception) {}
        db.cleanup(Prefs.settings.value.cleanupDays)
        Db.bump()
        if (Prefs.settings.value.summaryOn && !s.partial && s.durationMs() > 30 * 60_000) {
            val avg = averageDuration(db, exclude = id)
            val cat = when {
                avg <= 0 -> "summary_normal"
                s.durationMs() > avg * 1.15 -> "summary_good"
                s.durationMs() < avg * 0.85 -> "summary_bad"
                else -> "summary_normal"
            }
            val text = MessageBank.pick(this, cat, vars(s, level))
            Notifier.alert(this, "Plugo · session done", text)
        }
    }

    private fun vars(s: com.aksharganji23.plugo.data.Session, level: Int) = mapOf(
        "pct" to level.toString(),
        "time" to Fmt.dur(s.durationMs()),
        "used" to s.used(level).toString(),
        "rate" to Fmt.rate(s.drainPerHour(level))
    )

    private fun checkLowAlerts(sessionId: Long, level: Int, s: com.aksharganji23.plugo.data.Session) {
        val set = Prefs.settings.value
        if (set.criticalOn && level <= CRITICAL && Prefs.getLong(this, "crit_sent") != sessionId) {
            if (Notifier.alert(this, "Plugo · $level% 🚨", MessageBank.pick(this, "critical", vars(s, level)), urgent = true)) {
                Prefs.putLong(this, "crit_sent", sessionId)
                Prefs.putLong(this, "low_sent", sessionId)
            }
        } else if (set.lowOn && level <= set.lowLevel && level > CRITICAL && Prefs.getLong(this, "low_sent") != sessionId) {
            if (Notifier.alert(this, "Plugo · $level% 🔋", MessageBank.pick(this, "low", vars(s, level)))) {
                Prefs.putLong(this, "low_sent", sessionId)
            }
        }
    }

    private fun checkUnplugAlert(level: Int) {
        val set = Prefs.settings.value
        val chargeId = Prefs.getLong(this, "charge_start")
        if (!set.unplugOn || level < set.unplugLevel || Prefs.getLong(this, "unplug_sent") == chargeId) return
        if (Notifier.alert(this, "Plugo · $level% ⚡", MessageBank.pick(this, "unplug", mapOf("pct" to level.toString())))) {
            Prefs.putLong(this, "unplug_sent", chargeId)
        }
    }

    private fun updateNotification(since: Long?, level: Int, charging: Boolean) {
        getSystemService(NotificationManager::class.java)
            .notify(Notifier.ID_TRACKER, Notifier.trackerNotification(this, since, level, charging))
    }

    companion object {
        const val CRITICAL = 5

        private val running = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = running

        val live = MutableStateFlow(Live())

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, TrackerService::class.java))
            } catch (_: Exception) {}
        }

        /** Average length of real (non-partial) sessions, or 0 if there aren't enough yet. */
        fun averageDuration(db: Db, exclude: Long? = null): Long {
            val list = db.closedSessions(30).filter { !it.partial && it.id != exclude && it.durationMs() > 30 * 60_000 }
            return if (list.size < 2) 0 else list.sumOf { it.durationMs() } / list.size
        }
    }
}

/** Restarts tracking after a reboot or an app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            TrackerService.start(context)
        }
    }
}
