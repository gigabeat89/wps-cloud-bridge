package th.gigabeat.wpscloudbridge.ui.browser

import android.view.KeyEvent

enum class BrowserShortcutAction {
    FOCUS_SEARCH,
    REFRESH,
    SELECT_ALL,
    COPY,
    CUT,
    PASTE,
    RENAME,
    DELETE,
    PROPERTIES,
    OPEN_FOCUSED,
    QUICK_PREVIEW,
    TOGGLE_SELECT_FOCUSED,
    EXTEND_SELECT_UP,
    EXTEND_SELECT_DOWN,
    EXTEND_SELECT_LEFT,
    EXTEND_SELECT_RIGHT,
    NAVIGATE_UP,
    ESCAPE,
    MOVE_FOCUS_UP,
    MOVE_FOCUS_DOWN,
    MOVE_FOCUS_LEFT,
    MOVE_FOCUS_RIGHT,
    SHOW_SHORTCUTS
}

enum class FocusDirection {
    UP,
    DOWN,
    LEFT,
    RIGHT
}

/**
 * Pure key-event mapper for hardware keyboard shortcuts in the file browser.
 * Returns null when the event should be passed through to normal input handling
 * (for example, while typing in search or when a modal dialog is open).
 */
internal fun resolveBrowserShortcut(
    keyCode: Int,
    isCtrlPressed: Boolean,
    isAltPressed: Boolean,
    isShiftPressed: Boolean,
    isMetaPressed: Boolean,
    isTextInputFocused: Boolean,
    hasDialogOpen: Boolean
): BrowserShortcutAction? {
    if (hasDialogOpen) return null
    val primaryModifier = isCtrlPressed || isMetaPressed

    if (isTextInputFocused) {
        return when {
            keyCode == KeyEvent.KEYCODE_ESCAPE -> BrowserShortcutAction.ESCAPE
            primaryModifier && !isAltPressed && keyCode == KeyEvent.KEYCODE_F -> BrowserShortcutAction.FOCUS_SEARCH
            else -> null
        }
    }

    if (isShiftPressed && !isAltPressed && !primaryModifier && keyCode == KeyEvent.KEYCODE_SLASH) {
        return BrowserShortcutAction.SHOW_SHORTCUTS
    }

    if (isShiftPressed && !isAltPressed) {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> BrowserShortcutAction.EXTEND_SELECT_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> BrowserShortcutAction.EXTEND_SELECT_DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> BrowserShortcutAction.EXTEND_SELECT_LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> BrowserShortcutAction.EXTEND_SELECT_RIGHT
            KeyEvent.KEYCODE_SPACE -> BrowserShortcutAction.TOGGLE_SELECT_FOCUSED
            else -> null
        }
    }

    if (primaryModifier && !isAltPressed) {
        return when (keyCode) {
            KeyEvent.KEYCODE_F -> BrowserShortcutAction.FOCUS_SEARCH
            KeyEvent.KEYCODE_R -> BrowserShortcutAction.REFRESH
            KeyEvent.KEYCODE_A -> BrowserShortcutAction.SELECT_ALL
            KeyEvent.KEYCODE_C -> BrowserShortcutAction.COPY
            KeyEvent.KEYCODE_X -> BrowserShortcutAction.CUT
            KeyEvent.KEYCODE_V -> BrowserShortcutAction.PASTE
            KeyEvent.KEYCODE_DEL -> BrowserShortcutAction.DELETE
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> BrowserShortcutAction.OPEN_FOCUSED
            KeyEvent.KEYCODE_SPACE -> BrowserShortcutAction.TOGGLE_SELECT_FOCUSED
            KeyEvent.KEYCODE_SLASH -> BrowserShortcutAction.SHOW_SHORTCUTS
            else -> null
        }
    }

    if (isAltPressed && !primaryModifier && !isShiftPressed) {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> BrowserShortcutAction.NAVIGATE_UP
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> BrowserShortcutAction.PROPERTIES
            KeyEvent.KEYCODE_R -> BrowserShortcutAction.RENAME
            else -> null
        }
    }

    if (!primaryModifier && !isAltPressed && !isShiftPressed) {
        return when (keyCode) {
            KeyEvent.KEYCODE_F1 -> BrowserShortcutAction.SHOW_SHORTCUTS
            KeyEvent.KEYCODE_F5 -> BrowserShortcutAction.REFRESH
            KeyEvent.KEYCODE_F2 -> BrowserShortcutAction.RENAME
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> BrowserShortcutAction.OPEN_FOCUSED
            KeyEvent.KEYCODE_FORWARD_DEL -> BrowserShortcutAction.DELETE
            KeyEvent.KEYCODE_DEL -> BrowserShortcutAction.NAVIGATE_UP
            KeyEvent.KEYCODE_SPACE -> BrowserShortcutAction.QUICK_PREVIEW
            KeyEvent.KEYCODE_ESCAPE -> BrowserShortcutAction.ESCAPE
            KeyEvent.KEYCODE_DPAD_UP -> BrowserShortcutAction.MOVE_FOCUS_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> BrowserShortcutAction.MOVE_FOCUS_DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> BrowserShortcutAction.MOVE_FOCUS_LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> BrowserShortcutAction.MOVE_FOCUS_RIGHT
            else -> null
        }
    }

    return null
}

