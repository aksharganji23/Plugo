package com.aksharganji23.plugo.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Settings the user sees (snapshot, so Compose can observe one value). */
data class Settings(
    val theme: Int = 0,               // 0 system, 1 light, 2 dark
    val dockTransparency: Int = 35,   // 0 solid … 85 see-through
    val lowOn: Boolean = true,
    val lowLevel: Int = 15,
    val criticalOn: Boolean = true,
    val unplugOn: Boolean = true,
    val unplugLevel: Int = 90,
    val summaryOn: Boolean = true,
    val quietOn: Boolean = true,
    val cleanupDays: Int = 30,
    val ignored: Set<String> = emptySet()
)

/** Small key-value store (SharedPreferences – no DataStore dependency). */
object Prefs {
    private const val FILE = "plugo"
    private lateinit var store: SharedPreferences
    private val _settings = MutableStateFlow(Settings())
    val settings: StateFlow<Settings> = _settings

    fun init(context: Context) {
        if (::store.isInitialized) return
        store = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        // v1.0.3: the session summary replaces the always-on notification, so switch it on once for existing installs.
        if (!store.getBoolean("mig_103", false)) {
            store.edit().putBoolean("summary_on", true).putBoolean("mig_103", true).apply()
        }
        _settings.value = read()
    }

    fun sp(context: Context): SharedPreferences { init(context); return store }

    private fun read() = Settings(
        theme = store.getInt("theme", 0),
        dockTransparency = store.getInt("dock_t", 35),
        lowOn = store.getBoolean("low_on", true),
        lowLevel = store.getInt("low_level", 15),
        criticalOn = store.getBoolean("crit_on", true),
        unplugOn = store.getBoolean("unplug_on", true),
        unplugLevel = store.getInt("unplug_level", 90),
        summaryOn = store.getBoolean("summary_on", true),
        quietOn = store.getBoolean("quiet_on", true),
        cleanupDays = store.getInt("cleanup_days", 30),
        ignored = store.getStringSet("ignored", emptySet())!!.toSet()
    )

    fun update(context: Context, change: (Settings) -> Settings) {
        init(context)
        val s = change(_settings.value)
        store.edit()
            .putInt("theme", s.theme).putInt("dock_t", s.dockTransparency)
            .putBoolean("low_on", s.lowOn).putInt("low_level", s.lowLevel)
            .putBoolean("crit_on", s.criticalOn)
            .putBoolean("unplug_on", s.unplugOn).putInt("unplug_level", s.unplugLevel)
            .putBoolean("summary_on", s.summaryOn).putBoolean("quiet_on", s.quietOn)
            .putInt("cleanup_days", s.cleanupDays).putStringSet("ignored", s.ignored)
            .apply()
        _settings.value = s
    }

    fun toggleIgnore(context: Context, pkg: String) =
        update(context) { it.copy(ignored = if (pkg in it.ignored) it.ignored - pkg else it.ignored + pkg) }

    // -------- internal state (not shown in Settings) --------
    fun getLong(context: Context, key: String, def: Long = 0L) = sp(context).getLong(key, def)
    fun putLong(context: Context, key: String, v: Long) = sp(context).edit().putLong(key, v).apply()
    fun getString(context: Context, key: String): String? = sp(context).getString(key, null)
    fun putString(context: Context, key: String, v: String?) = sp(context).edit().putString(key, v).apply()
}
