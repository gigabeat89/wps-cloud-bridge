package th.gigabeat.wpscloudbridge.ui.browser

import android.content.Context
import android.os.Build
import android.view.PointerIcon as AndroidPointerIcon
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Immutable
internal data class DetailsColumnWidths(
    val modifiedDp: Float = DEFAULT_MODIFIED_DP,
    val typeDp: Float = DEFAULT_TYPE_DP,
    val sizeDp: Float = DEFAULT_SIZE_DP,
    val statusDp: Float = DEFAULT_STATUS_DP
) {
    fun resizeNameModified(deltaDp: Float, availableWidthDp: Float, wide: Boolean, fixedOverheadDp: Float): DetailsColumnWidths {
        val currentRightSum = modifiedDp + (if (wide) typeDp else 0f) + sizeDp + statusDp
        val maxRightSum = (availableWidthDp - fixedOverheadDp - MIN_NAME_DP).coerceAtLeast(
            MIN_MODIFIED_DP + (if (wide) MIN_TYPE_DP else 0f) + MIN_SIZE_DP + MIN_STATUS_DP
        )
        val nameSlack = (maxRightSum - currentRightSum).coerceAtLeast(0f)
        val maxAllowed = minOf(MAX_MODIFIED_DP, modifiedDp + nameSlack)
        val nextModified = (modifiedDp - deltaDp).coerceIn(MIN_MODIFIED_DP, maxAllowed.coerceAtLeast(MIN_MODIFIED_DP))
        return copy(modifiedDp = nextModified)
    }

    fun resizeModifiedNext(deltaDp: Float, wide: Boolean): DetailsColumnWidths = if (wide) {
        val minDx = maxOf(MIN_MODIFIED_DP - modifiedDp, typeDp - MAX_TYPE_DP)
        val maxDx = minOf(MAX_MODIFIED_DP - modifiedDp, typeDp - MIN_TYPE_DP)
        val applied = deltaDp.coerceIn(minOf(minDx, maxDx), maxOf(minDx, maxDx))
        copy(modifiedDp = modifiedDp + applied, typeDp = typeDp - applied)
    } else {
        val minDx = maxOf(MIN_MODIFIED_DP - modifiedDp, sizeDp - MAX_SIZE_DP)
        val maxDx = minOf(MAX_MODIFIED_DP - modifiedDp, sizeDp - MIN_SIZE_DP)
        val applied = deltaDp.coerceIn(minOf(minDx, maxDx), maxOf(minDx, maxDx))
        copy(modifiedDp = modifiedDp + applied, sizeDp = sizeDp - applied)
    }

    fun resizeTypeSize(deltaDp: Float): DetailsColumnWidths {
        val minDx = maxOf(MIN_TYPE_DP - typeDp, sizeDp - MAX_SIZE_DP)
        val maxDx = minOf(MAX_TYPE_DP - typeDp, sizeDp - MIN_SIZE_DP)
        val applied = deltaDp.coerceIn(minOf(minDx, maxDx), maxOf(minDx, maxDx))
        return copy(typeDp = typeDp + applied, sizeDp = sizeDp - applied)
    }

    fun resizeSizeStatus(deltaDp: Float): DetailsColumnWidths {
        val minDx = maxOf(MIN_SIZE_DP - sizeDp, statusDp - MAX_STATUS_DP)
        val maxDx = minOf(MAX_SIZE_DP - sizeDp, statusDp - MIN_STATUS_DP)
        val applied = deltaDp.coerceIn(minOf(minDx, maxDx), maxOf(minDx, maxDx))
        return copy(sizeDp = sizeDp + applied, statusDp = statusDp - applied)
    }

    fun clampedToFit(availableWidthDp: Float, wide: Boolean, fixedOverheadDp: Float): DetailsColumnWidths {
        val mod = modifiedDp.coerceIn(MIN_MODIFIED_DP, MAX_MODIFIED_DP)
        val typ = typeDp.coerceIn(MIN_TYPE_DP, MAX_TYPE_DP)
        val siz = sizeDp.coerceIn(MIN_SIZE_DP, MAX_SIZE_DP)
        val sta = statusDp.coerceIn(MIN_STATUS_DP, MAX_STATUS_DP)
        val visibleSum = mod + (if (wide) typ else 0f) + siz + sta
        val minSum = MIN_MODIFIED_DP + (if (wide) MIN_TYPE_DP else 0f) + MIN_SIZE_DP + MIN_STATUS_DP
        val budget = (availableWidthDp - fixedOverheadDp - MIN_NAME_DP).coerceAtLeast(minSum)
        if (visibleSum <= budget) {
            return DetailsColumnWidths(mod, typ, siz, sta)
        }
        val excess = visibleSum - budget
        val reducible = (visibleSum - minSum).coerceAtLeast(1f)
        val shrinkRatio = (excess / reducible).coerceIn(0f, 1f)
        return DetailsColumnWidths(
            modifiedDp = mod - (mod - MIN_MODIFIED_DP) * shrinkRatio,
            typeDp = if (wide) typ - (typ - MIN_TYPE_DP) * shrinkRatio else typ,
            sizeDp = siz - (siz - MIN_SIZE_DP) * shrinkRatio,
            statusDp = sta - (sta - MIN_STATUS_DP) * shrinkRatio
        )
    }

    companion object {
        const val MIN_NAME_DP = 160f
        const val DEFAULT_MODIFIED_DP = 150f
        const val MIN_MODIFIED_DP = 88f
        const val MAX_MODIFIED_DP = 280f

        const val DEFAULT_TYPE_DP = 120f
        const val MIN_TYPE_DP = 72f
        const val MAX_TYPE_DP = 260f

        const val DEFAULT_SIZE_DP = 100f
        const val MIN_SIZE_DP = 64f
        const val MAX_SIZE_DP = 220f

        const val DEFAULT_STATUS_DP = 136f
        const val MIN_STATUS_DP = 92f
        const val MAX_STATUS_DP = 280f

        const val MIN_SIDEBAR_DP = 220f
        const val MAX_SIDEBAR_DP = 440f
    }
}

