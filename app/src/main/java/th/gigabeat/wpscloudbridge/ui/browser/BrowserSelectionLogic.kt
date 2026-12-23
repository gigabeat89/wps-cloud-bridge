package th.gigabeat.wpscloudbridge.ui.browser

import android.view.KeyEvent
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Tracks live hardware keyboard modifier state from [android.app.Activity.dispatchKeyEvent]
 * so pointer clicks/taps can reliably detect Ctrl/Meta/Shift even on devices where
 * [android.view.MotionEvent.getMetaState] omits hardware modifier flags on touch events.
 */
@Stable
class HardwareModifierState {
    private var ctrlLeftDown = false
    private var ctrlRightDown = false
    private var shiftLeftDown = false
    private var shiftRightDown = false
    private var metaLeftDown = false
    private var metaRightDown = false
    private var altLeftDown = false
    private var altRightDown = false

    var isCtrlPressed by mutableStateOf(false)
        private set
    var isShiftPressed by mutableStateOf(false)
        private set
    var isMetaPressed by mutableStateOf(false)
        private set
    var isAltPressed by mutableStateOf(false)
        private set

    val isPrimaryPressed: Boolean
        get() = isCtrlPressed || isMetaPressed

    fun updateFromKeyEvent(event: KeyEvent) {
        val isDown = event.action == KeyEvent.ACTION_DOWN
        val isUp = event.action == KeyEvent.ACTION_UP
        if (!isDown && !isUp) return
        when (event.keyCode) {
            KeyEvent.KEYCODE_CTRL_LEFT -> {
                ctrlLeftDown = isDown
                isCtrlPressed = ctrlLeftDown || ctrlRightDown
            }
            KeyEvent.KEYCODE_CTRL_RIGHT -> {
                ctrlRightDown = isDown
                isCtrlPressed = ctrlLeftDown || ctrlRightDown
            }
            KeyEvent.KEYCODE_SHIFT_LEFT -> {
                shiftLeftDown = isDown
                isShiftPressed = shiftLeftDown || shiftRightDown
            }
            KeyEvent.KEYCODE_SHIFT_RIGHT -> {
                shiftRightDown = isDown
                isShiftPressed = shiftLeftDown || shiftRightDown
            }
            KeyEvent.KEYCODE_META_LEFT -> {
                metaLeftDown = isDown
                isMetaPressed = metaLeftDown || metaRightDown
            }
            KeyEvent.KEYCODE_META_RIGHT -> {
                metaRightDown = isDown
                isMetaPressed = metaLeftDown || metaRightDown
            }
            KeyEvent.KEYCODE_ALT_LEFT -> {
                altLeftDown = isDown
                isAltPressed = altLeftDown || altRightDown
            }
            KeyEvent.KEYCODE_ALT_RIGHT -> {
                altRightDown = isDown
                isAltPressed = altLeftDown || altRightDown
            }
            else -> {
                if (!event.isCtrlPressed) {
                    ctrlLeftDown = false
                    ctrlRightDown = false
                }
                if (!event.isShiftPressed) {
                    shiftLeftDown = false
                    shiftRightDown = false
                }
                if (!event.isMetaPressed) {
                    metaLeftDown = false
                    metaRightDown = false
                }
                if (!event.isAltPressed) {
                    altLeftDown = false
                    altRightDown = false
                }
                isCtrlPressed = event.isCtrlPressed
                isShiftPressed = event.isShiftPressed
                isMetaPressed = event.isMetaPressed
                isAltPressed = event.isAltPressed
            }
        }
    }

    fun reset() {
        ctrlLeftDown = false
        ctrlRightDown = false
        shiftLeftDown = false
        shiftRightDown = false
        metaLeftDown = false
        metaRightDown = false
        altLeftDown = false
        altRightDown = false
        isCtrlPressed = false
        isShiftPressed = false
        isMetaPressed = false
        isAltPressed = false
    }
}

internal val LocalHardwareModifierState = compositionLocalOf<HardwareModifierState?> { null }

data class SelectionAnchor(
    val itemId: String,
    val adding: Boolean,
    val baseSelection: Set<String>
)

data class SelectionResult(
    val selectedIds: Set<String>,
    val anchor: SelectionAnchor?
)

/**
 * Pure selection reducer supporting:
 * - Single toggle (tap in selection mode / long press)
 * - Ctrl+Click / Ctrl+Space (toggle select/unselect; includes currently focused item when entering selection mode)
 * - Shift+Click / Shift+Arrow (contiguous range select/unselect from anchor)
 * - Ctrl+Shift+Click / Ctrl+Shift+Arrow (additive range select or subtractive range unselect from anchor)
 */
internal object BrowserSelectionReducer {

    fun focusAnchor(itemId: String): SelectionAnchor =
        SelectionAnchor(itemId = itemId, adding = true, baseSelection = emptySet())

    fun toggleDirect(
        currentSelected: Set<String>,
        itemId: String
    ): SelectionResult {
        return if (itemId in currentSelected) {
            val next = currentSelected - itemId
            val nextAnchor = if (next.isEmpty()) {
                SelectionAnchor(itemId = itemId, adding = true, baseSelection = emptySet())
            } else {
                SelectionAnchor(itemId = itemId, adding = false, baseSelection = next)
            }
            SelectionResult(selectedIds = next, anchor = nextAnchor)
        } else {
            val next = currentSelected + itemId
            SelectionResult(
                selectedIds = next,
                anchor = SelectionAnchor(itemId = itemId, adding = true, baseSelection = currentSelected)
            )
        }
    }