/**
 * Computes the next focused index across optional grouped folders (multi-column grid)
 * and the files section (1-column list/details or multi-column grid/tiles).
 */
internal fun computeNextFocusIndex(
    folderCount: Int,
    totalCount: Int,
    currentIndex: Int,
    folderColumns: Int,
    fileColumns: Int,
    direction: FocusDirection
): Int {
    if (totalCount <= 0) return -1
    val safeFolders = folderCount.coerceIn(0, totalCount)
    val fileCount = totalCount - safeFolders
    val fCols = folderColumns.coerceAtLeast(1)
    val itemCols = fileColumns.coerceAtLeast(1)

    if (currentIndex !in 0 until totalCount) {
        return when (direction) {
            FocusDirection.DOWN, FocusDirection.RIGHT -> 0
            FocusDirection.UP, FocusDirection.LEFT -> totalCount - 1
        }
    }

    return when (direction) {
        FocusDirection.LEFT -> (currentIndex - 1).coerceAtLeast(0)
        FocusDirection.RIGHT -> (currentIndex + 1).coerceAtMost(totalCount - 1)
        FocusDirection.UP -> {
            if (currentIndex < safeFolders) {
                val next = currentIndex - fCols
                if (next >= 0) next else currentIndex
            } else {
                val fileIdx = currentIndex - safeFolders
                val row = fileIdx / itemCols
                val col = fileIdx % itemCols
                if (row > 0) {
                    safeFolders + (fileIdx - itemCols)
                } else if (safeFolders > 0) {
                    val lastFolderRowStart = ((safeFolders - 1) / fCols) * fCols
                    (lastFolderRowStart + col.coerceAtMost(fCols - 1)).coerceAtMost(safeFolders - 1)
                } else {
                    currentIndex
                }
            }
        }
        FocusDirection.DOWN -> {
            if (currentIndex < safeFolders) {
                val row = currentIndex / fCols
                val col = currentIndex % fCols
                val nextInFolders = currentIndex + fCols
                when {
                    nextInFolders < safeFolders -> nextInFolders
                    (row + 1) * fCols < safeFolders -> safeFolders - 1
                    fileCount > 0 -> safeFolders + col.coerceAtMost(itemCols - 1).coerceAtMost(fileCount - 1)
                    else -> currentIndex
                }
            } else {
                val fileIdx = currentIndex - safeFolders
                val row = fileIdx / itemCols
                val nextFileIdx = fileIdx + itemCols
                when {
                    nextFileIdx < fileCount -> safeFolders + nextFileIdx
                    (row + 1) * itemCols < fileCount -> totalCount - 1
                    else -> currentIndex
                }
            }
        }
    }
}

internal data class TypeAheadResult(
    val buffer: String,
    val matchedIndex: Int
)

/**
 * Pure type-ahead matcher: appends printable characters within [timeoutMs] and finds
 * the first entry whose name starts with the typed prefix (case-insensitive).
 * Repeating the same single character cycles through matching entries.
 */
internal fun resolveTypeAheadMatch(
    names: List<String>,
    currentIndex: Int,
    typedChar: Char,
    previousBuffer: String,
    elapsedMs: Long,
    timeoutMs: Long = 900L
): TypeAheadResult? {
    if (names.isEmpty()) return null
    if (!isTypeAheadChar(typedChar)) return null
    val lowerChar = typedChar.lowercaseChar()
    val expired = elapsedMs > timeoutMs || previousBuffer.isEmpty()

    val isRepeatSingleChar = !expired && previousBuffer.length == 1 && previousBuffer[0] == lowerChar
    val nextBuffer = when {
        expired -> lowerChar.toString()
        isRepeatSingleChar -> previousBuffer
        else -> previousBuffer + lowerChar
    }

    fun findFrom(prefix: String, startIndex: Int): Int {
        val n = names.size
        val safeStart = ((startIndex % n) + n) % n
        for (offset in 0 until n) {
            val idx = (safeStart + offset) % n
            if (names[idx].startsWith(prefix, ignoreCase = true)) return idx
        }
        return -1
    }

    val searchStart = when {
        isRepeatSingleChar && currentIndex in names.indices -> currentIndex + 1
        currentIndex in names.indices -> currentIndex
        else -> 0
    }

    val directMatch = findFrom(nextBuffer, searchStart)
    if (directMatch >= 0) {
        return TypeAheadResult(buffer = nextBuffer, matchedIndex = directMatch)
    }

    // If multi-char buffer failed, fall back to jumping on the newly typed single character.
    if (nextBuffer.length > 1) {
        val singlePrefix = lowerChar.toString()
        val fallbackStart = if (currentIndex in names.indices) currentIndex + 1 else 0
        val singleMatch = findFrom(singlePrefix, fallbackStart)
        if (singleMatch >= 0) {
            return TypeAheadResult(buffer = singlePrefix, matchedIndex = singleMatch)
        }
    }
    return null
}

internal fun isTypeAheadChar(ch: Char): Boolean =
    ch.isLetterOrDigit() || ch == '_' || ch == '-' || ch == '.'