internal object BrowserLayoutPrefs {
    private const val PREFS_NAME = "browser_layout_prefs"
    private const val KEY_MODIFIED = "col_modified_dp"
    private const val KEY_TYPE = "col_type_dp"
    private const val KEY_SIZE = "col_size_dp"
    private const val KEY_STATUS = "col_status_dp"
    private const val KEY_SIDEBAR = "sidebar_width_dp"

    fun loadDetailsColumns(context: Context): DetailsColumnWidths {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return DetailsColumnWidths(
            modifiedDp = prefs.getFloat(KEY_MODIFIED, DetailsColumnWidths.DEFAULT_MODIFIED_DP)
                .coerceIn(DetailsColumnWidths.MIN_MODIFIED_DP, DetailsColumnWidths.MAX_MODIFIED_DP),
            typeDp = prefs.getFloat(KEY_TYPE, DetailsColumnWidths.DEFAULT_TYPE_DP)
                .coerceIn(DetailsColumnWidths.MIN_TYPE_DP, DetailsColumnWidths.MAX_TYPE_DP),
            sizeDp = prefs.getFloat(KEY_SIZE, DetailsColumnWidths.DEFAULT_SIZE_DP)
                .coerceIn(DetailsColumnWidths.MIN_SIZE_DP, DetailsColumnWidths.MAX_SIZE_DP),
            statusDp = prefs.getFloat(KEY_STATUS, DetailsColumnWidths.DEFAULT_STATUS_DP)
                .coerceIn(DetailsColumnWidths.MIN_STATUS_DP, DetailsColumnWidths.MAX_STATUS_DP)
        )
    }

    fun saveDetailsColumns(context: Context, widths: DetailsColumnWidths) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putFloat(KEY_MODIFIED, widths.modifiedDp)
            .putFloat(KEY_TYPE, widths.typeDp)
            .putFloat(KEY_SIZE, widths.sizeDp)
            .putFloat(KEY_STATUS, widths.statusDp)
            .apply()
    }

    fun loadSidebarWidthDp(context: Context): Float? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.contains(KEY_SIDEBAR)) return null
        return prefs.getFloat(KEY_SIDEBAR, 300f)
            .coerceIn(DetailsColumnWidths.MIN_SIDEBAR_DP, DetailsColumnWidths.MAX_SIDEBAR_DP)
    }

    fun saveSidebarWidthDp(context: Context, widthDp: Float?) {
        val editor = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        if (widthDp == null) editor.remove(KEY_SIDEBAR) else editor.putFloat(KEY_SIDEBAR, widthDp)
        editor.apply()
    }
}

