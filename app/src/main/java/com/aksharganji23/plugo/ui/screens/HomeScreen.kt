package com.aksharganji23.plugo.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aksharganji23.plugo.Perms
import com.aksharganji23.plugo.data.Db
import com.aksharganji23.plugo.data.Session
import com.aksharganji23.plugo.notify.Fmt
import com.aksharganji23.plugo.notify.MessageBank
import com.aksharganji23.plugo.track.TrackerService
import com.aksharganji23.plugo.ui.Cv
import com.aksharganji23.plugo.ui.HeroCard
import com.aksharganji23.plugo.ui.LocalDockPadding
import com.aksharganji23.plugo.ui.PCard
import com.aksharganji23.plugo.ui.Stat
import com.aksharganji23.plugo.update.UpdateState
import com.aksharganji23.plugo.update.Updater
import com.aksharganji23.plugo.usage.UsageCollector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class HomeData(
    val open: Session?, val last: Session?, val avgMs: Long, val avgRate: Double,
    val charge: com.aksharganji23.plugo.data.Charge? = null,
    val bands: Array<Double?> = arrayOfNulls(10)
)

@Composable
fun HomeScreen(resumeTick: Int, visible: Boolean, askNotifications: () -> Unit, openApps: () -> Unit) {
    val context = LocalContext.current
    val liveState by TrackerService.live.collectAsState()
    // If the tracker hasn't reported yet, read the battery directly once.
    val live = remember(liveState, resumeTick) {
        if (liveState.level >= 0) liveState else {
            val i = context.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
            val lvl = i?.let { it.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) * 100 / it.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1) } ?: -1
            val plugged = (i?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
            com.aksharganji23.plugo.track.Live(lvl, plugged)
        }
    }
    val changes by Db.changes.collectAsState()
    val data by produceState(HomeData(null, null, 0, 0.0), changes, resumeTick) {
        value = withContext(Dispatchers.IO) {
            val db = Db.get(context)
            val closed = db.closedSessions(30).filter { !it.partial && it.durationMs() > 30 * 60_000 }
            HomeData(
                db.openSession(), db.lastClosed(), TrackerService.averageDuration(db),
                if (closed.size >= 2) closed.map { it.drainPerHour() }.average() else 0.0,
                db.openCharge(), db.minutesPerPercentByBand()
            )
        }
    }
    // Ticks every second only while Home is on screen – nothing runs when the app is closed.
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(visible) {
        while (visible) { now.longValue = System.currentTimeMillis(); delay(1000) }
    }
    val update by Updater.state.collectAsState()
    val needNotif = remember(resumeTick) { !Perms.notifications(context) }
    val needUsage = remember(resumeTick) { !UsageCollector.hasAccess(context) }
    val needBattery = remember(resumeTick) { !Perms.batteryUnrestricted(context) }
    val restricted = remember(resumeTick) { com.aksharganji23.plugo.ui.showRestrictedHelp(context) }
    var hideSkipped by remember { mutableStateOf(com.aksharganji23.plugo.data.Prefs.getLong(context, "hide_skip") == 1L) }
    val needHide = remember(resumeTick) { !needNotif && !com.aksharganji23.plugo.notify.Notifier.trackerHidden(context) } && !hideSkipped

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = LocalDockPadding.current),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (update is UpdateState.Available || update is UpdateState.Downloading || update is UpdateState.Ready || update is UpdateState.Failed) {
            item { UpdateBanner(update) }
        }
        if (needUsage && restricted) {
            item { com.aksharganji23.plugo.ui.RestrictedHelp() }
        }
        if (needNotif || needUsage || needBattery) item { SetupCard(needNotif, needUsage, needBattery, askNotifications) }
        if (needHide && !needUsage && !needBattery) {
            item {
                PCard {
                    Text("🙈 Always-on notification hide cheyyala?", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Next screen lo switch off cheyyi – tracking background lo continue avtundi. " +
                            "Badulu prathi session ki okate quiet summary vastundi, swipe chesthe pothundi.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Row {
                        Button(
                            onClick = { com.aksharganji23.plugo.notify.Notifier.openTrackerChannelSettings(context) },
                            colors = ButtonDefaults.buttonColors(containerColor = Cv.colors.brandText)
                        ) { Text("Hide it") }
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = {
                            com.aksharganji23.plugo.data.Prefs.putLong(context, "hide_skip", 1)
                            hideSkipped = true
                        }) { Text("Keep it") }
                    }
                }
            }
        }
        item {
            val unplugAt = com.aksharganji23.plugo.data.Prefs.settings.collectAsState().value.unplugLevel
            if (live.charging) ChargingHero(live.level, data.charge, data.bands, unplugAt, now.longValue)
            else Hero(live.level, false, data.open, now.longValue)
        }
        val open = data.open
        if (open != null && !live.charging) {
            val rate = open.drainPerHour(live.level, now.longValue)
            if (data.avgRate > 0 && rate > data.avgRate * 1.5 && open.durationMs(now.longValue) > 30 * 60_000) {
                item {
                    PCard(onClick = openApps) {
                        Text(
                            MessageBank.stable(context, "fast_drain", "fd${open.id}", mapOf(
                                "rate" to Fmt.rate(rate),
                                "time" to Fmt.dur((live.level / rate * 3_600_000).toLong())
                            )),
                            fontWeight = FontWeight.SemiBold, color = Cv.colors.warning
                        )
                        Text("Tap → Apps tab lo culprits chudu", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (open != null && !live.charging) {
            item {
                // Saved split + the current connection period that isn't saved yet.
                val net by TrackerService.liveNet.collectAsState()
                val since by TrackerService.liveNetSince.collectAsState()
                val extra = if (since > 0) (now.longValue - maxOf(since, open.startMs)).coerceAtLeast(0) else 0L
                val n = open.net
                val shown = when (net) {
                    com.aksharganji23.plugo.data.Net.WIFI -> n.copy(wifiMs = n.wifiMs + extra)
                    com.aksharganji23.plugo.data.Net.MOBILE -> n.copy(mobileMs = n.mobileMs + extra)
                    com.aksharganji23.plugo.data.Net.OFF -> n.copy(offMs = n.offMs + extra)
                }
                com.aksharganji23.plugo.ui.NetSplitCard(shown, live = true)
            }
        }
        data.last?.let { last -> item { LastSessionCard(last, data.avgMs) } }
        if (data.last == null && data.open == null) {
            item {
                PCard {
                    Text("Ela pani chestundi? 🤔", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Charger teesina ventane Plugo session start chestundi, malli plug chesinappudu aapi save chestundi. " +
                            "Prathi session lo entha sepu nadichindi, entha % poyindi, ye apps ekkuva vaadayo – anni ikkade.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun Hero(level: Int, charging: Boolean, open: Session?, now: Long) {
    val fmt = remember { SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()) }
    HeroCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        charging -> "Charging ⚡"
                        open != null -> if (open.partial) "Tracking since ${fmt.format(Date(open.startMs))}" else "Unplugged ${fmt.format(Date(open.startMs))}"
                        else -> "Waiting for unplug…"
                    },
                    color = Color.White.copy(alpha = 0.9f), fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    if (open != null && !charging) clock(open.durationMs(now)) else "–",
                    color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Black
                )
                Text(
                    if (charging) "Unplug chesthe kotha session start" else "running since last charge",
                    color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall
                )
            }
            Text(if (level >= 0) "$level%" else "…", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black)
        }
        Spacer(Modifier.height(14.dp))
        LinearProgressIndicator(
            progress = { (level.coerceAtLeast(0)) / 100f },
            modifier = Modifier.fillMaxWidth().height(8.dp),
            color = Color.White, trackColor = Color.White.copy(alpha = 0.25f), drawStopIndicator = {}
        )
        if (open != null && !charging && level >= 0) {
            Spacer(Modifier.height(14.dp))
            val rate = open.drainPerHour(level, now)
            Row {
                HeroStat("Used", "${open.used(level)}%")
                HeroStat("Drain", "${Fmt.rate(rate)}%/h")
                HeroStat("Left (est.)", if (rate > 0.2) Fmt.dur((level / rate * 3_600_000).toLong()) else "–")
            }
        }
    }
}

/** Home while plugged in: how long it's been charging, speed, and time to the unplug level / full. */
@Composable
private fun ChargingHero(level: Int, c: com.aksharganji23.plugo.data.Charge?, bands: Array<Double?>, unplugAt: Int, now: Long) {
    val fmt = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }
    val speed = c?.perMinute(level, now) ?: 0.0
    val toTarget = com.aksharganji23.plugo.data.ChargeEta.minutes(level, unplugAt, speed, bands)
    val toFull = com.aksharganji23.plugo.data.ChargeEta.minutes(level, 100, speed, bands)
    HeroCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (c != null) "Charging ⚡ since ${fmt.format(Date(c.startMs))}" else "Charging ⚡",
                    color = Color.White.copy(alpha = 0.9f), fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(4.dp))
                Text(if (c != null) clock(c.durationMs(now)) else "–", color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Black)
                Text(
                    buildList {
                        if (c != null) add("🔌 ${c.plugName}")
                        if (c != null && speed > 0) add(if (c.isFast(level, now)) "⚡ fast" else "normal")
                        if (c != null) add("+${c.gained(level)}%")
                    }.joinToString(" · ").ifEmpty { "Unplug chesthe kotha session start" },
                    color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall
                )
            }
            Text(if (level >= 0) "$level%" else "…", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black)
        }
        Spacer(Modifier.height(14.dp))
        LinearProgressIndicator(
            progress = { (level.coerceAtLeast(0)) / 100f },
            modifier = Modifier.fillMaxWidth().height(8.dp),
            color = Color.White, trackColor = Color.White.copy(alpha = 0.25f), drawStopIndicator = {}
        )
        Spacer(Modifier.height(14.dp))
        Row {
            HeroStat("Speed", if (speed > 0) "${Fmt.rate(speed)}%/min" else "measuring…")
            HeroStat("To $unplugAt%", when {
                level >= unplugAt -> "done ✅"
                toTarget != null -> Fmt.dur(toTarget * 60_000)
                else -> "–"
            })
            HeroStat("To 100%", when {
                level >= 100 -> "full ✅"
                toFull != null -> Fmt.dur(toFull * 60_000)
                else -> "–"
            })
        }
        if (toFull != null && level < 100) {
            Spacer(Modifier.height(6.dp))
            Text(
                "Full by ~${fmt.format(Date(now + toFull * 60_000))}",
                color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.HeroStat(label: String, value: String) {
    Column(Modifier.weight(1f)) {
        Text(value, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall)
    }
}

private fun clock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%dh %02dm %02ds".format(s / 3600, (s % 3600) / 60, s % 60) else "%dm %02ds".format(s / 60, s % 60)
}

@Composable
private fun LastSessionCard(last: Session, avgMs: Long) {
    val context = LocalContext.current
    PCard {
        Text("Last session", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Row {
            Stat("Lasted", Fmt.dur(last.durationMs()))
            Stat("Used", "${last.used()}%")
            Stat("Drain", "${Fmt.rate(last.drainPerHour())}%/h")
        }
        if (avgMs > 0 && !last.partial) {
            val diff = last.durationMs() - avgMs
            Spacer(Modifier.height(10.dp))
            val better = diff >= 0
            Text(
                MessageBank.stable(context, if (better) "better" else "worse", "cmp${last.id}", mapOf("time" to Fmt.dur(kotlin.math.abs(diff)))),
                color = if (better) Cv.colors.success else Cv.colors.warning, fontWeight = FontWeight.SemiBold
            )
            Text("Average: ${Fmt.dur(avgMs)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SetupCard(needNotif: Boolean, needUsage: Boolean, needBattery: Boolean, askNotifications: () -> Unit) {
    val context = LocalContext.current
    PCard {
        Text("Setup – 1 minute pani 🛠️", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(10.dp))
        if (needUsage) SetupRow("📱 Usage access", "Ye app battery tinestondo chupinchadaniki") { Perms.openUsageAccess(context) }
        if (needBattery) SetupRow("🔋 Don't optimise Plugo", "Phone Plugo ni kill cheyyakunda – sessions miss avvavu") { Perms.askBattery(context) }
        if (needNotif) SetupRow("🔔 Notifications", "Low battery / unplug alerts kosam (chala takkuva vastayi)") { askNotifications() }
    }
}

@Composable
private fun SetupRow(title: String, why: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Button(onClick = onClick, colors = ButtonDefaults.buttonColors(containerColor = Cv.colors.brandText)) { Text("Allow") }
    }
}

@Composable
fun UpdateBanner(state: UpdateState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    when (state) {
        is UpdateState.Available -> PCard {
            Text(MessageBank.stable(context, "update", state.info.tag, mapOf("ver" to state.info.tag)), style = MaterialTheme.typography.titleMedium)
            val notes = Updater.plainNotes(state.info.notes)
            if (notes.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(notes.take(500), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(10.dp))
            Button(onClick = { Updater.download(context, state.info) }, colors = ButtonDefaults.buttonColors(containerColor = Cv.colors.brandText)) {
                Text("⬇️ Update")
            }
        }
        is UpdateState.Downloading -> PCard {
            Text("Downloading Plugo ${state.info.tag}…", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = Cv.colors.brandText)
        }
        is UpdateState.Ready -> PCard {
            Text("✅ Plugo ${state.info.tag} ready to install", style = MaterialTheme.typography.titleMedium)
            Text(
                "Tap → Downloads lo Plugo-${state.info.tag}.apk → Update. Nee history safe ga untundi.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Row {
                Button(onClick = { Updater.openInstaller(context) }, colors = ButtonDefaults.buttonColors(containerColor = Cv.colors.brandText)) { Text("Install") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { Updater.download(context, state.info) }) { Text("Download again") }
            }
        }
        is UpdateState.Failed -> PCard {
            Text("⚠️ ${state.reason}", color = Cv.colors.warning)
            TextButton(onClick = { scope.launch { Updater.check(context, manual = true) } }) { Text("Try again") }
        }
        else -> {}
    }
}
