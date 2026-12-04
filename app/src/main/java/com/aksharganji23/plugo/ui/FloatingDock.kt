package com.aksharganji23.plugo.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Extra bottom space screens add so their last item can scroll above the floating dock. */
val LocalDockPadding = compositionLocalOf { 0.dp }

/** Dock height for each size setting (0 = compact, 1 = normal, 2 = large). */
fun dockHeight(size: Int): Dp = when (size) { 0 -> 58.dp; 2 -> 72.dp; else -> 64.dp }

/** Space the dock takes (height + bottom margin + breathing room); screens add this as bottom content padding. */
fun dockSpace(size: Int): Dp = dockHeight(size) + DOCK_BOTTOM + 36.dp

/** Gap between the dock and the bottom of the screen. */
val DOCK_BOTTOM: Dp = 16.dp

private val INNER = 5.dp          // gap between the dock edge and the pill – same on every side
private val MAX_DOCK_W = 440.dp   // tablets / landscape: don't stretch forever

data class DockItem(val label: String, val icon: ImageVector)

/**
 * iPhone-style floating glass dock.
 *  - Every tab gets exactly the same width; the pill fits inside the dock with an equal gap all round.
 *  - Icon + name are centred together in each tab, always visible.
 *  - Slide your finger along the dock: the pill follows and lands on the tab you let go on.
 *
 * @param position continuous page position (current page + swipe offset) so the pill follows page swipes too
 * @param transparency 0 = solid … 85 = see-through (never so clear that text behind gets messy)
 * @param dockSize 0 = compact, 1 = normal, 2 = large
 */
