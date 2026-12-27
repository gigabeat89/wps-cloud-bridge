package th.gigabeat.wpscloudbridge.ui.browser

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import th.gigabeat.wpscloudbridge.data.local.db.AccountEntity
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.domain.model.CloudItem

class BrowserOperationsTest {
    private val first = AccountEntity("a", CloudProviderType.ONEDRIVE, "a@example.com", "A")
    private val second = AccountEntity("b", CloudProviderType.GOOGLE_DRIVE, "b@example.com", "B")
    private val file = CloudItem("1", "Notes.docx", "", false, accountId = first.id)
    private val other = file.copy(accountId = second.id)

    @Test fun failedAccountDoesNotHideOtherResults() = runBlocking {
        val failed = first.copy(id = "c")
        val results = searchAcrossAccounts(listOf(first, failed, second)) {
            when (it) {
                first -> {
                    yield()
                    listOf(file)
                }
                second -> listOf(other)
                else -> error("offline")
            }
        }
        assertEquals(listOf(file, other), results.items)
        assertEquals(listOf(failed), results.failed)
    }

    @Test(expected = CancellationException::class)
    fun cancellationIsNotReportedAsAnAccountFailure() {
        runBlocking {
            searchAcrossAccounts(listOf(first)) { throw CancellationException() }
        }
    }

    @Test fun selectAllUsesCurrentVisibleItemsAndSeparatesAccounts() {
        var visible = listOf(file, other)
        val selection = BrowserSelection({ true }, { visible })
        selection.toggleSelectAllVisible()
        assertEquals(setOf(file.selectionKey, other.selectionKey), selection.selectedIds.value)
        selection.toggleSelectAllVisible()
        assertTrue(selection.selectedIds.value.isEmpty())
        visible = listOf(other)
        selection.toggleSelectAllVisible()
        assertEquals(setOf(other.selectionKey), selection.selectedIds.value)
    }

    @Test fun changingFilterDropsHiddenSelectionsEvenAfterReturningToAll() {
        val sheet = file.copy(id = "2", name = "Budget.xlsx")
        val items = listOf(file, sheet)
        val selection = BrowserSelection({ true }, { items })
        selection.toggleSelectAllVisible()
        val original = selection.selectedIds.value
        selection.retainVisible(items.filter { FileTypeFilter.EXCEL.matches(it) })
        assertEquals(setOf(sheet.selectionKey), selection.selectedIds.value)
        selection.retainVisible(items)
        assertEquals(setOf(sheet.selectionKey), selection.selectedIds.value)
        val stale = BrowserUiState(items = items, selectedItemIds = original, typeFilter = FileTypeFilter.EXCEL)
        assertEquals(listOf(sheet), stale.selectedItems)
    }

    @Test fun disabledSelectionIgnoresKeyboardAndPointerActions() {
        val selection = BrowserSelection({ false }, { error("Should not read items") })
        selection.toggleSelectItem(file)
        selection.handleKeyboardRangeExtend(other, file.selectionKey)
        selection.handleModifierSelect(file, other.selectionKey, ctrl = false, shift = true)
        selection.toggleSelectAllVisible()
        assertTrue(selection.selectedIds.value.isEmpty())
    }
}
