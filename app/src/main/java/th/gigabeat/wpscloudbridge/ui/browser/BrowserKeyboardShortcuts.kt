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
    TOGGLE_SELECT_FOCUSED,
    EXTEND_SELECT_UP,
    EXTEND_SELECT_DOWN,
    NAVIGATE_UP,
    ESCAPE,
    MOVE_FOCUS_UP,
    MOVE_FOCUS_DOWN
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

    if (isShiftPressed && !isAltPressed) {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> BrowserShortcutAction.EXTEND_SELECT_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> BrowserShortcutAction.EXTEND_SELECT_DOWN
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
            KeyEvent.KEYCODE_F5 -> BrowserShortcutAction.REFRESH
            KeyEvent.KEYCODE_F2 -> BrowserShortcutAction.RENAME
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> BrowserShortcutAction.OPEN_FOCUSED
            KeyEvent.KEYCODE_FORWARD_DEL -> BrowserShortcutAction.DELETE
            KeyEvent.KEYCODE_DEL -> BrowserShortcutAction.NAVIGATE_UP
            KeyEvent.KEYCODE_SPACE -> BrowserShortcutAction.TOGGLE_SELECT_FOCUSED
            KeyEvent.KEYCODE_ESCAPE -> BrowserShortcutAction.ESCAPE
            KeyEvent.KEYCODE_DPAD_UP -> BrowserShortcutAction.MOVE_FOCUS_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> BrowserShortcutAction.MOVE_FOCUS_DOWN
            else -> null
        }
    }

    return null
}
