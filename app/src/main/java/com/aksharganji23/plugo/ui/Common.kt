package com.aksharganji23.plugo.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aksharganji23.plugo.data.Reading

@Composable
fun PCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(16.dp),
        content = content
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(), style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 6.dp, top = 6.dp, bottom = 2.dp)
    )
}

@Composable
fun RowScope.Stat(label: String, value: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface) {
    Column(modifier.weight(1f)) {
        Text(value, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/** Accordion section: the caller keeps which one is open, so opening one closes the others. */
@Composable
fun Accordion(title: String, subtitle: String, emoji: String, open: Boolean, onToggle: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    val rot by animateFloatAsState(if (open) 180f else 0f, tween(250), label = "chev")
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, if (open) Cv.colors.brandText.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant, shape)
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(Cv.colors.brandText.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) { Text(emoji, fontSize = 18.sp) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Default.KeyboardArrowDown, null, modifier = Modifier.rotate(rot))
        }
        AnimatedVisibility(open, enter = expandVertically(tween(280)) + fadeIn(tween(280)), exit = shrinkVertically(tween(220)) + fadeOut(tween(180))) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
        }
    }
}

/** Battery % over time for one session. */
@Composable
fun BatteryGraph(readings: List<Reading>, modifier: Modifier = Modifier) {
    val line = Cv.colors.brandText
    val grid = MaterialTheme.colorScheme.outlineVariant
    if (readings.size < 2) {
        Box(modifier.fillMaxWidth().height(150.dp), contentAlignment = Alignment.Center) {
            Text("Graph kosam inka data ledu 📈", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    Canvas(modifier.fillMaxWidth().height(150.dp)) {
        val t0 = readings.first().t
        val span = (readings.last().t - t0).coerceAtLeast(1).toFloat()
        fun x(t: Long) = (t - t0) / span * size.width
        fun y(l: Int) = size.height - l / 100f * size.height
        for (p in listOf(0, 25, 50, 75, 100)) {
            drawLine(grid, Offset(0f, y(p)), Offset(size.width, y(p)), strokeWidth = 1f)
        }
        val path = Path().apply {
            moveTo(x(readings[0].t), y(readings[0].level))
            readings.drop(1).forEach { lineTo(x(it.t), y(it.level)) }
        }
        val fill = Path().apply {
            addPath(path)
            lineTo(x(readings.last().t), size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(fill, Brush.verticalGradient(listOf(line.copy(alpha = 0.35f), line.copy(alpha = 0.02f))))
        drawPath(path, line, style = Stroke(width = 5f))
    }
}

/** Gradient hero card used at the top of Home. */
@Composable
fun HeroCard(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    val c = Cv.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.linearGradient(listOf(Color(0xFF00895A), c.brand, Color(0xFF2BC48A))))
            .padding(20.dp),
        content = content
    )
}

@Composable
fun Pill(text: String, color: Color) {
    Text(
        text, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 4.dp)
    )
}

/**
 * Battery use per connection for one session: time on Wi-Fi / mobile data / offline,
 * % battery used on each, drain per hour and data used.
 */
@Composable
fun NetSplitCard(net: com.aksharganji23.plugo.data.NetSplit, live: Boolean = false) {
    val rows = listOf(
        Triple("📶 Wi-Fi", net.wifiMs, net.wifiUsed) to net.wifiBytes,
        Triple("📱 Mobile data", net.mobileMs, net.mobileUsed) to net.mobileBytes,
        Triple("✈️ Offline", net.offMs, net.offUsed) to -1L
    ).filter { it.first.second > 60_000 || it.first.third > 0 }
    val totalUsed = (net.wifiUsed + net.mobileUsed + net.offUsed).coerceAtLeast(1)
    PCard {
        Text("Wi-Fi vs mobile data", style = MaterialTheme.typography.titleMedium)
        Text(
            if (live) "This session so far · battery % lost while on each connection" else "Battery % lost while on each connection",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        if (rows.isEmpty()) {
            Text("Inka data ledu – konchem sepu tarvata chudu 🙂", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        rows.forEach { (r, bytes) ->
            val (name, ms, used) = r
            val rate = if (ms > 3 * 60_000) used / (ms / 3_600_000.0) else 0.0
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(name, fontWeight = FontWeight.SemiBold)
                    Text(
                        buildList {
                            add(com.aksharganji23.plugo.notify.Fmt.dur(ms))
                            if (rate > 0) add("${com.aksharganji23.plugo.notify.Fmt.rate(rate)}%/h")
                            if (bytes >= 0) add(com.aksharganji23.plugo.notify.Fmt.bytes(bytes))
                        }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text("$used%", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
            androidx.compose.material3.LinearProgressIndicator(
                progress = { used.toFloat() / totalUsed }, modifier = Modifier.fillMaxWidth().height(6.dp),
                color = when {
                    name.contains("Wi-Fi") -> Cv.colors.brandText
                    name.contains("Mobile") -> Cv.colors.accent
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                trackColor = MaterialTheme.colorScheme.surfaceVariant, drawStopIndicator = {}
            )
        }
    }
}
