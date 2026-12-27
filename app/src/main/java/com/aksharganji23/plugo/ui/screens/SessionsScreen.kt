package com.aksharganji23.plugo.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aksharganji23.plugo.data.AppUsage
import com.aksharganji23.plugo.data.Db
import com.aksharganji23.plugo.data.Reading
import com.aksharganji23.plugo.data.Session
import com.aksharganji23.plugo.notify.Fmt
import com.aksharganji23.plugo.ui.BatteryGraph
import com.aksharganji23.plugo.ui.Cv
import com.aksharganji23.plugo.ui.LocalDockPadding
import com.aksharganji23.plugo.ui.PCard
import com.aksharganji23.plugo.ui.Pill
import com.aksharganji23.plugo.ui.SectionTitle
import com.aksharganji23.plugo.ui.Stat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SessionsScreen() {
    // 0 = battery sessions (unplug → plug in), 1 = charges (plug in → unplug)
    var mode by rememberSaveable { mutableStateOf(0) }
    var openId by rememberSaveable { mutableStateOf(-1L) }
    var openChargeId by rememberSaveable { mutableStateOf(-1L) }
    BackHandler(enabled = openId >= 0 || openChargeId >= 0) { openId = -1; openChargeId = -1 }

    val screen = when {
        openId >= 0 -> "s$openId"
        openChargeId >= 0 -> "c$openChargeId"
        else -> "list$mode"
    }
    AnimatedContent(screen, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(180)) }, label = "sessions") { key ->
        when {
            key.startsWith("s") -> SessionDetail(key.drop(1).toLong(), onBack = { openId = -1 })
            key.startsWith("c") -> ChargeDetail(key.drop(1).toLong(), onBack = { openChargeId = -1 })
            else -> Column(Modifier.fillMaxSize()) {
                androidx.compose.foundation.layout.Row(
                    Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    androidx.compose.material3.FilterChip(selected = mode == 0, onClick = { mode = 0 }, label = { Text("🔋 Battery sessions") })
                    androidx.compose.material3.FilterChip(selected = mode == 1, onClick = { mode = 1 }, label = { Text("⚡ Charging") })
                }
                Box(Modifier.weight(1f)) {
                    if (mode == 0) SessionList { openId = it } else ChargeList { openChargeId = it }
                }
            }
        }
    }
}

@Composable
private fun SessionList(onOpen: (Long) -> Unit) {
    val context = LocalContext.current
    val changes by Db.changes.collectAsState()
    val sessions by produceState(emptyList<Session>(), changes) {
        value = withContext(Dispatchers.IO) { Db.get(context).closedSessions() }
    }
    if (sessions.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(60.dp))
            Text("📋", style = MaterialTheme.typography.headlineLarge)
            Text("Inka sessions levu", style = MaterialTheme.typography.titleMedium)
            Text(
                "Charge → unplug → malli charge. Prathi cycle ikkada save avtundi.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium
            )
        }
    } else {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = LocalDockPadding.current),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { SectionTitle("${sessions.size} charge-to-charge sessions") }
            items(sessions, key = { it.id }) { s -> SessionRow(s) { onOpen(s.id) } }
        }
    }
}

private val dayFmt = SimpleDateFormat("EEE d MMM", Locale.getDefault())
private val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault())

