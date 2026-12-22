package th.gigabeat.wpscloudbridge.ui.browser

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.ViewSidebar
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.local.db.*
import th.gigabeat.wpscloudbridge.domain.model.*
import th.gigabeat.wpscloudbridge.ui.theme.*
import th.gigabeat.wpscloudbridge.util.FileUtils

internal val SidebarFilter.title: String @Composable get() = when (this) {
    SidebarFilter.CLOUD_FILES -> stringResource(R.string.all_files)
    SidebarFilter.RECENT_OPENED -> stringResource(R.string.recent)
    SidebarFilter.PINNED_OFFLINE -> stringResource(R.string.offline)
    SidebarFilter.PENDING_SYNC -> stringResource(R.string.pending_sync)
}

@Composable
internal fun BrowserSidebar(
    state: BrowserUiState,
    modifier: Modifier,
    select: (AccountEntity) -> Unit,
    add: () -> Unit,
    remove: (AccountEntity) -> Unit,
    navigate: (SidebarFilter) -> Unit,
    openPinned: (PinnedFolder) -> Unit,
    unpinFolder: (PinnedFolder) -> Unit,
    settings: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    Column(modifier.fillMaxHeight().background(sideGradient()).padding(horizontal = 16.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Row(Modifier.padding(start = 8.dp, top = 30.dp, bottom = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                BridgeMark(42.dp)
                Spacer(Modifier.width(12.dp))
                Text("WPS Cloud Bridge", style = t.titleLarge, fontWeight = FontWeight.Bold)
            }
            Text(stringResource(R.string.shortcuts), Modifier.padding(start = 14.dp, bottom = 6.dp), c.onSurfaceVariant, style = t.labelMedium)
            for (filter in SidebarFilter.entries) {
                if (filter == SidebarFilter.CLOUD_FILES) continue
                val icon = when (filter) {
                    SidebarFilter.CLOUD_FILES -> Icons.Outlined.CloudQueue
                    SidebarFilter.RECENT_OPENED -> Icons.Outlined.Schedule
                    SidebarFilter.PINNED_OFFLINE -> Icons.Outlined.PushPin
                    SidebarFilter.PENDING_SYNC -> Icons.Outlined.CloudSync
                }
                val count = when (filter) {
                    SidebarFilter.PENDING_SYNC -> state.attentionCount
                    SidebarFilter.PINNED_OFFLINE -> state.trackedFiles.count { it.isPinned }
                    else -> 0
                }
                SideAction(filter.title, icon, state.sidebarFilter == filter, count, filter == SidebarFilter.PENDING_SYNC) {
                    navigate(filter)
                }
            }
            if (state.pinnedFolders.isNotEmpty()) {
                val accountsById = state.accounts.associateBy { it.id }
                Text(stringResource(R.string.pinned_folders), Modifier.padding(start = 14.dp, top = 22.dp, bottom = 8.dp),
                    c.onSurfaceVariant, style = t.labelMedium)
                state.pinnedFolders.forEach { folder ->
                    key(folder.key) {
                        val active = state.sidebarFilter == SidebarFilter.CLOUD_FILES &&
                            state.selectedAccountId == folder.accountId &&
                            state.currentFolderId == folder.folderId
                        val account = accountsById[folder.accountId]
                        val parentNames = folder.breadcrumbs.drop(1).dropLast(1).map { it.name }.filter { it.isNotBlank() }
                        val subtitle = buildList {
                            account?.provider?.displayName?.let(::add)
                            if (parentNames.isNotEmpty()) add(parentNames.joinToString(" / "))
                        }.joinToString(" · ")
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp))
                                .background(if (active) c.primaryContainer else Color.Transparent)
                                .semantics { selected = active }.clickable { openPinned(folder) }
                                .padding(start = 12.dp, top = 7.dp, bottom = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FolderArt(folder.name, 26.dp)
                            Column(Modifier.weight(1f).padding(start = 11.dp)) {
                                Text(folder.name, color = if (active) c.onPrimaryContainer else c.onSurface,
                                    style = t.bodyLarge, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (subtitle.isNotEmpty()) {
                                    Text(subtitle, style = t.labelSmall, color = c.onSurfaceVariant,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            var options by remember { mutableStateOf(false) }
                            Box {
                                IconButton({ options = true }, Modifier.size(36.dp)) {
                                    Icon(Icons.Outlined.MoreHoriz, stringResource(R.string.more_options),
                                        tint = c.onSurfaceVariant, modifier = Modifier.size(18.dp))
                                }
                                DropdownMenu(options, { options = false }) {
                                    DropdownMenuItem(
                                        { Text(stringResource(R.string.unpin)) },
                                        { options = false; unpinFolder(folder) },
                                        leadingIcon = { Icon(Icons.Outlined.PushPin, null) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Text(stringResource(R.string.accounts), Modifier.padding(start = 14.dp, top = 24.dp, bottom = 9.dp),
                c.onSurfaceVariant, style = t.labelMedium)
            state.accounts.forEach { account ->
                key(account.id) {
                    val active = state.sidebarFilter == SidebarFilter.CLOUD_FILES && account.id == state.selectedAccountId
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp))
                            .background(if (active) c.primaryContainer else Color.Transparent)
                            .semantics { selected = active }.clickable { select(account) }
                            .padding(start = 13.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ProviderIcon(account.provider)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(account.provider.displayName, color = if (active) c.onPrimaryContainer else c.onSurface,
                                style = t.bodyLarge, fontWeight = FontWeight.Medium)
                            Text(account.email, style = t.labelSmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        var options by remember { mutableStateOf(false) }
                        Box {
                            IconButton({ options = true }) {
                                Icon(Icons.Outlined.MoreHoriz, stringResource(R.string.manage_account), tint = c.onSurfaceVariant, modifier = Modifier.size(20.dp))
                            }
                            DropdownMenu(options, { options = false }) {
                                DropdownMenuItem({ Text(stringResource(R.string.remove_account), color = c.error) }, { options = false; remove(account) },
                                    leadingIcon = { Icon(Icons.Outlined.PersonRemove, null, tint = c.error) })
                            }
                        }
                    }
                }
            }
            SideAction(stringResource(R.string.add_account), Icons.Outlined.AddCircleOutline, click = add)
            Spacer(Modifier.height(25.dp))
        }
        state.selectedAccount?.takeIf { it.quotaTotalBytes > 0 }?.let { account ->
            val fraction = (account.quotaUsedBytes.toFloat() / account.quotaTotalBytes).coerceIn(0f, 1f)
            Column(Modifier.padding(horizontal = 14.dp, vertical = 19.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row {
                    Text(stringResource(R.string.provider_storage, account.provider.displayName), Modifier.weight(1f), style = t.labelMedium, fontWeight = FontWeight.Bold)
                    Text("${(fraction * 100).toInt()}%", color = c.onSurfaceVariant, style = t.labelSmall)
                }
                Box(Modifier.fillMaxWidth().height(6.dp).background(c.outline.copy(.18f), CircleShape)) {
                    Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(
                        Brush.horizontalGradient(listOf(RoyalBlue, Color(0xFF56BEFF))), CircleShape))
                }
                Text(stringResource(R.string.quota, FileUtils.formatBytes(account.quotaUsedBytes), FileUtils.formatBytes(account.quotaTotalBytes)),
                    style = t.labelSmall, color = c.onSurfaceVariant)
            }
        }
        HorizontalDivider()
        Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { SideAction(stringResource(R.string.settings), Icons.Outlined.Settings, click = settings) }
            IconButton(LocalToggleTheme.current) {
                Icon(if (LocalDark.current) Icons.Outlined.LightMode else Icons.Outlined.DarkMode, stringResource(R.string.toggle_theme))
            }
        }
    }
}

@Composable
private fun SideAction(title: String, icon: ImageVector, active: Boolean = false, count: Int = 0,
                       attention: Boolean = false, click: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 53.dp).clip(RoundedCornerShape(14.dp))
        .background(if (active) c.primaryContainer else Color.Transparent)
        .semantics { selected = active }.clickable(onClick = click).padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(icon, null, Modifier.size(23.dp), c.primary)
        Text(title, Modifier.weight(1f), if (active) c.onPrimaryContainer else c.onSurface,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
        if (count > 0) {
            Text("$count", Modifier.background(if (attention) Color(0xFFFFAB3F) else Color.Transparent, CircleShape)
                .padding(horizontal = 7.dp, vertical = 1.dp),
                if (attention) Color(0xFF472500) else c.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
internal fun BrowserHeader(
    state: BrowserUiState, toggle: () -> Unit, allFiles: () -> Unit, navigate: (Int) -> Unit,
    change: (String) -> Unit, submit: () -> Unit, refresh: () -> Unit,
    view: (FileViewMode) -> Unit, folder: () -> Unit, create: (NewDocumentType) -> Unit,
    togglePinCurrent: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val cloud = state.sidebarFilter == SidebarFilter.CLOUD_FILES && state.selectedAccount != null
    val nested = cloud && state.breadcrumbs.size > 1
    val title = when {
        nested -> state.breadcrumbs.last().name
        cloud -> state.selectedAccount!!.provider.displayName
        else -> state.sidebarFilter.title
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth < 780.dp
        val narrow = maxWidth < 520.dp
        Column(Modifier.padding(top = if (compact) 10.dp else 26.dp, bottom = if (compact) 8.dp else 22.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (narrow) 2.dp else 12.dp)) {
                IconButton(toggle) { Icon(Icons.AutoMirrored.Outlined.ViewSidebar, stringResource(R.string.sidebar), tint = c.primary) }
                if (state.sidebarFilter != SidebarFilter.CLOUD_FILES) IconButton(allFiles) {
                    Icon(Icons.Outlined.ChevronLeft, stringResource(R.string.all_files), tint = c.primary)
                }
                if (nested && !narrow) IconButton({ navigate(state.breadcrumbs.lastIndex - 1) }) {
                    Icon(Icons.Outlined.ChevronLeft, stringResource(R.string.back), tint = c.primary)
                }
                Text(title, Modifier.weight(1f), style = if (compact) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (nested) {
                    val pinnedNow = state.isCurrentFolderPinned
                    IconButton(togglePinCurrent) {
                        Icon(
                            imageVector = if (pinnedNow) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                            contentDescription = stringResource(if (pinnedNow) R.string.unpin_folder else R.string.pin_folder),
                            modifier = Modifier.size(21.dp).rotate(if (pinnedNow) 28f else 0f),
                            tint = if (pinnedNow) c.primary else c.onSurfaceVariant
                        )
                    }
                }
                if (cloud && !compact) {
                    SearchBox(state.searchQuery, change, submit, Modifier.width((this@BoxWithConstraints.maxWidth * .27f).coerceAtMost(300.dp)))
                    IconButton(refresh) { Icon(Icons.Outlined.Refresh, stringResource(R.string.refresh), tint = c.primary) }
                }
                if (!narrow && state.accounts.isNotEmpty()) ViewSwitcher(state.viewMode, view)
                if (cloud) {
                    var open by remember { mutableStateOf(false) }
                    Box {
                        Button({ open = true }, Modifier.heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = if (narrow) 12.dp else 20.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue, contentColor = Color.White)) {
                            Icon(Icons.Outlined.Add, null)
                            Text(stringResource(R.string.create_button), Modifier.padding(start = 4.dp))
                        }
                        DropdownMenu(open, { open = false }) {
                            DropdownMenuItem({ Text(stringResource(R.string.new_folder)) }, { open = false; folder() },
                                leadingIcon = { FolderArt("", 36.dp) })
                            HorizontalDivider()
                            NewDocumentType.entries.forEach { type ->
                                DropdownMenuItem({ Text(type.label) }, { open = false; create(type) },
                                    leadingIcon = { Paper(type.extension) }, modifier = Modifier.heightIn(min = 58.dp))
                            }
                        }
                    }
                }
            }
            if (compact && state.accounts.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (cloud) {
                        SearchBox(state.searchQuery, change, submit, Modifier.weight(1f))
                        IconButton(refresh) { Icon(Icons.Outlined.Refresh, stringResource(R.string.refresh), tint = c.primary) }
                    } else Spacer(Modifier.weight(1f))
                    if (narrow) ViewSwitcher(state.viewMode, view)
                }
            }
            if (nested) {
                val scroll = rememberScrollState()
                LaunchedEffect(state.currentFolderId) { scroll.scrollTo(scroll.maxValue) }
                Row(Modifier.horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
                    state.breadcrumbs.forEachIndexed { index, crumb ->
                        if (index > 0) Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), c.onSurfaceVariant)
                        TextButton({ navigate(index) }) { Text(crumb.name.ifEmpty { stringResource(R.string.home) }, maxLines = 1) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchBox(query: String, change: (String) -> Unit, submit: () -> Unit, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    val search = { focus.clearFocus(); submit() }
    BasicTextField(query, change, modifier.clip(RoundedCornerShape(15.dp)).background(c.surfaceVariant),
        singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.onSurface),
        cursorBrush = SolidColor(c.primary), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { search() })) { field ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(search) { Icon(Icons.Outlined.Search, stringResource(R.string.search), tint = c.onSurfaceVariant) }
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text(stringResource(R.string.search_files), color = c.onSurfaceVariant, maxLines = 1)
                field()
            }
            if (query.isNotEmpty()) IconButton({ change(""); search() }) {
                Icon(Icons.Outlined.Cancel, stringResource(R.string.clear_search), tint = c.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ViewSwitcher(mode: FileViewMode, view: (FileViewMode) -> Unit) {
    Segments(listOf(FileViewMode.DETAILS, FileViewMode.GRID), mode, view, equalWidth = false) {
        if (it == FileViewMode.DETAILS) Icon(Icons.AutoMirrored.Outlined.FormatListBulleted, stringResource(it.label))
        else Icon(Icons.Outlined.GridView, stringResource(it.label), Modifier.size(21.dp))
    }
}
