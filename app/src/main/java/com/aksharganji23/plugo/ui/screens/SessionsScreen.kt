package com.aksharganji23.plugo.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
    val context = LocalContext.current
    val changes by Db.changes.collectAsState()
    var openId by rememberSaveable { mutableStateOf(-1L) }
    val sessions by produceState(emptyList<Session>(), changes) {
        value = withContext(Dispatchers.IO) { Db.get(context).closedSessions() }
    }
    BackHandler(enabled = openId >= 0) { openId = -1 }

    AnimatedContent(openId, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(180)) }, label = "sessions") { id ->
        if (id >= 0) {
            SessionDetail(id, onBack = { openId = -1 })
        } else if (sessions.isEmpty()) {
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
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = LocalDockPadding.current),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item { SectionTitle("${sessions.size} charge-to-charge sessions") }
                items(sessions, key = { it.id }) { s -> SessionRow(s) { openId = s.id } }
            }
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
            item { SectionTitle("Top apps this session") }
            items(d.usage.take(10), key = { it.pkg }) { u -> UsageRow(u, d.usage.first().score) }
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

/** One app's usage with a relative impact bar. */
@Composable
fun UsageRow(u: AppUsage, maxScore: Double, isSelf: Boolean = false, trailing: (@Composable () -> Unit)? = null) {
    PCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (isSelf) "${u.label} (Plugo itself)" else u.label, fontWeight = FontWeight.SemiBold)
                Text(
                    buildList {
                        add("📱 ${Fmt.dur(u.fgMs)} screen")
                        if (u.fgsMs > 60_000) add("⚙️ ${Fmt.dur(u.fgsMs)} background")
                        if (u.bgBytes > 100_000) add("📶 ${Fmt.bytes(u.bgBytes)} bg data")
                    }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (trailing != null) { Spacer(Modifier.width(8.dp)); trailing() }
        }
        Spacer(Modifier.height(8.dp))
        val frac = if (maxScore > 0) (u.score / maxScore).toFloat().coerceIn(0.02f, 1f) else 0f
        androidx.compose.material3.LinearProgressIndicator(
            progress = { frac }, modifier = Modifier.fillMaxWidth().height(6.dp),
            color = if (isSelf) Cv.colors.success else Cv.colors.brandText,
            trackColor = MaterialTheme.colorScheme.surfaceVariant, drawStopIndicator = {}
        )
    }
}