@Composable
private fun SessionRow(s: Session, onClick: () -> Unit) {
    PCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${dayFmt.format(Date(s.startMs))} · ${timeFmt.format(Date(s.startMs))} → ${timeFmt.format(Date(s.endMs ?: s.startMs))}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(Fmt.dur(s.durationMs()), style = MaterialTheme.typography.headlineSmall)
                Text(
                    "${s.startLevel}% → ${s.endLevel}% · ${s.used()}% used · ${Fmt.rate(s.drainPerHour())}%/h",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (s.net.hasData) {
                    Text(
                        "📶 Wi-Fi ${s.net.wifiUsed}% · 📱 Mobile ${s.net.mobileUsed}%" + if (s.net.offUsed > 0) " · ✈️ ${s.net.offUsed}%" else "",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (s.partial) Pill("partial", Cv.colors.warning)
        }
    }
}

private data class Detail(val s: Session?, val readings: List<Reading>, val usage: List<AppUsage>)

@Composable
private fun SessionDetail(id: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    var sort by rememberSaveable { mutableStateOf(UsageSort.BATTERY) }
    val d by produceState(Detail(null, emptyList(), emptyList()), id) {
        value = withContext(Dispatchers.IO) {
            val db = Db.get(context)
            Detail(db.session(id), db.readings(id), db.usage(id))
        }
    }
    val s = d.s
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = LocalDockPadding.current),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                Text(
                    if (s != null) dayFmt.format(Date(s.startMs)) else "", style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { confirm = true }) { Text("Delete", color = Cv.colors.danger) }
            }
        }
        if (s == null) return@LazyColumn
        item {
            PCard {
                Text(Fmt.dur(s.durationMs()), style = MaterialTheme.typography.headlineLarge, color = Cv.colors.brandText)
                Text(
                    "${timeFmt.format(Date(s.startMs))} unplugged at ${s.startLevel}% → ${timeFmt.format(Date(s.endMs ?: s.startMs))} plugged at ${s.endLevel}%",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Row {
                    Stat("Used", "${s.used()}%")
                    Stat("Drain", "${Fmt.rate(s.drainPerHour())}%/h")
                    Stat("Screen on", if (s.screenOnMs > 0) Fmt.dur(s.screenOnMs) else "–")
                }
                if (s.partial) {
                    Spacer(Modifier.height(8.dp))
                    Text("Partial: Plugo ee session madhyalo start aindi.", style = MaterialTheme.typography.bodySmall, color = Cv.colors.warning)
                }
            }
        }
        if (s.net.hasData) item { com.aksharganji23.plugo.ui.NetSplitCard(s.net) }
        item {
            PCard {
                Text("Battery %", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                BatteryGraph(d.readings)
            }
        }
        if (d.usage.isNotEmpty()) {
            item { SectionTitle("Apps this session") }
            item { UsageHeader(d.usage, sort) { sort = it } }
            val sorted = sortUsage(d.usage, sort)
            val max = sorted.maxOfOrNull { usageMetric(it, sort) } ?: 0.0
            val total = d.usage.sumOf { it.fgMs }
            items(sorted.take(30), key = { it.pkg }) { u -> UsageRow(u, max, total, sort) }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Delete this session?") },
            confirmButton = {
                TextButton(onClick = { Db.get(context).deleteSession(id); confirm = false; onBack() }) { Text("Delete", color = Cv.colors.danger) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
        )
    }
}

/** How the app list is ordered. */
enum class UsageSort(val label: String) { BATTERY("Battery"), SCREEN("Screen time"), BACKGROUND("Background"), DATA("Data") }

fun usageMetric(u: AppUsage, sort: UsageSort): Double = when (sort) {
    UsageSort.BATTERY -> u.score
    UsageSort.SCREEN -> u.fgMs.toDouble()
    UsageSort.BACKGROUND -> u.fgsMs.toDouble()
    UsageSort.DATA -> u.bgBytes.toDouble()
}

fun sortUsage(list: List<AppUsage>, sort: UsageSort): List<AppUsage> =
    list.sortedByDescending { usageMetric(it, sort) }.filter { sort == UsageSort.BATTERY || usageMetric(it, sort) > 0 }

/** Sort switch + total screen time, shown above an app list. */
@Composable
fun UsageHeader(list: List<AppUsage>, sort: UsageSort, onSort: (UsageSort) -> Unit) {
    val totalScreen = list.sumOf { it.fgMs }
    Column {
        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(UsageSort.entries.toList()) { s ->
                androidx.compose.material3.FilterChip(selected = s == sort, onClick = { onSort(s) }, label = { Text(s.label) })
            }
        }
        if (totalScreen > 0) {
            Text(
                "📱 Total screen time: ${Fmt.exact(totalScreen)}",
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 6.dp, top = 4.dp)
            )
        }
    }
}

/** One app's usage: exact screen time, opens, share of screen time, background time and data, with a bar for the chosen sort. */
@Composable
fun UsageRow(
    u: AppUsage, maxValue: Double, totalScreenMs: Long, sort: UsageSort = UsageSort.BATTERY,
    isSelf: Boolean = false, trailing: (@Composable () -> Unit)? = null
) {
    PCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (isSelf) "${u.label} (Plugo itself)" else u.label, fontWeight = FontWeight.SemiBold)
                Text(
                    buildList {
                        add("📱 ${Fmt.exact(u.fgMs)} screen")
                        if (u.launches > 0) add("opened ${u.launches}×")
                        if (totalScreenMs > 0 && u.fgMs > 0) add("${(u.fgMs * 100 / totalScreenMs).coerceAtLeast(1L)}% of screen time")
                    }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val bg = buildList {
                    if (u.fgsMs > 0) add("⚙️ ${Fmt.exact(u.fgsMs)} background")
                    if (u.bgBytes > 0) add("📶 ${Fmt.bytes(u.bgBytes)} bg data")
                }
                if (bg.isNotEmpty()) {
                    Text(bg.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (trailing != null) { Spacer(Modifier.width(8.dp)); trailing() }
        }
        Spacer(Modifier.height(8.dp))
        val v = usageMetric(u, sort)
        val frac = if (maxValue > 0) (v / maxValue).toFloat().coerceIn(0.02f, 1f) else 0f
        androidx.compose.material3.LinearProgressIndicator(
            progress = { frac }, modifier = Modifier.fillMaxWidth().height(6.dp),
            color = if (isSelf) Cv.colors.success else when (sort) {
                UsageSort.SCREEN -> Cv.colors.brandText
                UsageSort.BACKGROUND -> Cv.colors.warning
                UsageSort.DATA -> MaterialTheme.colorScheme.tertiary
                UsageSort.BATTERY -> Cv.colors.brandText
            },
            trackColor = MaterialTheme.colorScheme.surfaceVariant, drawStopIndicator = {}
        )
    }
}