    fun ctrlToggle(
        orderedIds: List<String>,
        currentSelected: Set<String>,
        focusedId: String?,
        itemId: String
    ): SelectionResult {
        if (itemId !in orderedIds) {
            return SelectionResult(currentSelected, null)
        }
        val base = if (currentSelected.isEmpty() &&
            focusedId != null &&
            focusedId != itemId &&
            focusedId in orderedIds
        ) {
            setOf(focusedId)
        } else {
            currentSelected
        }
        return toggleDirect(base, itemId)
    }

    fun rangeSelect(
        orderedIds: List<String>,
        currentSelected: Set<String>,
        currentAnchor: SelectionAnchor?,
        focusedId: String?,
        targetId: String,
        keepExisting: Boolean
    ): SelectionResult {
        val targetIndex = orderedIds.indexOf(targetId)
        if (targetIndex < 0) {
            return SelectionResult(currentSelected, currentAnchor)
        }
        val orderedSet = orderedIds.toSet()

        val effectiveAnchor = when {
            currentAnchor != null && currentAnchor.itemId in orderedSet -> currentAnchor
            focusedId != null && focusedId in orderedSet -> {
                val bothSelected = focusedId in currentSelected && targetId in currentSelected
                SelectionAnchor(
                    itemId = focusedId,
                    adding = !bothSelected,
                    baseSelection = currentSelected
                )
            }
            else -> {
                return toggleDirect(currentSelected, targetId)
            }
        }

        val anchorIndex = orderedIds.indexOf(effectiveAnchor.itemId)
        val start = minOf(anchorIndex, targetIndex)
        val end = maxOf(anchorIndex, targetIndex)
        val rangeIds = orderedIds.subList(start, end + 1).toSet()
        val sanitizedBase = effectiveAnchor.baseSelection.filterTo(mutableSetOf()) { it in orderedSet }

        if (!effectiveAnchor.adding) {
            val next = sanitizedBase - rangeIds
            return SelectionResult(selectedIds = next, anchor = effectiveAnchor)
        }

        val candidate = if (keepExisting) sanitizedBase + rangeIds else rangeIds

        // If Ctrl+Shift+Click targets a range that is already completely selected and produces no change,
        // flip to range-unselect so users can unselect contiguous ranges directly too.
        if (keepExisting && candidate == currentSelected && rangeIds.all { it in currentSelected }) {
            val unselectAnchor = SelectionAnchor(
                itemId = effectiveAnchor.itemId,
                adding = false,
                baseSelection = currentSelected
            )
            return SelectionResult(
                selectedIds = currentSelected - rangeIds,
                anchor = unselectAnchor
            )
        }

        return SelectionResult(selectedIds = candidate, anchor = effectiveAnchor)
    }

    /**
     * Keyboard Shift+Arrow range selection:
     * - When already in multi-select mode, preserves all existing selections and auto-selects
     *   from the nearest selected item (or continues the active Shift+Arrow anchor) to [targetId].
     * - When not yet in multi-select mode, selects the contiguous range from focus/anchor to [targetId].
     */
    fun extendKeyboardRange(
        orderedIds: List<String>,
        currentSelected: Set<String>,
        currentAnchor: SelectionAnchor?,
        previousFocusId: String?,
        targetId: String
    ): SelectionResult {
        val targetIndex = orderedIds.indexOf(targetId)
        if (targetIndex < 0) {
            return SelectionResult(currentSelected, currentAnchor)
        }
        val orderedSet = orderedIds.toSet()
        val sanitizedCurrent = currentSelected.filterTo(mutableSetOf()) { it in orderedSet }

        if (sanitizedCurrent.isEmpty()) {
            val anchorId = when {
                currentAnchor != null && currentAnchor.itemId in orderedSet -> currentAnchor.itemId
                previousFocusId != null && previousFocusId in orderedSet -> previousFocusId
                else -> targetId
            }
            val anchorIndex = orderedIds.indexOf(anchorId)
            val start = minOf(anchorIndex, targetIndex)
            val end = maxOf(anchorIndex, targetIndex)
            val rangeIds = orderedIds.subList(start, end + 1).toSet()
            return SelectionResult(
                selectedIds = rangeIds,
                anchor = SelectionAnchor(itemId = anchorId, adding = true, baseSelection = emptySet())
            )
        }

        val effectiveAnchor = if (currentAnchor != null &&
            currentAnchor.adding &&
            currentAnchor.itemId in sanitizedCurrent
        ) {
            currentAnchor
        } else {
            val prevIndex = previousFocusId?.let { orderedIds.indexOf(it) } ?: -1
            val refIndex = if (prevIndex >= 0) prevIndex else targetIndex
            val nearestId = sanitizedCurrent
                .asSequence()
                .mapNotNull { id ->
                    val idx = orderedIds.indexOf(id)
                    if (idx >= 0) id to idx else null
                }
                .minWithOrNull(
                    compareBy<Pair<String, Int>> { kotlin.math.abs(it.second - refIndex) }
                        .thenBy { kotlin.math.abs(it.second - targetIndex) }
                )
                ?.first ?: targetId
            SelectionAnchor(
                itemId = nearestId,
                adding = true,
                baseSelection = sanitizedCurrent
            )
        }

        val anchorIndex = orderedIds.indexOf(effectiveAnchor.itemId)
        val start = minOf(anchorIndex, targetIndex)
        val end = maxOf(anchorIndex, targetIndex)
        val rangeIds = orderedIds.subList(start, end + 1).toSet()
        val sanitizedBase = effectiveAnchor.baseSelection.filterTo(mutableSetOf()) { it in orderedSet }
        return SelectionResult(
            selectedIds = sanitizedBase + rangeIds,
            anchor = effectiveAnchor
        )
    }
}
