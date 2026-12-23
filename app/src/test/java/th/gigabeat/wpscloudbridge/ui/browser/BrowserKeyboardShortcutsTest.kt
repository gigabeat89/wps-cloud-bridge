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
            BrowserShortcutAction.TOGGLE_SELECT_FOCUSED,
            resolve(KeyEvent.KEYCODE_SPACE, ctrl = true, shift = true)
        )
        assertEquals(
            BrowserShortcutAction.TOGGLE_SELECT_FOCUSED,
            resolve(KeyEvent.KEYCODE_SPACE, shift = true)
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
        assertEquals(BrowserShortcutAction.QUICK_PREVIEW, resolve(KeyEvent.KEYCODE_SPACE))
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
        assertNull(resolve(KeyEvent.KEYCODE_SLASH, ctrl = true, dialogOpen = true))
    }

    @Test
    fun gridArrowKeysAndShortcutsHelpResolveCorrectly() {
        assertEquals(BrowserShortcutAction.MOVE_FOCUS_LEFT, resolve(KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(BrowserShortcutAction.MOVE_FOCUS_RIGHT, resolve(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertEquals(BrowserShortcutAction.EXTEND_SELECT_LEFT, resolve(KeyEvent.KEYCODE_DPAD_LEFT, shift = true))
        assertEquals(BrowserShortcutAction.EXTEND_SELECT_RIGHT, resolve(KeyEvent.KEYCODE_DPAD_RIGHT, shift = true))
        assertEquals(BrowserShortcutAction.NAVIGATE_UP, resolve(KeyEvent.KEYCODE_DPAD_LEFT, alt = true))

        assertEquals(BrowserShortcutAction.SHOW_SHORTCUTS, resolve(KeyEvent.KEYCODE_SLASH, ctrl = true))
        assertEquals(BrowserShortcutAction.SHOW_SHORTCUTS, resolve(KeyEvent.KEYCODE_SLASH, shift = true))
        assertEquals(BrowserShortcutAction.SHOW_SHORTCUTS, resolve(KeyEvent.KEYCODE_F1))
        assertNull(resolve(KeyEvent.KEYCODE_SLASH, shift = true, textFocused = true))
    }

    @Test
    fun computeNextFocusIndexHandlesGridRowsAndFolderToFileTransitions() {
        // 5 folders in 3-col grid: row0=[0,1,2], row1=[3,4]; 5 files in 3-col grid: row0=[5,6,7], row1=[8,9]
        assertEquals(0, computeNextFocusIndex(5, 10, -1, 3, 3, FocusDirection.DOWN))
        assertEquals(9, computeNextFocusIndex(5, 10, -1, 3, 3, FocusDirection.UP))

        // Left / Right move linearly across items
        assertEquals(1, computeNextFocusIndex(5, 10, 0, 3, 3, FocusDirection.RIGHT))
        assertEquals(0, computeNextFocusIndex(5, 10, 1, 3, 3, FocusDirection.LEFT))

        // Down inside folder grid (col 0 -> row1 col 0 = index 3; col 2 -> partial row1 clamps to index 4)
        assertEquals(3, computeNextFocusIndex(5, 10, 0, 3, 3, FocusDirection.DOWN))
        assertEquals(4, computeNextFocusIndex(5, 10, 2, 3, 3, FocusDirection.DOWN))

        // Down from last folder row (index 4, col 1) enters files row 0 col 1 (index 6)
        assertEquals(6, computeNextFocusIndex(5, 10, 4, 3, 3, FocusDirection.DOWN))

        // Up from files row 0 col 0 (index 5) jumps back into last folder row col 0 (index 3)
        assertEquals(3, computeNextFocusIndex(5, 10, 5, 3, 3, FocusDirection.UP))

        // Down inside files grid (index 5 -> index 8; index 7 -> partial last row clamps to 9)
        assertEquals(8, computeNextFocusIndex(5, 10, 5, 3, 3, FocusDirection.DOWN))
        assertEquals(9, computeNextFocusIndex(5, 10, 7, 3, 3, FocusDirection.DOWN))

        // List mode (fileColumns = 1): Up/Down steps by 1 inside files
        assertEquals(6, computeNextFocusIndex(0, 10, 5, 3, 1, FocusDirection.DOWN))
        assertEquals(4, computeNextFocusIndex(0, 10, 5, 3, 1, FocusDirection.UP))
    }

    @Test
    fun typeAheadMatchesPrefixCyclesSingleCharAndResetsAfterTimeout() {
        val names = listOf("Alpha.docx", "Budget.xlsx", "Report_Q1.pdf", "Report_Q2.pdf", "Resume.docx")

        // First 'r' jumps to Report_Q1.pdf (index 2)
        val m1 = resolveTypeAheadMatch(names, currentIndex = 0, typedChar = 'r', previousBuffer = "", elapsedMs = 2000L)
        assertEquals(TypeAheadResult("r", 2), m1)

        // Pressing 'r' again within timeout cycles to next 'r' entry (Report_Q2.pdf, index 3)
        val m2 = resolveTypeAheadMatch(names, currentIndex = 2, typedChar = 'r', previousBuffer = "r", elapsedMs = 200L)
        assertEquals(TypeAheadResult("r", 3), m2)

        // Typing 'r' then 'e' then 's' refines prefix to Resume.docx (index 4)
        val m3 = resolveTypeAheadMatch(names, currentIndex = 2, typedChar = 'e', previousBuffer = "r", elapsedMs = 150L)
        assertEquals(TypeAheadResult("re", 2), m3)
        val m4 = resolveTypeAheadMatch(names, currentIndex = 2, typedChar = 's', previousBuffer = "re", elapsedMs = 150L)
        assertEquals(TypeAheadResult("res", 4), m4)

        // After timeout, typing 'b' starts fresh buffer and jumps to Budget.xlsx (index 1)
        val m5 = resolveTypeAheadMatch(names, currentIndex = 4, typedChar = 'B', previousBuffer = "res", elapsedMs = 1200L)
        assertEquals(TypeAheadResult("b", 1), m5)

        // Non-matching multi-char falls back to single newly typed char ('a' -> Alpha.docx)
        val m6 = resolveTypeAheadMatch(names, currentIndex = 1, typedChar = 'a', previousBuffer = "b", elapsedMs = 100L)
        assertEquals(TypeAheadResult("a", 0), m6)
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
