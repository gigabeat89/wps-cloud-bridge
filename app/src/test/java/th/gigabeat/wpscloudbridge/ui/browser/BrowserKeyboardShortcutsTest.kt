package th.gigabeat.wpscloudbridge.ui.browser

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BrowserKeyboardShortcutsTest {

    @Test
    fun ctrlShortcutsMapCorrectlyWhenNotTyping() {
        assertEquals(
            BrowserShortcutAction.FOCUS_SEARCH,
            resolve(KeyEvent.KEYCODE_F, ctrl = true)
        )
        assertEquals(
            BrowserShortcutAction.REFRESH,
            resolve(KeyEvent.KEYCODE_R, ctrl = true)
        )
        assertEquals(
            BrowserShortcutAction.SELECT_ALL,
            resolve(KeyEvent.KEYCODE_A, ctrl = true)
        )
        assertEquals(
            BrowserShortcutAction.COPY,
            resolve(KeyEvent.KEYCODE_C, ctrl = true)
        )
        assertEquals(
            BrowserShortcutAction.CUT,
            resolve(KeyEvent.KEYCODE_X, ctrl = true)
        )
        assertEquals(
            BrowserShortcutAction.PASTE,
            resolve(KeyEvent.KEYCODE_V, ctrl = true)
        )
        assertEquals(
            BrowserShortcutAction.DELETE,
            resolve(KeyEvent.KEYCODE_DEL, ctrl = true)
        )
        assertEquals(
            BrowserShortcutAction.OPEN_FOCUSED,
            resolve(KeyEvent.KEYCODE_ENTER, ctrl = true)
        )
        assertEquals(
            BrowserShortcutAction.OPEN_FOCUSED,
            resolve(KeyEvent.KEYCODE_NUMPAD_ENTER, ctrl = true)
        )
        assertEquals(
            BrowserShortcutAction.TOGGLE_SELECT_FOCUSED,
            resolve(KeyEvent.KEYCODE_SPACE, ctrl = true)
        )
        assertEquals(
            BrowserShortcutAction.EXTEND_SELECT_UP,
            resolve(KeyEvent.KEYCODE_DPAD_UP, shift = true)
        )
        assertEquals(
            BrowserShortcutAction.EXTEND_SELECT_DOWN,
            resolve(KeyEvent.KEYCODE_DPAD_DOWN, shift = true)
        )
        assertEquals(
            BrowserShortcutAction.EXTEND_SELECT_UP,
            resolve(KeyEvent.KEYCODE_DPAD_UP, ctrl = true, shift = true)
        )
        assertEquals(
            BrowserShortcutAction.EXTEND_SELECT_DOWN,
            resolve(KeyEvent.KEYCODE_DPAD_DOWN, ctrl = true, shift = true)
        )
    }

    @Test
    fun singleKeyShortcutsMapCorrectly() {
        assertEquals(BrowserShortcutAction.REFRESH, resolve(KeyEvent.KEYCODE_F5))
        assertEquals(BrowserShortcutAction.RENAME, resolve(KeyEvent.KEYCODE_F2))
        assertEquals(BrowserShortcutAction.RENAME, resolve(KeyEvent.KEYCODE_R, alt = true))
        assertEquals(BrowserShortcutAction.OPEN_FOCUSED, resolve(KeyEvent.KEYCODE_ENTER))
        assertEquals(BrowserShortcutAction.OPEN_FOCUSED, resolve(KeyEvent.KEYCODE_NUMPAD_ENTER))
        assertEquals(BrowserShortcutAction.DELETE, resolve(KeyEvent.KEYCODE_FORWARD_DEL))
        assertEquals(BrowserShortcutAction.NAVIGATE_UP, resolve(KeyEvent.KEYCODE_DEL))
        assertEquals(BrowserShortcutAction.NAVIGATE_UP, resolve(KeyEvent.KEYCODE_DPAD_LEFT, alt = true))
        assertEquals(BrowserShortcutAction.PROPERTIES, resolve(KeyEvent.KEYCODE_ENTER, alt = true))
        assertEquals(BrowserShortcutAction.PROPERTIES, resolve(KeyEvent.KEYCODE_NUMPAD_ENTER, alt = true))
        assertEquals(BrowserShortcutAction.TOGGLE_SELECT_FOCUSED, resolve(KeyEvent.KEYCODE_SPACE))
        assertEquals(BrowserShortcutAction.ESCAPE, resolve(KeyEvent.KEYCODE_ESCAPE))
        assertEquals(BrowserShortcutAction.MOVE_FOCUS_UP, resolve(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(BrowserShortcutAction.MOVE_FOCUS_DOWN, resolve(KeyEvent.KEYCODE_DPAD_DOWN))
    }

    @Test
    fun textInputFocusProtectsTypingAndEditingKeys() {
        assertNull(resolve(KeyEvent.KEYCODE_C, ctrl = true, textFocused = true))
        assertNull(resolve(KeyEvent.KEYCODE_V, ctrl = true, textFocused = true))
        assertNull(resolve(KeyEvent.KEYCODE_A, ctrl = true, textFocused = true))
        assertNull(resolve(KeyEvent.KEYCODE_R, alt = true, textFocused = true))
        assertNull(resolve(KeyEvent.KEYCODE_DEL, textFocused = true))
        assertNull(resolve(KeyEvent.KEYCODE_FORWARD_DEL, textFocused = true))
        assertNull(resolve(KeyEvent.KEYCODE_ENTER, textFocused = true))
        assertNull(resolve(KeyEvent.KEYCODE_ENTER, alt = true, textFocused = true))
        assertNull(resolve(KeyEvent.KEYCODE_SPACE, textFocused = true))
        assertNull(resolve(KeyEvent.KEYCODE_F2, textFocused = true))

        // Escape and Ctrl+F still work from search input
        assertEquals(BrowserShortcutAction.ESCAPE, resolve(KeyEvent.KEYCODE_ESCAPE, textFocused = true))
        assertEquals(BrowserShortcutAction.FOCUS_SEARCH, resolve(KeyEvent.KEYCODE_F, ctrl = true, textFocused = true))
    }

    @Test
    fun openDialogDisablesAllBrowserShortcuts() {
        assertNull(resolve(KeyEvent.KEYCODE_F, ctrl = true, dialogOpen = true))
        assertNull(resolve(KeyEvent.KEYCODE_F5, dialogOpen = true))
        assertNull(resolve(KeyEvent.KEYCODE_F2, dialogOpen = true))
        assertNull(resolve(KeyEvent.KEYCODE_ENTER, alt = true, dialogOpen = true))
        assertNull(resolve(KeyEvent.KEYCODE_SPACE, dialogOpen = true))
        assertNull(resolve(KeyEvent.KEYCODE_ESCAPE, dialogOpen = true))
        assertNull(resolve(KeyEvent.KEYCODE_FORWARD_DEL, dialogOpen = true))
    }

    private fun resolve(
        keyCode: Int,
        ctrl: Boolean = false,
        alt: Boolean = false,
        shift: Boolean = false,
        meta: Boolean = false,
        textFocused: Boolean = false,
        dialogOpen: Boolean = false
    ) = resolveBrowserShortcut(
        keyCode = keyCode,
        isCtrlPressed = ctrl,
        isAltPressed = alt,
        isShiftPressed = shift,
        isMetaPressed = meta,
        isTextInputFocused = textFocused,
        hasDialogOpen = dialogOpen
    )
}
