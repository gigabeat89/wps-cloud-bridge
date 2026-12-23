package th.gigabeat.wpscloudbridge.ui.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserSelectionLogicTest {

    private val items = listOf("a", "b", "c", "d", "e", "f", "g")

    @Test
    fun ctrlToggleIncludesCurrentlyFocusedItemWhenEnteringSelectionMode() {
        val res1 = BrowserSelectionReducer.ctrlToggle(
            orderedIds = items,
            currentSelected = emptySet(),
            focusedId = "b",
            itemId = "e"
        )
        assertEquals(setOf("b", "e"), res1.selectedIds)

        // Ctrl+Click on already-selected item unselects it
        val res2 = BrowserSelectionReducer.ctrlToggle(
            orderedIds = items,
            currentSelected = res1.selectedIds,
            focusedId = "e",
            itemId = "b"
        )
        assertEquals(setOf("e"), res2.selectedIds)

        // Ctrl+Click on last remaining item exits selection mode
        val res3 = BrowserSelectionReducer.ctrlToggle(
            orderedIds = items,
            currentSelected = res2.selectedIds,
            focusedId = "b",
            itemId = "e"
        )
        assertEquals(emptySet<String>(), res3.selectedIds)
    }

    @Test
    fun ctrlShiftSelectToExtendsAndShrinksRangePreservingOtherSelections() {
        // Select A, then Ctrl+Click C -> {a, c} with anchor=c, base={a}
        val r1 = BrowserSelectionReducer.toggleDirect(emptySet(), "a")
        val r2 = BrowserSelectionReducer.ctrlToggle(items, r1.selectedIds, focusedId = "a", itemId = "c")
        assertEquals(setOf("a", "c"), r2.selectedIds)

        // Ctrl+Shift+Click F -> {a, c, d, e, f}
        val r3 = BrowserSelectionReducer.rangeSelect(
            orderedIds = items,
            currentSelected = r2.selectedIds,
            currentAnchor = r2.anchor,
            focusedId = "c",
            targetId = "f",
            keepExisting = true
        )
        assertEquals(setOf("a", "c", "d", "e", "f"), r3.selectedIds)

        // Shrink range back to D -> {a, c, d} (e, f unselected!)
        val r4 = BrowserSelectionReducer.rangeSelect(
            orderedIds = items,
            currentSelected = r3.selectedIds,
            currentAnchor = r3.anchor,
            focusedId = "f",
            targetId = "d",
            keepExisting = true
        )
        assertEquals(setOf("a", "c", "d"), r4.selectedIds)
    }

    @Test
    fun ctrlClickUnselectThenCtrlShiftRangeUnselectsContiguousBlock() {
        val all = items.toSet()
        // Ctrl+Click C to unselect C -> anchor=(c, adding=false, base=all-c)
        val r1 = BrowserSelectionReducer.ctrlToggle(items, all, focusedId = "a", itemId = "c")
        assertEquals(setOf("a", "b", "d", "e", "f", "g"), r1.selectedIds)

        // Ctrl+Shift+Click E -> unselects c..e -> {a, b, f, g}
        val r2 = BrowserSelectionReducer.rangeSelect(
            orderedIds = items,
            currentSelected = r1.selectedIds,
            currentAnchor = r1.anchor,
            focusedId = "c",
            targetId = "e",
            keepExisting = true
        )
        assertEquals(setOf("a", "b", "f", "g"), r2.selectedIds)

        // Adjust unselect range back to D -> E is restored -> {a, b, e, f, g}
        val r3 = BrowserSelectionReducer.rangeSelect(
            orderedIds = items,
            currentSelected = r2.selectedIds,
            currentAnchor = r2.anchor,
            focusedId = "e",
            targetId = "d",
            keepExisting = true
        )
        assertEquals(setOf("a", "b", "e", "f", "g"), r3.selectedIds)
    }

    @Test
    fun ctrlShiftRangeOnAlreadySelectedBlockUnselectsIt() {
        // Select all via Ctrl+A (anchor = null), focus is on B
        val all = items.toSet()
        val res = BrowserSelectionReducer.rangeSelect(
            orderedIds = items,
            currentSelected = all,
            currentAnchor = null,
            focusedId = "b",
            targetId = "e",
            keepExisting = true
        )
        assertEquals(setOf("a", "f", "g"), res.selectedIds)
    }

    @Test
    fun shiftSelectFromFocusedAnchorSelectsContiguousRange() {
        val anchor = BrowserSelectionReducer.focusAnchor("b")
        val r1 = BrowserSelectionReducer.rangeSelect(
            orderedIds = items,
            currentSelected = emptySet(),
            currentAnchor = anchor,
            focusedId = "b",
            targetId = "e",
            keepExisting = false
        )
        assertEquals(setOf("b", "c", "d", "e"), r1.selectedIds)

        // Reverse direction: Shift+Click A -> {a, b}
        val r2 = BrowserSelectionReducer.rangeSelect(
            orderedIds = items,
            currentSelected = r1.selectedIds,
            currentAnchor = r1.anchor,
            focusedId = "e",
            targetId = "a",
            keepExisting = false
        )
        assertEquals(setOf("a", "b"), r2.selectedIds)
    }
}