@Composable
private fun rememberHorizontalResizePointerIcon(): PointerIcon? {
    val context = LocalContext.current
    return remember(context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            PointerIcon(AndroidPointerIcon.getSystemIcon(context, AndroidPointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW))
        } else null
    }
}

/**
 * Draggable vertical resize handle placed on a Details header column boundary.
 * Uses window coordinates relative to drag start to avoid local-coordinate oscillation.
 */
@Composable
internal fun ColumnResizeHandle(
    modifier: Modifier = Modifier,
    onDragStart: () -> Unit,
    onDragDeltaDp: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onDoubleTapReset: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    var dragging by remember { mutableStateOf(false) }
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val resizeIcon = rememberHorizontalResizePointerIcon()

    val latestStart by rememberUpdatedState(onDragStart)
    val latestDelta by rememberUpdatedState(onDragDeltaDp)
    val latestEnd by rememberUpdatedState(onDragEnd)
    val latestReset by rememberUpdatedState(onDoubleTapReset)

    Box(
        modifier = modifier
            .width(16.dp)
            .height(40.dp)
            .onGloballyPositioned { coords = it }
            .hoverable(interactionSource)
            .then(if (resizeIcon != null) Modifier.pointerHoverIcon(resizeIcon) else Modifier)
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { latestReset() })
            }
            .pointerInput(density) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startX = coords?.takeIf { it.isAttached }?.localToWindow(down.position)?.x ?: return@awaitEachGesture
                    var started = false
                    val slopPx = viewConfiguration.touchSlop * 0.45f
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed || change.isConsumed) {
                            if (started) {
                                dragging = false
                                latestEnd()
                            }
                            break
                        }
                        val currentX = coords?.takeIf { it.isAttached }?.localToWindow(change.position)?.x ?: continue
                        val totalPx = currentX - startX
                        if (!started && kotlin.math.abs(totalPx) >= slopPx) {
                            started = true
                            dragging = true
                            latestStart()
                        }
                        if (started) {
                            change.consume()
                            latestDelta(totalPx / density.density)
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val active = dragging || hovered
        Box(
            modifier = Modifier
                .width(if (active) 2.5.dp else 1.dp)
                .height(if (active) 26.dp else 18.dp)
                .background(if (active) c.primary else c.outlineVariant)
        )
    }
}

/**
 * Draggable vertical divider between Sidebar and main content pane.
 */
@Composable
internal fun SidebarResizeDivider(
    currentWidth: Dp,
    onWidthChange: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onDoubleTapReset: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    var dragging by remember { mutableStateOf(false) }
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val resizeIcon = rememberHorizontalResizePointerIcon()

    val latestWidth by rememberUpdatedState(currentWidth.value)
    val latestChange by rememberUpdatedState(onWidthChange)
    val latestEnd by rememberUpdatedState(onDragEnd)
    val latestReset by rememberUpdatedState(onDoubleTapReset)

    Box(
        modifier = Modifier
            .width(10.dp)
            .fillMaxHeight()
            .onGloballyPositioned { coords = it }
            .hoverable(interactionSource)
            .then(if (resizeIcon != null) Modifier.pointerHoverIcon(resizeIcon) else Modifier)
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { latestReset() })
            }
            .pointerInput(density) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startX = coords?.takeIf { it.isAttached }?.localToWindow(down.position)?.x ?: return@awaitEachGesture
                    val startWidthDp = latestWidth
                    var started = false
                    val slopPx = viewConfiguration.touchSlop * 0.45f
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed || change.isConsumed) {
                            if (started) {
                                dragging = false
                                latestEnd()
                            }
                            break
                        }
                        val currentX = coords?.takeIf { it.isAttached }?.localToWindow(change.position)?.x ?: continue
                        val totalPx = currentX - startX
                        if (!started && kotlin.math.abs(totalPx) >= slopPx) {
                            started = true
                            dragging = true
                        }
                        if (started) {
                            change.consume()
                            val nextWidth = (startWidthDp + totalPx / density.density)
                                .coerceIn(DetailsColumnWidths.MIN_SIDEBAR_DP, DetailsColumnWidths.MAX_SIDEBAR_DP)
                            latestChange(nextWidth)
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val active = dragging || hovered
        Box(
            modifier = Modifier
                .width(if (active) 2.5.dp else 1.dp)
                .fillMaxHeight()
                .background(if (active) c.primary else c.outlineVariant)
        )
    }
}
