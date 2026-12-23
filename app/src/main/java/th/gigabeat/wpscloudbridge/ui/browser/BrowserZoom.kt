package th.gigabeat.wpscloudbridge.ui.browser

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.ln

/** Keep a dead band on both sides of each step so a slight reversal doesn't flicker. */
internal class BrowserZoom(start: FileViewMode) {
    private var position = start.ordinal.toFloat()
    var mode = start
        private set

    fun scale(factor: Float): FileViewMode {
        if (!factor.isFinite() || factor <= 0f) return mode
        val modes = FileViewMode.entries
        position = (position + ln(factor) / ln(1.36f)).coerceIn(0f, modes.lastIndex.toFloat())
        while (position - mode.ordinal >= .65f) mode = modes[mode.ordinal + 1]
        while (mode.ordinal - position >= .65f) mode = modes[mode.ordinal - 1]
        return mode
    }
}

/** Remember the same entry across all intermediate row layouts in a single gesture. */
internal class BrowserZoomAnchor(initialMode: FileViewMode) {
    var mode = initialMode
        private set
    private var key: String? = null

    fun reflow(nextMode: FileViewMode, firstVisibleKey: String?): String? {
        mode = nextMode
        if (key == null) key = firstVisibleKey
        return key
    }

    fun release() {
        key = null
    }
}

/** Claim both touches before the individual rows see them, including the last finger up. */
@Composable
internal fun Modifier.browserPinch(
    mode: FileViewMode,
    drag: FileDragDropController?,
    preview: (FileViewMode?) -> Unit,
    commit: (FileViewMode) -> Unit
): Modifier {
    val latestMode by rememberUpdatedState(mode)
    val show by rememberUpdatedState(preview)
    val save by rememberUpdatedState(commit)
    return pointerInput(drag) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (down.type != PointerType.Touch || drag?.isDragging == true) return@awaitEachGesture
            val start = latestMode
            val zoom = BrowserZoom(start)
            var previousSpan = 0f
            var claimed = false
            var finished = false
            val minSpan = 40.dp.toPx()
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (drag?.isDragging == true) break
                    if (!claimed && event.changes.size < 2) continue
                    val touches = event.changes.filter { it.pressed && it.type == PointerType.Touch }
                    if (touches.size >= 2) claimed = true
                    if (!claimed) continue
                    event.changes.forEach { it.consume() }
                    if (touches.size != 2) finished = true
                    if (finished) continue
                    val span = (touches[0].position - touches[1].position).getDistance().coerceAtLeast(minSpan)
                    if (previousSpan == 0f) {
                        previousSpan = span
                    } else if (span != previousSpan) {
                        val before = zoom.mode
                        val next = zoom.scale(span / previousSpan)
                        if (before != next) show(next)
                        previousSpan = span
                    }
                } while (event.changes.any { it.pressed })
                if (zoom.mode != start) save(zoom.mode)
            } finally {
                if (claimed) show(null)
            }
        }
    }
}
