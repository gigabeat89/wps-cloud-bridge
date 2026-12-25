package th.gigabeat.wpscloudbridge.ui.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.domain.model.*

@Composable
internal fun FileSortField.heading(state: BrowserUiState) = stringResource(when (this) {
    FileSortField.NAME -> R.string.sort_name
    FileSortField.MODIFIED -> when (state.sidebarFilter) {
        SidebarFilter.CLOUD_FILES -> R.string.sort_modified
        SidebarFilter.RECENT_OPENED -> R.string.last_activity
        else -> R.string.last_opened
    }
    FileSortField.TYPE -> R.string.sort_type
    FileSortField.SIZE -> R.string.sort_size
})

private val SortRule.direction: String
    @Composable get() = when (field) {
        FileSortField.MODIFIED -> if (ascending) stringResource(R.string.oldest) else stringResource(R.string.newest)
        FileSortField.SIZE -> if (ascending) stringResource(R.string.smallest) else stringResource(R.string.largest)
        else -> if (ascending) stringResource(R.string.ascending) else stringResource(R.string.descending)
    }

@Composable
private fun SortArrow(rule: SortRule) {
    Icon(if (rule.ascending) Icons.Outlined.ArrowUpward else Icons.Outlined.ArrowDownward,
        rule.direction, Modifier.size(16.dp), MaterialTheme.colorScheme.primary)
}

@Composable
internal fun OrderIndicator(order: FileOrder, field: FileSortField) {
    val index = order.rules.indexOfFirst { it.field == field }
    if (index < 0) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        SortArrow(order.rules[index])
        if (order.rules.size > 1) Text("${index + 1}", color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
internal fun OrderButton(state: BrowserUiState, folders: Boolean, compact: Boolean, setOrder: (FileOrder) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val order = if (folders) state.folderOrder else state.order
    Box {
        TextButton({ open = true }, contentPadding = PaddingValues(horizontal = 6.dp)) {
            Icon(Icons.AutoMirrored.Outlined.Sort, if (folders) stringResource(R.string.sort_folders) else stringResource(R.string.sort_items), Modifier.size(20.dp))
            if (compact) {
                SortArrow(order.rules.first())
                if (order.rules.size > 1) Text(" ${order.rules.size}")
            } else {
                Row(Modifier.widthIn(max = 310.dp).horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically) {
                    order.rules.forEachIndexed { index, rule ->
                        Text(if (index == 0) " " else "  ·  ")
                        Text(rule.field.heading(state), maxLines = 1)
                        SortArrow(rule)
                    }
                }
            }
        }
        OrderMenu(open, { open = false }, state, folders, setOrder)
    }
}

@Composable
internal fun OrderMenu(
    open: Boolean, dismiss: () -> Unit, state: BrowserUiState, folders: Boolean,
    setOrder: (FileOrder) -> Unit
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    val order = if (folders) state.folderOrder else state.order
    val fields = FileSortField.entries.filterNot { folders && it == FileSortField.TYPE }
    DropdownMenu(open, dismiss) {
        Text(if (folders) stringResource(R.string.sort_folders_by) else stringResource(R.string.sort_by), Modifier.padding(horizontal = 16.dp),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        fields.forEach { field ->
            DropdownMenuItem({ Text(field.heading(state)) }, { dismiss(); setOrder(order.select(field)) },
                trailingIcon = { OrderIndicator(order, field) })
        }
        HorizontalDivider()
        DropdownMenuItem({ Text(stringResource(R.string.multi_sort), color = MaterialTheme.colorScheme.primary) },
            { dismiss(); editing = true }, trailingIcon = { Icon(Icons.Outlined.Tune, null) })
    }
    if (editing) {
        OrderDialog(state, order, fields, folders, { editing = false }) {
            setOrder(it)
            editing = false
        }
    }
}

private val rulesSaver = listSaver<List<SortRule>, String>(
    save = { rules -> rules.map { (if (it.ascending) "+" else "-") + it.field.name } },
    restore = { saved -> saved.map { SortRule(FileSortField.valueOf(it.drop(1)), it.startsWith("+")) } }
)

@Composable
private fun OrderDialog(
    state: BrowserUiState, order: FileOrder, fields: List<FileSortField>, folders: Boolean,
    dismiss: () -> Unit, apply: (FileOrder) -> Unit
) {
    var rules by rememberSaveable(stateSaver = rulesSaver) { mutableStateOf(order.rules) }
    val unused = fields.filter { field -> rules.none { it.field == field } }
    val colors = MaterialTheme.colorScheme
    AlertDialog(onDismissRequest = dismiss,
        title = { Text(if (folders) stringResource(R.string.sort_folders) else stringResource(R.string.sort_items)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.sort_hint), color = colors.onSurfaceVariant)
                rules.forEachIndexed { index, rule ->
                    key(rule.field) {
                        fun replace(next: SortRule) {
                            rules = rules.toMutableList().apply { this[index] = next }
                        }
                        BoxWithConstraints(Modifier.fillMaxWidth().background(colors.surfaceVariant, RoundedCornerShape(16.dp))
                            .padding(horizontal = 6.dp, vertical = 5.dp)) {
                            val narrow = maxWidth < 405.dp
                            val directionButton = @Composable {
                                TextButton({ replace(rule.copy(ascending = !rule.ascending)) }, Modifier.widthIn(min = 116.dp)) {
                                    SortArrow(rule)
                                    Text(" ${rule.direction}", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            Column {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(28.dp).background(colors.surface, CircleShape), contentAlignment = Alignment.Center) {
                                        Text("${index + 1}", color = colors.primary, style = MaterialTheme.typography.labelMedium)
                                    }
                                    Box(Modifier.weight(1f)) {
                                        FieldPicker(rule.field.heading(state), state, unused, add = false) { replace(SortRule(it)) }
                                    }
                                    if (!narrow) directionButton()
                                    if (index > 0) {
                                        IconButton({
                                            rules = rules.toMutableList().apply { add(index - 1, removeAt(index)) }
                                        }) { Icon(Icons.Outlined.KeyboardArrowUp, stringResource(R.string.move_up, rule.field.heading(state))) }
                                    } else if (!narrow && rules.size > 1) Spacer(Modifier.width(48.dp))
                                    if (rules.size > 1) IconButton({ rules = rules - rule }) {
                                        Icon(Icons.Outlined.Close, stringResource(R.string.remove_field, rule.field.heading(state)), Modifier.size(19.dp))
                                    }
                                }
                                if (narrow) Box(Modifier.padding(start = 28.dp)) { directionButton() }
                            }
                        }
                    }
                }
                if (unused.isNotEmpty()) FieldPicker(stringResource(R.string.add_field), state, unused, add = true) { rules = rules + SortRule(it) }
            }
        },
        dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.cancel)) } },
        confirmButton = { Button({ apply(FileOrder(rules)) }) { Text(stringResource(R.string.apply_sort)) } }
    )
}

@Composable
private fun FieldPicker(
    title: String, state: BrowserUiState, fields: List<FileSortField>, add: Boolean, select: (FileSortField) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box {
        if (fields.isEmpty()) {
            Text(title, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.labelLarge)
        } else {
            TextButton({ open = true }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                if (add) Icon(Icons.Outlined.Add, null, Modifier.size(20.dp))
                Text(title)
                if (!add) Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
            }
            DropdownMenu(open, { open = false }) {
                fields.forEach { field ->
                    DropdownMenuItem({ Text(field.heading(state)) }, { open = false; select(field) })
                }
            }
        }
    }
}
