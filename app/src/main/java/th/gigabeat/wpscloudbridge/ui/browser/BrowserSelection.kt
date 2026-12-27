package th.gigabeat.wpscloudbridge.ui.browser

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import th.gigabeat.wpscloudbridge.domain.model.CloudItem

internal class BrowserSelection(
    private val enabled: () -> Boolean,
    private val visibleItems: () -> List<CloudItem>
) {
    private val _selectedItemIds = MutableStateFlow<Set<String>>(emptySet())
    private var selectionAnchor: SelectionAnchor? = null
    val selectedIds: StateFlow<Set<String>> = _selectedItemIds

    fun clearIdsKeepingAnchor() {
        _selectedItemIds.value = emptySet()
    }

    fun retainVisible(items: List<CloudItem>) {
        val visible = items.mapTo(hashSetOf()) { it.selectionKey }
        _selectedItemIds.value = _selectedItemIds.value.intersect(visible)
        selectionAnchor = null
    }

    fun clearSelection() {
        _selectedItemIds.value = emptySet()
        selectionAnchor = null
    }

    fun setSelectionAnchor(itemId: String?) {
        if (!enabled()) return
        if (itemId == null) {
            selectionAnchor = null
            return
        }
        if (_selectedItemIds.value.isNotEmpty()) return
        selectionAnchor = BrowserSelectionReducer.focusAnchor(itemId)
    }

    fun toggleSelectItem(item: CloudItem) {
        if (!enabled()) return
        val result = BrowserSelectionReducer.toggleDirect(_selectedItemIds.value, item.selectionKey)
        _selectedItemIds.value = result.selectedIds
        selectionAnchor = result.anchor
    }

    fun handleModifierSelect(
        item: CloudItem,
        focusedId: String?,
        ctrl: Boolean,
        shift: Boolean
    ) {
        if (!enabled()) return
        val orderedIds = visibleItems().map { it.selectionKey }
        val result = when {
            shift -> BrowserSelectionReducer.rangeSelect(
                orderedIds = orderedIds,
                currentSelected = _selectedItemIds.value,
                currentAnchor = selectionAnchor,
                focusedId = focusedId,
                targetId = item.selectionKey,
                keepExisting = ctrl
            )
            ctrl -> BrowserSelectionReducer.ctrlToggle(
                orderedIds = orderedIds,
                currentSelected = _selectedItemIds.value,
                focusedId = focusedId,
                itemId = item.selectionKey
            )
            else -> BrowserSelectionReducer.toggleDirect(_selectedItemIds.value, item.selectionKey)
        }
        _selectedItemIds.value = result.selectedIds
        selectionAnchor = result.anchor
    }

    fun handleKeyboardRangeExtend(item: CloudItem, previousFocusId: String?) {
        if (!enabled()) return
        val orderedIds = visibleItems().map { it.selectionKey }
        val result = BrowserSelectionReducer.extendKeyboardRange(
            orderedIds = orderedIds,
            currentSelected = _selectedItemIds.value,
            currentAnchor = selectionAnchor,
            previousFocusId = previousFocusId,
            targetId = item.selectionKey
        )
        _selectedItemIds.value = result.selectedIds
        selectionAnchor = result.anchor
    }

    fun toggleSelectAllVisible() {
        if (!enabled()) return
        val visibleIds = visibleItems().mapTo(mutableSetOf()) { it.selectionKey }
        if (visibleIds.isEmpty()) return
        val current = _selectedItemIds.value
        _selectedItemIds.value = if (visibleIds.all { it in current }) emptySet() else visibleIds
        selectionAnchor = null
    }
}
