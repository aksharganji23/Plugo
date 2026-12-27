package com.aksharganji23.plugo

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aksharganji23.plugo.data.Prefs
import com.aksharganji23.plugo.track.TrackerService
import com.aksharganji23.plugo.ui.DockItem
import com.aksharganji23.plugo.ui.FloatingDock
import com.aksharganji23.plugo.ui.LocalDockPadding
import com.aksharganji23.plugo.ui.PlugoTheme
import com.aksharganji23.plugo.ui.dockSpace
import com.aksharganji23.plugo.ui.screens.AppsScreen
import com.aksharganji23.plugo.ui.screens.HomeScreen
import com.aksharganji23.plugo.ui.screens.SessionsScreen
import com.aksharganji23.plugo.ui.screens.SettingsScreen
import com.aksharganji23.plugo.update.Updater
import kotlinx.coroutines.launch

val DOCK_ITEMS = listOf(
    DockItem("Home", Icons.Default.Home),
    DockItem("Sessions", Icons.Default.DateRange),
    DockItem("Apps", Icons.Default.Search)
)

/** Permission helpers. */
object Perms {
    fun notifications(c: Context) = Build.VERSION.SDK_INT < 33 ||
        c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun batteryUnrestricted(c: Context) =
        c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)

    fun openUsageAccess(c: Context) {
        com.aksharganji23.plugo.data.Prefs.putLong(c, "usage_asked", 1)
        val pkg = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.fromParts("package", c.packageName, null))
        try { c.startActivity(pkg) } catch (_: Exception) {
            try { c.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) } catch (_: Exception) {}
        }
    }

    @android.annotation.SuppressLint("BatteryLife")
    fun askBattery(c: Context) {
        try {
            c.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${c.packageName}")))
        } catch (_: Exception) {
            try { c.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } catch (_: Exception) {}
        }
    }

    /** That app's settings page – battery usage → "Restricted" is one tap from there. */
    fun openAppSettings(c: Context, pkg: String) {
        try {
            c.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null)))
        } catch (_: Exception) {}
    }
}

class MainActivity : ComponentActivity() {

    /** Bumped on every resume so permission cards refresh after visiting Settings. */
    private val resumeTick = mutableIntStateOf(0)
    private val tabRequest = mutableIntStateOf(-1)

    private val askNotif = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {
        resumeTick.intValue++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        TrackerService.start(this)
        Updater.restore(this)
        tabRequest.intValue = intent?.getIntExtra("tab", -1) ?: -1
        setContent {
            val settings by Prefs.settings.collectAsState()
            PlugoTheme(settings.theme) {
                Root(resumeTick.intValue, tabRequest.intValue, onTabHandled = { tabRequest.intValue = -1 }) {
                    if (Build.VERSION.SDK_INT >= 33) askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        tabRequest.intValue = intent.getIntExtra("tab", -1)
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue++
        // If Android stopped the tracker (aggressive OEM), opening the app brings it back.
        if (!TrackerService.isRunning.value) TrackerService.start(this)
    }
}

@Composable
private fun Root(resumeTick: Int, tabRequest: Int, onTabHandled: () -> Unit, askNotifications: () -> Unit) {
    val context = LocalContext.current
    val settings by Prefs.settings.collectAsState()
    val pager = rememberPagerState(pageCount = { DOCK_ITEMS.size })
    val scope = rememberCoroutineScope()
    var showSettings by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { Updater.checkOnOpen(context) }
    LaunchedEffect(tabRequest) {
        if (tabRequest in DOCK_ITEMS.indices) { pager.scrollToPage(tabRequest); showSettings = false; onTabHandled() }
    }
    BackHandler(enabled = showSettings) { showSettings = false }
    BackHandler(enabled = !showSettings && pager.currentPage != 0) { scope.launch { pager.animateScrollToPage(0) } }

    // The dock must sit above the phone's bottom gesture zone (home / switch-apps swipe), which on many
    // phones (Xiaomi, Realme, Oppo…) is taller than the navigation bar. Use whichever is bigger.
    val gestureBottom = WindowInsets.navigationBars.union(WindowInsets.mandatorySystemGestures)
        .only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding()

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Plugo", style = MaterialTheme.typography.headlineLarge)
                    Text(
                        DOCK_ITEMS[pager.currentPage].label, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Medium
                    )
                }
                IconButton(onClick = { showSettings = true }) {
                    Icon(Icons.Default.Settings, contentDescription = "Settings")
                }
            }
            CompositionLocalProvider(LocalDockPadding provides dockSpace(1) + gestureBottom) {
                HorizontalPager(pager, Modifier.weight(1f), beyondViewportPageCount = 1) { page ->
                    when (page) {
                        0 -> HomeScreen(resumeTick, visible = pager.currentPage == 0, askNotifications = askNotifications,
                            openApps = { scope.launch { pager.animateScrollToPage(2) } })
                        1 -> SessionsScreen()
                        else -> AppsScreen(resumeTick, visible = pager.currentPage == 2)
                    }
                }
            }
        }
        FloatingDock(
            items = DOCK_ITEMS,
            position = pager.currentPage + pager.currentPageOffsetFraction,
            selected = pager.currentPage,
            transparency = settings.dockTransparency,
            onSelect = { scope.launch { pager.animateScrollToPage(it) } },
            onScrub = { f ->
                scope.launch {
                    // The pager only accepts an offset between -0.5 and 0.5 from a page (anything else crashed
                    // the app while sliding past the middle of two tabs). Snap to the nearest page.
                    val clamped = f.coerceIn(0f, (DOCK_ITEMS.size - 1).toFloat())
                    val p = kotlin.math.round(clamped).toInt()
                    pager.scrollToPage(p, (clamped - p).coerceIn(-0.5f, 0.5f))
                }
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = gestureBottom + 12.dp)
                // Sliding along the dock must never count as Android's edge "back" swipe.
                .systemGestureExclusion()
        )
        AnimatedVisibility(
            showSettings,
            enter = slideInHorizontally(tween(300)) { it } + fadeIn(tween(300)),
            exit = slideOutHorizontally(tween(260)) { it } + fadeOut(tween(200))
        ) {
            SettingsScreen(resumeTick, askNotifications = askNotifications, onBack = { showSettings = false })
        }
    }
}