@Composable
fun FloatingDock(
    items: List<DockItem>,
    position: Float,
    selected: Int,
    transparency: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    dockSize: Int = 1,
    /** Called live while the finger slides along the dock (continuous tab position) – the pages follow it. */
    onScrub: ((Float) -> Unit)? = null
) {
    if (items.isEmpty()) return
    val dark = isSystemInDarkTheme() || MaterialTheme.colorScheme.background.luminanceLow()
    val h = dockHeight(dockSize)
    // Frosted glass without real blur: keep it opaque enough that content behind just "glows" through.
    val alpha = (1f - transparency / 100f * 0.45f).coerceIn(0.6f, 1f)
    val glass = if (dark) Color(0xFF15171C) else Color(0xFFF7F8FB)
    val shape = RoundedCornerShape(h / 2)
    val brand = Cv.colors.brandText
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentOnScrub by rememberUpdatedState(onScrub)
    val currentPosition by rememberUpdatedState(position)
    val last = (items.size - 1).toFloat()

    // While the finger is on the dock, the pill follows it; otherwise it follows the pager.
    var dragging by remember { mutableStateOf(false) }
    val dragPos = remember { Animatable(position) }
    var hoverIndex by remember { mutableIntStateOf(selected) }
    LaunchedEffect(position, dragging) { if (!dragging) dragPos.snapTo(position.coerceIn(0f, last)) }
    val pill = (if (dragging) dragPos.value else position).coerceIn(0f, last)

    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
        val dockW = minOf(maxWidth, MAX_DOCK_W)
        val itemW = (dockW - INNER * 2) / items.size
        val pillH = h - INNER * 2
        val labelSize = when {
            itemW < 62.dp -> 10.sp
            dockSize == 2 -> 12.sp
            else -> 11.sp
        }
        val iconSize = when (dockSize) { 0 -> 20.dp; 2 -> 26.dp; else -> 23.dp }

        Box(
            Modifier
                .width(dockW)
                .height(h)
                .shadow(16.dp, shape, ambientColor = Color.Black.copy(alpha = 0.30f), spotColor = Color.Black.copy(alpha = 0.40f))
                .clip(shape)
                .background(
                    Brush.verticalGradient(listOf(glass.copy(alpha = (alpha + 0.06f).coerceAtMost(1f)), glass.copy(alpha = alpha)))
                )
                .border(
                    1.dp,
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = if (dark) 0.16f else 0.7f), Color.White.copy(alpha = if (dark) 0.04f else 0.2f))
                    ),
                    shape
                )
                .pointerInput(items.size) {
                    fun indexAt(x: Float): Float {
                        val inner = with(density) { INNER.toPx() }
                        val slot = (size.width - inner * 2) / items.size
                        return ((x - inner - slot / 2) / slot).coerceIn(0f, last)
                    }
                    // Magnetic tabs: within SNAP of a tab's centre the highlight (and the page) lands on it,
                    // and the vibration fires exactly at that moment – not after you've passed it.
                    val snap = 0.22f
                    var landed = -1
                    fun magnet(f: Float): Float {
                        val t = f.roundToInt()
                        return if (kotlin.math.abs(f - t) < snap) t.toFloat() else f
                    }
                    fun follow(f: Float) {
                        val shown = magnet(f)
                        scope.launch { dragPos.snapTo(shown) }
                        currentOnScrub?.invoke(shown)
                        val t = f.roundToInt()
                        hoverIndex = t
                        if (shown == t.toFloat() && t != landed) {
                            landed = t
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    }
                    detectHorizontalDragGestures(
                        onDragStart = { o ->
                            dragging = true
                            landed = currentPosition.roundToInt()
                            follow(indexAt(o.x))
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            follow(indexAt(change.position.x))
                        },
                        onDragEnd = {
                            val target = dragPos.value.roundToInt()
                            scope.launch {
                                dragPos.animateTo(target.toFloat(), spring(dampingRatio = 0.75f, stiffness = 500f))
                                dragging = false
                            }
                            currentOnSelect(target)
                        },
                        onDragCancel = {
                            dragging = false
                            currentOnSelect(dragPos.value.roundToInt())
                        }
                    )
                }
                .pointerInput(items.size) {
                    detectTapGestures { o ->
                        val inner = with(density) { INNER.toPx() }
                        val slot = (size.width - inner * 2) / items.size
                        val idx = ((o.x - inner) / slot).toInt().coerceIn(0, items.size - 1)
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        currentOnSelect(idx)
                    }
                }
        ) {
            // The pill: exactly one tab wide (minus the gap), same gap top/bottom/sides.
            Box(
                Modifier
                    .offset(x = INNER + itemW * pill, y = INNER)
                    .size(itemW, pillH)
                    .clip(RoundedCornerShape(pillH / 2))
                    .background(
                        Brush.verticalGradient(
                            listOf(brand.copy(alpha = if (dark) 0.30f else 0.16f), brand.copy(alpha = if (dark) 0.20f else 0.10f))
                        )
                    )
            )
            Row(
                Modifier.fillMaxWidth().fillMaxHeight().padding(horizontal = INNER),
                horizontalArrangement = Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEachIndexed { i, item ->
                    val active = if (dragging) i == hoverIndex else i == selected
                    val scale by animateFloatAsState(
                        if (active) 1.06f else 1f,
                        spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow), label = "dockScale"
                    )
                    val tint by animateColorAsState(
                        if (active) brand else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        tween(200), label = "dockTint"
                    )
                    Column(
                        Modifier
                            .width(itemW)
                            .fillMaxHeight()
                            .semantics {
                                role = Role.Tab
                                this.selected = i == selected
                                contentDescription = item.label
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(item.icon, contentDescription = null, tint = tint, modifier = Modifier.size(iconSize).scale(scale))
                        if (dockSize != 0) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                item.label,
                                color = tint,
                                fontSize = labelSize,
                                lineHeight = labelSize,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Clip,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.widthIn(max = itemW - 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun Color.luminanceLow(): Boolean = (0.299f * red + 0.587f * green + 0.114f * blue) < 0.4f

/** Small live preview of the dock for the Settings transparency slider. */
@Composable
fun DockPreview(transparency: Int, items: List<DockItem>) {
    val brand = Cv.colors.brandText
    Box(
        Modifier
            .fillMaxWidth()
            .height(140.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.linearGradient(listOf(brand, Cv.colors.accent, MaterialTheme.colorScheme.tertiary))),
        contentAlignment = Alignment.BottomCenter
    ) {
        Text(
            "Cards scroll behind the dock ✨  Slide along it 👇", color = Color.White, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 14.dp, start = 12.dp, end = 12.dp)
        )
        var sel by remember { mutableIntStateOf(0) }
        FloatingDock(
            items = items, position = sel.toFloat(), selected = sel, transparency = transparency, onSelect = { sel = it },
            modifier = Modifier.padding(bottom = 12.dp)
        )
    }
}
