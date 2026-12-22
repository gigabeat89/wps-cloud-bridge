package th.gigabeat.wpscloudbridge.ui.browser

import org.junit.Assert.assertEquals
import org.junit.Test
import th.gigabeat.wpscloudbridge.data.local.decodeOrder
import th.gigabeat.wpscloudbridge.data.local.encodeSecondary
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.domain.model.FileOrder
import th.gigabeat.wpscloudbridge.domain.model.FileSortField.*
import th.gigabeat.wpscloudbridge.domain.model.SortRule

class MultiSortTest {
    private val typeDate = FileOrder(listOf(SortRule(TYPE), SortRule(MODIFIED)))
    private val state = BrowserUiState(order = typeDate, items = listOf(
        CloudItem("a", "A.pdf", "", false, 300, 20),
        CloudItem("b", "B.xlsx", "", false, 100, 10),
        CloudItem("c", "C.pdf", "", false, 200, 30),
        CloudItem("d", "D.xlsx", "", false, 400, 15)
    ))

    private fun BrowserUiState.ids() = browserEntries().joinToString("") { it.key }

    @Test fun typeAscendingAndNewestFirstWithinEachType() {
        assertEquals("dbca", state.ids())
        assertEquals("bdac", state.copy(order = typeDate.select(MODIFIED)).ids())
        assertEquals("cadb", state.copy(order = typeDate.select(TYPE)).ids())
    }

    @Test fun sizeAndNameBreakTiesOnlyAfterTypeAndDate() {
        val rows = state.items + listOf(
            CloudItem("e", "E.pdf", "", false, 100, 30),
            CloudItem("f", "F.pdf", "", false, 100, 30)
        )
        val order = FileOrder(typeDate.rules + SortRule(SIZE, true) + SortRule(NAME, false))
        assertEquals("dbfeca", state.copy(items = rows, order = order).ids())
    }

    @Test fun foldersCanUseTheirOwnTieBreakWhileMixedUsesSharedOrder() {
        val rows = state.items + listOf(
            CloudItem("x", "X", "", true, 10, 40),
            CloudItem("z", "Z", "", true, 10, 50)
        )
        val grouped = state.copy(items = rows, folderOrder = FileOrder(listOf(SortRule(SIZE), SortRule(NAME))))
        assertEquals("xzdbca", grouped.ids())
        assertEquals("dbcazx", grouped.copy(groupFolders = false).ids())
    }

    @Test fun primaryChangeKeepsSecondaryDirectionAndPriority() {
        assertEquals(listOf(SortRule(SIZE), SortRule(MODIFIED)), typeDate.select(SIZE).rules)
        assertEquals(typeDate, typeDate.select(MODIFIED).select(MODIFIED))
    }

    @Test fun legacyOrInvalidSettingsDoNotDiscardPrimarySort() {
        val first = SortRule(SIZE, true)
        assertEquals(FileOrder(SIZE, true), decodeOrder(first, ""))
        assertEquals(listOf(first, SortRule(NAME)), decodeOrder(first,
            "SIZE:false,REMOVED:true,TYPE:bad,NAME:true,NAME:false").rules)
    }

    @Test fun savedRulesRestoreInOrderWithDirections() {
        val order = FileOrder(typeDate.rules + SortRule(SIZE, true) + SortRule(NAME, false))
        assertEquals(order, decodeOrder(order.rules.first(), order.encodeSecondary()))
    }
}
