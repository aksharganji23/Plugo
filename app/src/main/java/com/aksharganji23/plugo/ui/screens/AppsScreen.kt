package com.aksharganji23.plugo.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aksharganji23.plugo.Perms
import com.aksharganji23.plugo.data.AppUsage
import com.aksharganji23.plugo.data.Db
import com.aksharganji23.plugo.data.Prefs
import com.aksharganji23.plugo.notify.Fmt
import com.aksharganji23.plugo.notify.MessageBank
import com.aksharganji23.plugo.ui.Cv
import com.aksharganji23.plugo.ui.LocalDockPadding
import com.aksharganji23.plugo.ui.PCard
import com.aksharganji23.plugo.ui.SectionTitle
import com.aksharganji23.plugo.usage.Suggestion
import com.aksharganji23.plugo.usage.UsageCollector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class AppsData(val loading: Boolean, val since: Long, val list: List<AppUsage>, val suggestions: List<Suggestion>)

@Composable
fun AppsScreen(resumeTick: Int, visible: Boolean) {
    val context = LocalContext.current
    val settings by Prefs.settings.collectAsState()
    val hasAccess = remember(resumeTick) { UsageCollector.hasAccess(context) }
    val refresh = remember { mutableIntStateOf(0) }

    if (!hasAccess) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = LocalDockPadding.current),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (com.aksharganji23.plugo.ui.showRestrictedHelp(context)) item { com.aksharganji23.plugo.ui.RestrictedHelp() }
            item {
                PCard {
                    Text("📱 Usage access kavali", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Ye app screen meedha, background lo entha sepu run aindo, background lo entha data vaadindo " +
                            "Android nundi chadavadaniki idi kavali. Data phone lone untundi – ekkadiki pampadu.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = { Perms.openUsageAccess(context) }, colors = ButtonDefaults.buttonColors(containerColor = Cv.colors.brandText)) {
                        Text("Allow usage access")
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Settings lo Plugo select chesi \"Permit usage access\" on cheyyi.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        return
    }

    // Calculated only when you look at this tab (and refreshed when you come back) – never in the background.
    val data by produceState(AppsData(true, 0, emptyList(), emptyList()), visible, resumeTick, settings.ignored, refresh.intValue) {
        if (!visible && value.list.isNotEmpty()) return@produceState
        value = withContext(Dispatchers.IO) {
            val db = Db.get(context)
            val now = System.currentTimeMillis()
            val since = db.openSession()?.startMs ?: db.lastClosed()?.startMs ?: (now - 86_400_000L)
            val until = db.openSession()?.let { now } ?: db.lastClosed()?.endMs ?: now
            val list = UsageCollector.collect(context, since, until)
            AppsData(false, since, list, UsageCollector.suggestions(context, list, settings.ignored) { db.topCount(it) })
        }
    }
    val fmt = remember { SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()) }
    var sort by rememberSaveable { mutableStateOf(UsageSort.BATTERY) }
    val sorted = remember(data.list, sort) { sortUsage(data.list, sort) }
    val max = sorted.maxOfOrNull { usageMetric(it, sort) } ?: 0.0
    val totalScreen = data.list.sumOf { it.fgMs }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = LocalDockPadding.current),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (data.loading) {
            item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator(color = Cv.colors.brandText) } }
            return@LazyColumn
        }
        item {
            Text(
                "Since ${fmt.format(Date(data.since))} · estimated impact (Android doesn't share exact % per app)",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (data.suggestions.isNotEmpty()) {
            item { SectionTitle("Restrict cheyyamani suggest chestunna 👇") }
            items(data.suggestions, key = { "s_" + it.usage.pkg }) { sug -> SuggestionCard(sug, onChanged = { refresh.intValue++ }) }
        } else if (data.list.isNotEmpty()) {
            item {
                PCard {
                    Text("✅ Background lo emi suspicious ledu bro", fontWeight = FontWeight.SemiBold, color = Cv.colors.success)
                    Text("Ee session lo apps normal ga unnayi.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (data.list.isNotEmpty()) {
            item { SectionTitle("Apps · ee session") }
            item { UsageHeader(data.list, sort) { sort = it } }
            items(sorted.take(30), key = { it.pkg }) { u ->
                UsageRow(u, max, totalScreen, sort, isSelf = u.pkg == context.packageName)
            }
        } else {
            item {
                PCard { Text("Inka data ledu – konchem sepu phone vaadaka chudu 🙂", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

@Composable
private fun SuggestionCard(sug: Suggestion, onChanged: () -> Unit) {
    val context = LocalContext.current
    val u = sug.usage
    // "{time}" in the messages = how much it did in the background: time if it ran services, else data.
    val bg = if (u.fgsMs >= 5 * 60_000) Fmt.dur(u.fgsMs) else Fmt.bytes(u.bgBytes)
    PCard {
        Text(u.label, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            MessageBank.stable(context, "restrict", u.pkg, mapOf("app" to u.label, "time" to bg)),
            style = MaterialTheme.typography.bodyMedium
        )
        if (sug.repeatCount >= 2) {
            Spacer(Modifier.height(4.dp))
            Text(
                MessageBank.stable(context, "repeat", u.pkg, mapOf("app" to u.label, "n" to sug.repeatCount.toString())),
                style = MaterialTheme.typography.bodySmall, color = Cv.colors.warning, fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "📱 ${Fmt.dur(u.fgMs)} screen · ⚙️ ${Fmt.dur(u.fgsMs)} background · 📶 ${Fmt.bytes(u.bgBytes)} bg data",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        Row {
            Button(
                onClick = { Perms.openAppSettings(context, u.pkg) },
                colors = ButtonDefaults.buttonColors(containerColor = Cv.colors.danger)
            ) { Text("Restrict") }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = { Prefs.toggleIgnore(context, u.pkg); onChanged() }) { Text("Naaku kavali 👍") }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "Restrict → App info → Battery → Restricted. \"Naaku kavali\" ante Plugo malli suggest cheyyadu.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
