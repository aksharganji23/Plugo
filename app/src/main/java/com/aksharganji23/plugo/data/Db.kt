package com.aksharganji23.plugo.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** One charge-to-charge session: from unplugging to plugging in again. */
data class Session(
    val id: Long,
    val startMs: Long,
    val startLevel: Int,
    val endMs: Long?,
    val endLevel: Int?,
    val screenOnMs: Long,
    /** True when Plugo started mid-way (e.g. right after install), so the start isn't a real unplug. */
    val partial: Boolean,
    /** Battery use split by connection: time spent and % used on Wi-Fi, mobile data and offline. */
    val net: NetSplit = NetSplit()
) {
    val isOpen: Boolean get() = endMs == null
    fun durationMs(now: Long = System.currentTimeMillis()): Long = ((endMs ?: now) - startMs).coerceAtLeast(0)
    fun used(currentLevel: Int? = null): Int = (startLevel - (endLevel ?: currentLevel ?: startLevel)).coerceAtLeast(0)
    /** Average % lost per hour. */
    fun drainPerHour(currentLevel: Int? = null, now: Long = System.currentTimeMillis()): Double {
        val h = durationMs(now) / 3_600_000.0
        return if (h < 0.05) 0.0 else used(currentLevel) / h
    }
}

data class Reading(val t: Long, val level: Int)

/** Per-session Wi-Fi / mobile data / offline split. */
data class NetSplit(
    val wifiMs: Long = 0, val mobileMs: Long = 0, val offMs: Long = 0,
    val wifiUsed: Int = 0, val mobileUsed: Int = 0, val offUsed: Int = 0,
    val wifiBytes: Long = -1, val mobileBytes: Long = -1
) {
    val hasData: Boolean get() = wifiMs + mobileMs + offMs > 0
}

/** One charge: plug in → unplug. plug: 1 = wall charger (AC), 2 = USB, 4 = wireless. */
data class Charge(
    val id: Long,
    val startMs: Long,
    val startLevel: Int,
    val endMs: Long?,
    val endLevel: Int?,
    val plug: Int,
    val partial: Boolean
) {
    fun durationMs(now: Long = System.currentTimeMillis()): Long = ((endMs ?: now) - startMs).coerceAtLeast(0)
    fun gained(currentLevel: Int? = null): Int = ((endLevel ?: currentLevel ?: startLevel) - startLevel).coerceAtLeast(0)
    /** Average % gained per minute. */
    fun perMinute(currentLevel: Int? = null, now: Long = System.currentTimeMillis()): Double {
        val m = durationMs(now) / 60_000.0
        return if (m < 1.0) 0.0 else gained(currentLevel) / m
    }
    val plugName: String get() = when (plug) { 1 -> "Wall charger"; 2 -> "USB"; 4 -> "Wireless"; else -> "Charger" }
    /** Fast charging usually adds well over 1% a minute; normal chargers less. */
    fun isFast(currentLevel: Int? = null, now: Long = System.currentTimeMillis()): Boolean = perMinute(currentLevel, now) >= 1.0
}

/** Network kinds Plugo tracks. Column names in the sessions table. */
enum class Net(val col: String) { WIFI("wifi"), MOBILE("mobile"), OFF("off") }

data class AppUsage(
    val pkg: String,
    val label: String,
    val fgMs: Long,
    val fgsMs: Long,
    val bgBytes: Long,
    val launches: Int,
    val score: Double
)

/**
 * Tiny SQLite database (no Room → smaller app). Per session we keep:
 *  - one summary row (< 100 bytes),
 *  - a % reading on every 1% change (graph; auto-deleted after the cleanup period),
 *  - the top apps for that session.
 */
