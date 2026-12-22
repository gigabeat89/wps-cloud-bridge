package th.gigabeat.wpscloudbridge.ui.browser

import androidx.compose.foundation.background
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
import androidx.compose.ui.unit.dp
import th.gigabeat.wpscloudbridge.domain.model.*

internal fun FileSortField.heading(state: BrowserUiState) =
    if (this == FileSortField.MODIFIED && state.sidebarFilter != SidebarFilter.CLOUD_FILES) "เปิดล่าสุด" else label

private val SortRule.direction: String
    get() = when (field) {
        FileSortField.MODIFIED -> if (ascending) "เก่าสุดก่อน" else "ใหม่สุดก่อน"
        FileSortField.SIZE -> if (ascending) "เล็กไปใหญ่" else "ใหญ่ไปเล็ก"
        else -> if (ascending) "ก–ฮ  A–Z" else "ฮ–ก  Z–A"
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
            Icon(Icons.AutoMirrored.Outlined.Sort, if (folders) "เรียงโฟลเดอร์" else "เรียงรายการ", Modifier.size(20.dp))
            if (!compact) Text(" ${order.rules.first().field.heading(state)} ")
            SortArrow(order.rules.first())
            if (order.rules.size > 1) Text(" +${order.rules.size - 1}", style = MaterialTheme.typography.labelMedium)
        }
        OrderMenu(open, { open = false }, state, folders, setOrder)
    }
}

@Composable
internal fun OrderMenu(
    open: Boolean, dismiss: () -> Unit, state: BrowserUiState, folders: Boolean,
    setOrder: (FileOrder) -> Unit, before: @Composable () -> Unit = {}
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    val order = if (folders) state.folderOrder else state.order
    val fields = FileSortField.entries.filterNot { folders && it == FileSortField.TYPE }
    DropdownMenu(open, dismiss) {
        before()
        Text(if (folders) "เรียงโฟลเดอร์ตาม" else "เรียงตาม", Modifier.padding(horizontal = 16.dp),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        fields.forEach { field ->
            DropdownMenuItem({ Text(field.heading(state)) }, { dismiss(); setOrder(order.select(field)) },
                trailingIcon = { OrderIndicator(order, field) })
        }
        HorizontalDivider()
        DropdownMenuItem({ Text("เรียงหลายเกณฑ์…", color = MaterialTheme.colorScheme.primary) },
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
        title = { Text(if (folders) "เรียงโฟลเดอร์" else "เรียงรายการ") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("เรียงจากบนลงล่าง ถ้าค่าเท่ากันจะใช้เกณฑ์ถัดไป", color = colors.onSurfaceVariant)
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
                                        }) { Icon(Icons.Outlined.KeyboardArrowUp, "เลื่อน${rule.field.heading(state)}ขึ้นหนึ่งลำดับ") }
                                    } else if (!narrow && rules.size > 1) Spacer(Modifier.width(48.dp))
                                    if (rules.size > 1) IconButton({ rules = rules - rule }) {
                                        Icon(Icons.Outlined.Close, "ลบเกณฑ์${rule.field.heading(state)}", Modifier.size(19.dp))
                                    }
                                }
                                if (narrow) Box(Modifier.padding(start = 28.dp)) { directionButton() }
                            }
                        }
                    }
                }
                if (unused.isNotEmpty()) FieldPicker("เพิ่มเกณฑ์", state, unused, add = true) { rules = rules + SortRule(it) }
            }
        },
        dismissButton = { TextButton(dismiss) { Text("ยกเลิก") } },
        confirmButton = { Button({ apply(FileOrder(rules)) }) { Text("ใช้การเรียงนี้") } }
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
