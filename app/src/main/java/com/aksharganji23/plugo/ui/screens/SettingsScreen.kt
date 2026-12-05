package com.aksharganji23.plugo.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aksharganji23.plugo.DOCK_ITEMS
import com.aksharganji23.plugo.Perms
import com.aksharganji23.plugo.data.Db
import com.aksharganji23.plugo.data.Prefs
import com.aksharganji23.plugo.notify.MessageBank
import com.aksharganji23.plugo.notify.Notifier
import com.aksharganji23.plugo.track.TrackerService
import com.aksharganji23.plugo.ui.Accordion
import com.aksharganji23.plugo.ui.Cv
import com.aksharganji23.plugo.ui.DockPreview
import com.aksharganji23.plugo.update.UpdateState
import com.aksharganji23.plugo.update.Updater
import com.aksharganji23.plugo.usage.UsageCollector
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(resumeTick: Int, askNotifications: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val s by Prefs.settings.collectAsState()
    // Accordion: only one section open at a time.
    var open by rememberSaveable { mutableStateOf("") }
    fun toggle(name: String) { open = if (open == name) "" else name }
    val scope = rememberCoroutineScope()
    val update by Updater.state.collectAsState()
    var confirmClear by remember { mutableStateOf(false) }
    val running by TrackerService.isRunning.collectAsState()

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text("Settings", style = MaterialTheme.typography.headlineSmall)
        }
        LazyColumn(
            Modifier.fillMaxSize().navigationBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Accordion("Look", "Theme, dock transparency", "🎨", open == "look", { toggle("look") }) {
                    Text("Theme", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("System", "Light", "Dark").forEachIndexed { i, name ->
                            FilterChip(selected = s.theme == i, onClick = { Prefs.update(context) { it.copy(theme = i) } }, label = { Text(name) })
                        }
                    }
                    Text("Dock transparency · ${s.dockTransparency}%", fontWeight = FontWeight.SemiBold)
                    Slider(
                        value = s.dockTransparency.toFloat(), valueRange = 0f..85f,
                        onValueChange = { v -> Prefs.update(context) { it.copy(dockTransparency = v.roundToInt()) } },
                        colors = sliderColors()
                    )
                    DockPreview(s.dockTransparency, DOCK_ITEMS)
                }
            }
            item {
                Accordion("Notifications", "Only when needed · max ${Notifier.DAILY_CAP}/day · Tenglish", "🔔", open == "notif", { toggle("notif") }) {
                    ToggleRow("Low battery alert", "Once per session at ${s.lowLevel}%", s.lowOn) { v -> Prefs.update(context) { it.copy(lowOn = v) } }
                    if (s.lowOn) LevelSlider("Alert at", s.lowLevel, 10f..30f) { v -> Prefs.update(context) { it.copy(lowLevel = v) } }
                    ToggleRow("Critical battery (${TrackerService.CRITICAL}%)", "Comes even in quiet hours", s.criticalOn) { v -> Prefs.update(context) { it.copy(criticalOn = v) } }
                    ToggleRow("Unplug reminder", "Once per charge at ${s.unplugLevel}% – better battery health", s.unplugOn) { v -> Prefs.update(context) { it.copy(unplugOn = v) } }
                    if (s.unplugOn) LevelSlider("Remind at", s.unplugLevel, 80f..100f) { v -> Prefs.update(context) { it.copy(unplugLevel = v) } }
                    val trackerHidden = remember(resumeTick) { Notifier.trackerHidden(context) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Always-on tracking notification", fontWeight = FontWeight.SemiBold)
                            Text(
                                if (trackerHidden) "Hidden ✅ – tracking still runs in the background"
                                else "Android needs it to keep Plugo alive – you can hide it",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { Notifier.openTrackerChannelSettings(context) }) { Text(if (trackerHidden) "Show" else "Hide") }
                    }
                    ToggleRow("Session summary", "One quiet, swipe-away line each time you plug in", s.summaryOn) { v -> Prefs.update(context) { it.copy(summaryOn = v) } }
                    ToggleRow("Quiet hours 11 PM – 7 AM", "No alerts at night except critical", s.quietOn) { v -> Prefs.update(context) { it.copy(quietOn = v) } }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = {
                            if (!Perms.notifications(context)) askNotifications()
                            else Notifier.alert(context, "Plugo · test", MessageBank.pick(context, "test"), test = true)
                        }) { Text("🔔 Send test") }
                        Spacer(Modifier.width(10.dp))
                        Text("${MessageBank.count(context)} Tenglish messages", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item {
                Accordion("Apps", "Apps you need – never suggested (${s.ignored.size})", "📱", open == "apps", { toggle("apps") }) {
                    if (s.ignored.isEmpty()) {
                        Text(
                            "Inka emi ledu. Apps tab lo suggestion meedha \"Naaku kavali 👍\" nokkithe ikkada vastundi.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    s.ignored.sorted().forEach { pkg ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(UsageCollector.label(context.packageManager, pkg), modifier = Modifier.weight(1f))
                            TextButton(onClick = { Prefs.toggleIgnore(context, pkg) }) { Text("Remove") }
                        }
                    }
                }
            }
            item {
                val usage = remember(resumeTick) { UsageCollector.hasAccess(context) }
                val battery = remember(resumeTick) { Perms.batteryUnrestricted(context) }
                val notif = remember(resumeTick) { Perms.notifications(context) }
                val allOk = usage && battery && notif && running
                Accordion("Permissions", if (allOk) "All set ✅" else "Something needs attention ⚠️", "🔐", open == "perm", { toggle("perm") }) {
                    PermRow("Tracker running", running, "Start") { TrackerService.start(context) }
                    PermRow("Usage access", usage, "Allow") { Perms.openUsageAccess(context) }
                    PermRow("Not battery-optimised", battery, "Allow") { Perms.askBattery(context) }
                    PermRow("Notifications", notif, "Allow") { askNotifications() }
                    Text(
                        "Xiaomi/Realme/Vivo/Oppo: App info → Battery → \"No restrictions\" / Autostart on cheyyi, lekapothe sessions miss avvochu.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(onClick = { Perms.openAppSettings(context, context.packageName) }) { Text("Open Plugo's app info") }
                }
            }
            item {
                Accordion("Updates", "Version ${Updater.version} · checks only when you open the app", "🚀", open == "upd", { toggle("upd") }) {
                    Text(
                        when (val u = update) {
                            is UpdateState.Checking -> "Checking…"
                            is UpdateState.UpToDate -> "✅ Latest version (${Updater.version})"
                            is UpdateState.Available -> "🎉 ${u.info.tag} available – Home lo Update nokku"
                            is UpdateState.Downloading -> "Downloading ${u.info.tag}…"
                            is UpdateState.Ready -> "✅ ${u.info.tag} ready – Home lo Install nokku"
                            is UpdateState.Failed -> "⚠️ ${u.reason}"
                            else -> "Installed: ${Updater.version}"
                        }
                    )
                    Row {
                        Button(
                            onClick = { scope.launch { Updater.check(context, manual = true) } },
                            colors = ButtonDefaults.buttonColors(containerColor = Cv.colors.brandText)
                        ) { Text("Check for updates") }
                        Spacer(Modifier.width(8.dp))
                        val a = update
                        if (a is UpdateState.Available) OutlinedButton(onClick = { Updater.download(context, a.info) }) { Text("Update") }
                        if (a is UpdateState.Ready) OutlinedButton(onClick = { Updater.openInstaller(context) }) { Text("Install") }
                    }
                    Text("Updates come from GitHub Releases (${com.aksharganji23.plugo.BuildConfig.GITHUB_REPO}).",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                Accordion("Data", "Graph cleanup after ${s.cleanupDays} days · summaries kept", "🗂️", open == "data", { toggle("data") }) {
                    Text("Delete detailed graph readings after", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(7, 30, 90).forEach { d ->
                            FilterChip(selected = s.cleanupDays == d, onClick = { Prefs.update(context) { it.copy(cleanupDays = d) } }, label = { Text("$d days") })
                        }
                    }
                    Text(
                        "Session summaries (time, %, top apps) eppatiki untayi – chala chinnavi. Everything stays on your phone.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(onClick = { confirmClear = true }) { Text("Clear history", color = Cv.colors.danger) }
                }
            }
            item {
                Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Plugo ${Updater.version}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Offline · no ads · no tracking", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear all history?") },
            text = { Text("Saved sessions anni delete avtayi. Current session continue avtundi.") },
            confirmButton = { TextButton(onClick = { Db.get(context).clearAll(); confirmClear = false }) { Text("Clear", color = Cv.colors.danger) } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun sliderColors() = SliderDefaults.colors(thumbColor = Cv.colors.brandText, activeTrackColor = Cv.colors.brandText)

@Composable
private fun ToggleRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onChange, colors = SwitchDefaults.colors(checkedTrackColor = Cv.colors.brandText))
    }
}

@Composable
private fun LevelSlider(label: String, value: Int, range: ClosedFloatingPointRange<Float>, onChange: (Int) -> Unit) {
    Column {
        Text("$label: $value%", style = MaterialTheme.typography.bodySmall)
        Slider(
            value = value.toFloat(), valueRange = range,
            steps = ((range.endInclusive - range.start) / 5f).roundToInt() - 1,
            onValueChange = { onChange(it.roundToInt()) }, colors = sliderColors()
        )
    }
}

@Composable
private fun PermRow(title: String, ok: Boolean, action: String, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(if (ok) "✅" else "⚠️")
        Spacer(Modifier.width(8.dp))
        Text(title, modifier = Modifier.weight(1f))
        if (!ok) TextButton(onClick = onClick) { Text(action) }
    }
}