class Db private constructor(context: Context) : SQLiteOpenHelper(context, "plugo.db", null, 2) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE sessions(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                start_ms INTEGER NOT NULL, start_level INTEGER NOT NULL,
                end_ms INTEGER, end_level INTEGER,
                screen_on_ms INTEGER NOT NULL DEFAULT 0,
                partial INTEGER NOT NULL DEFAULT 0,
                wifi_ms INTEGER NOT NULL DEFAULT 0, mobile_ms INTEGER NOT NULL DEFAULT 0, off_ms INTEGER NOT NULL DEFAULT 0,
                wifi_used INTEGER NOT NULL DEFAULT 0, mobile_used INTEGER NOT NULL DEFAULT 0, off_used INTEGER NOT NULL DEFAULT 0,
                wifi_bytes INTEGER NOT NULL DEFAULT -1, mobile_bytes INTEGER NOT NULL DEFAULT -1)"""
        )
        db.execSQL("CREATE TABLE readings(session_id INTEGER NOT NULL, t INTEGER NOT NULL, level INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX idx_readings ON readings(session_id)")
        db.execSQL(
            """CREATE TABLE app_usage(
                session_id INTEGER NOT NULL, pkg TEXT NOT NULL, label TEXT NOT NULL,
                fg_ms INTEGER NOT NULL, fgs_ms INTEGER NOT NULL, bg_bytes INTEGER NOT NULL,
                launches INTEGER NOT NULL, score REAL NOT NULL)"""
        )
        db.execSQL("CREATE INDEX idx_usage ON app_usage(session_id)")
        createChargeTables(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createChargeTables(db)
    }

    /** v1.0.4: one row per charge (plug in → unplug) + its % readings for the graph. */
    private fun createChargeTables(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS charges(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                start_ms INTEGER NOT NULL, start_level INTEGER NOT NULL,
                end_ms INTEGER, end_level INTEGER,
                plug INTEGER NOT NULL DEFAULT 0,
                partial INTEGER NOT NULL DEFAULT 0)"""
        )
        db.execSQL("CREATE TABLE IF NOT EXISTS charge_readings(charge_id INTEGER NOT NULL, t INTEGER NOT NULL, level INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_charge_readings ON charge_readings(charge_id)")
    }

    // ---------------- charges ----------------

    fun openCharge(): Charge? = charges("SELECT * FROM charges WHERE end_ms IS NULL ORDER BY id DESC LIMIT 1").firstOrNull()

    fun lastCharge(): Charge? = charges("SELECT * FROM charges WHERE end_ms IS NOT NULL ORDER BY id DESC LIMIT 1").firstOrNull()

    fun charge(id: Long): Charge? = charges("SELECT * FROM charges WHERE id=?", id.toString()).firstOrNull()

    fun closedCharges(limit: Int = 500): List<Charge> =
        charges("SELECT * FROM charges WHERE end_ms IS NOT NULL ORDER BY id DESC LIMIT $limit")

    fun startCharge(t: Long, level: Int, plug: Int, partial: Boolean): Long {
        val id = writableDatabase.insert("charges", null, ContentValues().apply {
            put("start_ms", t); put("start_level", level); put("plug", plug); put("partial", if (partial) 1 else 0)
        })
        addChargeReading(id, t, level)
        bump()
        return id
    }

    fun endCharge(id: Long, t: Long, level: Int) {
        writableDatabase.update("charges", ContentValues().apply { put("end_ms", t); put("end_level", level) }, "id=?", arrayOf(id.toString()))
        addChargeReading(id, t, level)
        // A plug-in for a few seconds with no % gained isn't a real charge.
        charge(id)?.let { c -> if (c.gained() <= 0 && c.durationMs() < 3 * 60_000) deleteCharge(id) }
        bump()
    }

    fun setChargePlug(id: Long, plug: Int) {
        writableDatabase.update("charges", ContentValues().apply { put("plug", plug) }, "id=?", arrayOf(id.toString()))
    }

    fun addChargeReading(chargeId: Long, t: Long, level: Int) {
        writableDatabase.insert("charge_readings", null, ContentValues().apply {
            put("charge_id", chargeId); put("t", t); put("level", level)
        })
    }

    fun chargeReadings(chargeId: Long): List<Reading> {
        val out = ArrayList<Reading>()
        readableDatabase.rawQuery("SELECT t, level FROM charge_readings WHERE charge_id=? ORDER BY t", arrayOf(chargeId.toString())).use { c ->
            while (c.moveToNext()) out += Reading(c.getLong(0), c.getInt(1))
        }
        return out
    }

    fun deleteCharge(id: Long) {
        writableDatabase.delete("charges", "id=?", arrayOf(id.toString()))
        writableDatabase.delete("charge_readings", "charge_id=?", arrayOf(id.toString()))
        bump()
    }

    /**
     * Learned charging speed: average minutes per 1% for each 10% band (0–9, 10–19 … 90–99),
     * from the last charges' readings. Null where there isn't enough data yet.
     */
    fun minutesPerPercentByBand(lastCharges: Int = 20): Array<Double?> {
        val minutes = DoubleArray(10)
        val percent = IntArray(10)
        closedCharges(lastCharges).forEach { c ->
            val r = chargeReadings(c.id)
            for (i in 1 until r.size) {
                val dl = r[i].level - r[i - 1].level
                val dt = r[i].t - r[i - 1].t
                if (dl <= 0 || dt <= 0 || dt > 30 * 60_000) continue
                val band = (r[i - 1].level / 10).coerceIn(0, 9)
                minutes[band] += dt / 60_000.0
                percent[band] += dl
            }
        }
        return Array(10) { b -> if (percent[b] >= 3) minutes[b] / percent[b] else null }
    }

    private fun charges(sql: String, vararg args: String): List<Charge> {
        val out = ArrayList<Charge>()
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                out += Charge(
                    id = c.getLong(c.getColumnIndexOrThrow("id")),
                    startMs = c.getLong(c.getColumnIndexOrThrow("start_ms")),
                    startLevel = c.getInt(c.getColumnIndexOrThrow("start_level")),
                    endMs = c.getColumnIndexOrThrow("end_ms").let { if (c.isNull(it)) null else c.getLong(it) },
                    endLevel = c.getColumnIndexOrThrow("end_level").let { if (c.isNull(it)) null else c.getInt(it) },
                    plug = c.getInt(c.getColumnIndexOrThrow("plug")),
                    partial = c.getInt(c.getColumnIndexOrThrow("partial")) == 1
                )
            }
        }
        return out
    }

    // ---------------- sessions ----------------

    fun openSession(): Session? = query("SELECT * FROM sessions WHERE end_ms IS NULL ORDER BY id DESC LIMIT 1").firstOrNull()

    fun lastClosed(): Session? = query("SELECT * FROM sessions WHERE end_ms IS NOT NULL ORDER BY id DESC LIMIT 1").firstOrNull()

    fun session(id: Long): Session? = query("SELECT * FROM sessions WHERE id=?", id.toString()).firstOrNull()

    fun closedSessions(limit: Int = 500): List<Session> =
        query("SELECT * FROM sessions WHERE end_ms IS NOT NULL ORDER BY id DESC LIMIT $limit")

    fun startSession(t: Long, level: Int, partial: Boolean): Long {
        val id = writableDatabase.insert("sessions", null, ContentValues().apply {
            put("start_ms", t); put("start_level", level); put("partial", if (partial) 1 else 0)
        })
        addReading(id, t, level)
        bump()
        return id
    }

    fun endSession(id: Long, t: Long, level: Int) {
        writableDatabase.update("sessions", ContentValues().apply { put("end_ms", t); put("end_level", level) }, "id=?", arrayOf(id.toString()))
        addReading(id, t, level)
        bump()
    }

    fun addScreenOn(id: Long, ms: Long) {
        if (ms <= 0) return
        writableDatabase.execSQL("UPDATE sessions SET screen_on_ms = screen_on_ms + ? WHERE id=?", arrayOf<Any>(ms, id))
    }

    /** Adds time spent on [net] to the session. */
    fun addNetTime(id: Long, net: Net, ms: Long) {
        if (ms <= 0) return
        writableDatabase.execSQL("UPDATE sessions SET ${net.col}_ms = ${net.col}_ms + ? WHERE id=?", arrayOf<Any>(ms, id))
    }

    /** Adds battery % used while on [net]. */
    fun addNetUsed(id: Long, net: Net, pct: Int) {
        if (pct <= 0) return
        writableDatabase.execSQL("UPDATE sessions SET ${net.col}_used = ${net.col}_used + ? WHERE id=?", arrayOf<Any>(pct, id))
    }

    fun setNetBytes(id: Long, wifi: Long, mobile: Long) {
        writableDatabase.update("sessions", ContentValues().apply { put("wifi_bytes", wifi); put("mobile_bytes", mobile) }, "id=?", arrayOf(id.toString()))
    }

    fun deleteSession(id: Long) {
        val db = writableDatabase
        db.delete("sessions", "id=?", arrayOf(id.toString()))
        db.delete("readings", "session_id=?", arrayOf(id.toString()))
        db.delete("app_usage", "session_id=?", arrayOf(id.toString()))
        bump()
    }

    fun clearAll() {
        val db = writableDatabase
        db.delete("charges", "end_ms IS NOT NULL", null)
        db.execSQL("DELETE FROM charge_readings WHERE charge_id NOT IN (SELECT id FROM charges)")
        db.delete("sessions", "end_ms IS NOT NULL", null)
        db.execSQL("DELETE FROM readings WHERE session_id NOT IN (SELECT id FROM sessions)")
        db.execSQL("DELETE FROM app_usage WHERE session_id NOT IN (SELECT id FROM sessions)")
        bump()
    }

    // ---------------- readings ----------------

    fun addReading(sessionId: Long, t: Long, level: Int) {
        writableDatabase.insert("readings", null, ContentValues().apply {
            put("session_id", sessionId); put("t", t); put("level", level)
        })
    }

    fun readings(sessionId: Long): List<Reading> {
        val out = ArrayList<Reading>()
        readableDatabase.rawQuery("SELECT t, level FROM readings WHERE session_id=? ORDER BY t", arrayOf(sessionId.toString())).use { c ->
            while (c.moveToNext()) out += Reading(c.getLong(0), c.getInt(1))
        }
        return out
    }

    /** Graph readings older than [days] are deleted; the session summaries are kept forever. */
    fun cleanup(days: Int) {
        val cutoff = System.currentTimeMillis() - days * 86_400_000L
        writableDatabase.execSQL(
            "DELETE FROM charge_readings WHERE charge_id IN (SELECT id FROM charges WHERE end_ms IS NOT NULL AND end_ms < ?)",
            arrayOf<Any>(cutoff)
        )
        writableDatabase.execSQL(
            "DELETE FROM readings WHERE session_id IN (SELECT id FROM sessions WHERE end_ms IS NOT NULL AND end_ms < ?)",
            arrayOf<Any>(cutoff)
        )
    }

    // ---------------- app usage ----------------

    fun saveUsage(sessionId: Long, list: List<AppUsage>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("app_usage", "session_id=?", arrayOf(sessionId.toString()))
            list.forEach { u ->
                db.insert("app_usage", null, ContentValues().apply {
                    put("session_id", sessionId); put("pkg", u.pkg); put("label", u.label); put("fg_ms", u.fgMs)
                    put("fgs_ms", u.fgsMs); put("bg_bytes", u.bgBytes); put("launches", u.launches); put("score", u.score)
                })
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun usage(sessionId: Long): List<AppUsage> {
        val out = ArrayList<AppUsage>()
        readableDatabase.rawQuery(
            "SELECT pkg,label,fg_ms,fgs_ms,bg_bytes,launches,score FROM app_usage WHERE session_id=? ORDER BY score DESC",
            arrayOf(sessionId.toString())
        ).use { c ->
            while (c.moveToNext()) out += AppUsage(c.getString(0), c.getString(1), c.getLong(2), c.getLong(3), c.getLong(4), c.getInt(5), c.getDouble(6))
        }
        return out
    }

    /** How many of the last [n] sessions had [pkg] among their top 3 drainers. */
    fun topCount(pkg: String, n: Int = 5): Int {
        val ids = query("SELECT * FROM sessions WHERE end_ms IS NOT NULL ORDER BY id DESC LIMIT $n").map { it.id }
        return ids.count { id -> usage(id).take(3).any { it.pkg == pkg } }
    }

    // ---------------- helpers ----------------

    private fun query(sql: String, vararg args: String): List<Session> {
        val out = ArrayList<Session>()
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                out += Session(
                    id = c.getLong(c.getColumnIndexOrThrow("id")),
                    startMs = c.getLong(c.getColumnIndexOrThrow("start_ms")),
                    startLevel = c.getInt(c.getColumnIndexOrThrow("start_level")),
                    endMs = c.getColumnIndexOrThrow("end_ms").let { if (c.isNull(it)) null else c.getLong(it) },
                    endLevel = c.getColumnIndexOrThrow("end_level").let { if (c.isNull(it)) null else c.getInt(it) },
                    screenOnMs = c.getLong(c.getColumnIndexOrThrow("screen_on_ms")),
                    partial = c.getInt(c.getColumnIndexOrThrow("partial")) == 1,
                    net = NetSplit(
                        wifiMs = c.getLong(c.getColumnIndexOrThrow("wifi_ms")),
                        mobileMs = c.getLong(c.getColumnIndexOrThrow("mobile_ms")),
                        offMs = c.getLong(c.getColumnIndexOrThrow("off_ms")),
                        wifiUsed = c.getInt(c.getColumnIndexOrThrow("wifi_used")),
                        mobileUsed = c.getInt(c.getColumnIndexOrThrow("mobile_used")),
                        offUsed = c.getInt(c.getColumnIndexOrThrow("off_used")),
                        wifiBytes = c.getLong(c.getColumnIndexOrThrow("wifi_bytes")),
                        mobileBytes = c.getLong(c.getColumnIndexOrThrow("mobile_bytes"))
                    )
                )
            }
        }
        return out
    }

    companion object {
        @Volatile private var instance: Db? = null
        fun get(context: Context): Db = instance ?: synchronized(this) {
            instance ?: Db(context.applicationContext).also { instance = it }
        }

        private val _changes = MutableStateFlow(0L)
        /** Ticks whenever sessions change, so the screens refresh. */
        val changes: StateFlow<Long> = _changes
        fun bump() { _changes.value = _changes.value + 1 }
    }
}
