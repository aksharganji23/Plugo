package com.aksharganji23.plugo.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aksharganji23.plugo.data.Charge
import com.aksharganji23.plugo.data.ChargeEta
import com.aksharganji23.plugo.data.Db
import com.aksharganji23.plugo.data.Reading
import com.aksharganji23.plugo.notify.Fmt
import com.aksharganji23.plugo.notify.MessageBank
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

private data class ChargesData(val list: List<Charge>, val typicalSpeed: Double, val typical20to90: Long?)

/** Average % per minute of recent real charges (≥10% gained), or 0 when there aren't enough yet. */
private fun typicalSpeed(list: List<Charge>): Double {
    val real = list.filter { !it.partial && it.gained() >= 10 }.take(10)
    return if (real.size < 2) 0.0 else real.map { it.perMinute() }.average()
}

/** Much slower than your usual charging → probably the cable/adapter, or using the phone while charging. */
private fun isSlow(c: Charge, typical: Double): Boolean =
    typical > 0 && !c.partial && c.gained() >= 10 && c.perMinute() < typical * 0.7

private val cDay = SimpleDateFormat("EEE d MMM", Locale.getDefault())
private val cTime = SimpleDateFormat("h:mm a", Locale.getDefault())

@Composable
fun ChargeList(onOpen: (Long) -> Unit) {
    val context = LocalContext.current
    val changes by Db.changes.collectAsState()
    val data by produceState(ChargesData(emptyList(), 0.0, null), changes) {
        value = withContext(Dispatchers.IO) {
            val db = Db.get(context)
            val list = db.closedCharges()
            ChargesData(list, typicalSpeed(list), ChargeEta.typical20to90(db.minutesPerPercentByBand()))
        }
    }
    if (data.list.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(60.dp))
            Text("⚡", style = MaterialTheme.typography.headlineLarge)
            Text("Inka charges levu", style = MaterialTheme.typography.titleMedium)
            Text(
                "Plug in → unplug. Prathi charge entha sepu pattindo, entha speed tho ekkindo ikkada save avtundi.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium
            )
        }
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = LocalDockPadding.current),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (data.typical20to90 != null || data.typicalSpeed > 0) {
            item {
                PCard {
                    Text("Your usual charging", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    data.typical20to90?.let { Text("20% → 90% usually takes ${Fmt.dur(it * 60_000)}", fontWeight = FontWeight.SemiBold) }
                    if (data.typicalSpeed > 0) {
                        Text(
                            "Average speed: ${Fmt.rate(data.typicalSpeed)}% per minute",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        item { SectionTitle("${data.list.size} charges") }
        items(data.list, key = { it.id }) { c -> ChargeRow(c, isSlow(c, data.typicalSpeed)) { onOpen(c.id) } }
    }
}

@Composable
private fun ChargeRow(c: Charge, slow: Boolean, onClick: () -> Unit) {
    PCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${cDay.format(Date(c.startMs))} · ${cTime.format(Date(c.startMs))} → ${cTime.format(Date(c.endMs ?: c.startMs))}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(Fmt.dur(c.durationMs()), style = MaterialTheme.typography.headlineSmall)
                Text(
                    "${c.startLevel}% → ${c.endLevel}% · +${c.gained()}% · ${Fmt.rate(c.perMinute())}%/min",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    "🔌 ${c.plugName}" + if (c.isFast()) " · ⚡ fast" else " · normal",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (c.partial) Pill("partial", Cv.colors.warning)
                if (slow) Pill("slow", Cv.colors.danger)
            }
        }
    }
}

private data class ChargeDetailData(val c: Charge?, val readings: List<Reading>, val typical: Double)

@Composable
fun ChargeDetail(id: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    val d by produceState(ChargeDetailData(null, emptyList(), 0.0), id) {
        value = withContext(Dispatchers.IO) {
            val db = Db.get(context)
            ChargeDetailData(db.charge(id), db.chargeReadings(id), typicalSpeed(db.closedCharges(20)))
        }
    }
    val c = d.c
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = LocalDockPadding.current),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                Text(
                    if (c != null) "⚡ " + cDay.format(Date(c.startMs)) else "", style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { confirm = true }) { Text("Delete", color = Cv.colors.danger) }
            }
        }
        if (c == null) return@LazyColumn
        item {
            PCard {
                Text(Fmt.exact(c.durationMs()), style = MaterialTheme.typography.headlineLarge, color = Cv.colors.brandText)
                Text(
                    "${cTime.format(Date(c.startMs))} plugged in at ${c.startLevel}% → ${cTime.format(Date(c.endMs ?: c.startMs))} unplugged at ${c.endLevel}%",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Row {
                    Stat("Gained", "+${c.gained()}%")
                    Stat("Speed", "${Fmt.rate(c.perMinute())}%/min")
                    Stat("Charger", c.plugName)
                }
                Spacer(Modifier.height(8.dp))
                Text(if (c.isFast()) "⚡ Fast charging" else "🐢 Normal charging", fontWeight = FontWeight.SemiBold)
                if (c.partial) {
                    Text("Partial: Plugo ee charge madhyalo start aindi.", style = MaterialTheme.typography.bodySmall, color = Cv.colors.warning)
                }
                if (isSlow(c, d.typical)) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        MessageBank.stable(context, "charge_slow", "cs${c.id}", mapOf("rate" to Fmt.rate(c.perMinute()))),
                        color = Cv.colors.warning, fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Usual: ${Fmt.rate(d.typical)}%/min",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        item {
            PCard {
                Text("Battery % while charging", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                BatteryGraph(d.readings)
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Delete this charge?") },
            confirmButton = {
                TextButton(onClick = { Db.get(context).deleteCharge(id); confirm = false; onBack() }) { Text("Delete", color = Cv.colors.danger) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
        )
    }
}
