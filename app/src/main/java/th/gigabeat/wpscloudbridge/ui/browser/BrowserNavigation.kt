package th.gigabeat.wpscloudbridge.ui.browser

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription as semanticsContentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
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
    dropEnabled: Boolean = true,
    hasAllFilesAccess: Boolean = true,
    select: (AccountEntity) -> Unit,
    reauthenticate: (AccountEntity) -> Unit = {},
    rename: (AccountEntity) -> Unit = {},
    remove: (AccountEntity) -> Unit,
    navigate: (SidebarFilter) -> Unit,
    openPinned: (PinnedFolder) -> Unit,
    unpinFolder: (PinnedFolder) -> Unit,
    toggleShortcuts: () -> Unit,
    togglePinnedFolders: () -> Unit,
    toggleSidebar: () -> Unit,
    showKeyboardShortcuts: () -> Unit,
    settings: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val dragController = LocalFileDragDropController.current
    BoxWithConstraints(modifier.fillMaxHeight().background(sideGradient())) {
        val slim = maxWidth < 286.dp
        Column(Modifier.fillMaxSize().padding(horizontal = if (slim) 8.dp else 16.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 6.dp, top = 24.dp, bottom = 22.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BridgeMark(36.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (slim) "Cloud Bridge" else "WPS Cloud Bridge",
                        modifier = Modifier.weight(1f),
                        style = t.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    IconButton(onClick = toggleSidebar, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Outlined.Menu, stringResource(R.string.sidebar), tint = c.onSurface)
                    }
                }
                CollapsibleSectionHeader(
                    title = stringResource(R.string.shortcuts),
                    expanded = state.shortcutsExpanded,
                    badgeCount = if (!state.shortcutsExpanded) state.attentionCount else 0,
                    attention = true,
                    onToggle = toggleShortcuts,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                AnimatedVisibility(visible = state.shortcutsExpanded) {
                    Column {
                        for (filter in SidebarFilter.entries) {
                            if (filter == SidebarFilter.CLOUD_FILES) continue
                            val icon = when (filter) {
                                SidebarFilter.CLOUD_FILES -> Icons.Outlined.CloudQueue
                                SidebarFilter.RECENT_OPENED -> Icons.Outlined.Schedule
                                SidebarFilter.PINNED_OFFLINE -> if (state.sidebarFilter == filter) Icons.Filled.CloudDone else Icons.Outlined.CloudDone
                                SidebarFilter.PENDING_SYNC -> Icons.Outlined.CloudSync
                            }
                            val count = when (filter) {
                                SidebarFilter.PENDING_SYNC -> state.attentionCount
                                SidebarFilter.PINNED_OFFLINE -> state.offlineFiles.size
                                else -> 0
                            }
                            SideAction(filter.title, icon, state.sidebarFilter == filter, count, filter == SidebarFilter.PENDING_SYNC) {
                                navigate(filter)
                            }
                        }
                    }
                }
                if (state.pinnedFolders.isNotEmpty()) {
                    val accountsById = state.accounts.associateBy { it.id }
                    val pinnedResolvedLabels = remember(state.accounts) {
                        AccountLabels.resolveAll(state.accounts)
                    }
                    CollapsibleSectionHeader(
                        title = stringResource(R.string.pinned_folders),
                        expanded = state.pinnedFoldersExpanded,
                        badgeCount = if (!state.pinnedFoldersExpanded) state.pinnedFolders.size else 0,
                        attention = false,
                        onToggle = togglePinnedFolders,
                        modifier = Modifier.padding(top = 18.dp, bottom = 4.dp)
                    )
                    AnimatedVisibility(visible = state.pinnedFoldersExpanded) {
                        Column {
                            state.pinnedFolders.forEach { folder ->
                                key(folder.key) {
                                    val active = state.sidebarFilter == SidebarFilter.CLOUD_FILES &&
                                        state.selectedAccountId == folder.accountId &&
                                        state.currentFolderId == folder.folderId
                                    val account = accountsById[folder.accountId]
                                    val parentNames = folder.breadcrumbs.drop(1).dropLast(1).map { it.name }.filter { it.isNotBlank() }
                                    val accountLabel = when {
                                        account == null -> null
                                        account.provider.isCloud -> pinnedResolvedLabels[account.id]
                                            ?: AccountLabels.resolveFor(account, state.accounts)
                                        else -> account.provider.localizedDisplayName()
                                    }
                                    val subtitle = buildList {
                                        accountLabel?.let(::add)
                                        if (parentNames.isNotEmpty()) add(parentNames.joinToString(" / "))
                                    }.joinToString(" · ")
                                    val dropTarget = remember(folder) { FileDropTarget.PinnedDestination(folder) }
                                    val canDropHere = dropEnabled && account != null && (account.provider.isCloud || hasAllFilesAccess)
                                    val isDropHovered = dragController?.isTargetHovered(dropTarget.id) == true
                                    val rowShape = RoundedCornerShape(15.dp)
                                    Row(
                                        Modifier.fillMaxWidth()
                                            .fileDropTarget(
                                                target = dropTarget,
                                                enabled = canDropHere,
                                                priority = DROP_PRIORITY_NAVIGATION,
                                                clipToListViewport = false
                                            )
                                            .clip(rowShape)
                                            .background(
                                                when {
                                                    isDropHovered -> c.primaryContainer
                                                    active -> c.primaryContainer
                                                    else -> Color.Transparent
                                                }
                                            )
                                            .then(
                                                if (isDropHovered) Modifier.border(2.dp, c.primary, rowShape)
                                                else Modifier
                                            )
                                            .semantics { selected = active }.clickable { openPinned(folder) }
                                            .padding(start = 12.dp, top = 7.dp, bottom = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        FolderArt(folder.name, 26.dp)
                                        Column(Modifier.weight(1f).padding(start = 11.dp)) {
                                            Text(folder.name, color = if (active || isDropHovered) c.onPrimaryContainer else c.onSurface,
                                                style = t.bodyLarge, fontWeight = if (active || isDropHovered) FontWeight.SemiBold else FontWeight.Medium,
                                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            if (subtitle.isNotEmpty()) {
                                                Text(subtitle, style = t.labelSmall, color = c.onSurfaceVariant,
                                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                        if (isDropHovered) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Outlined.DriveFileMove,
                                                contentDescription = stringResource(R.string.drag_drop_here),
                                                tint = c.primary,
                                                modifier = Modifier.padding(end = 10.dp).size(20.dp)
                                            )
                                        } else {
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
                        }
                    }
                }
                val resolvedLabels = remember(state.accounts) {
                    AccountLabels.resolveAll(state.accounts)
                }
                val localAccounts = remember(state.accounts) { state.accounts.filter { !it.provider.isCloud } }
                val cloudAccounts = remember(state.accounts) { state.accounts.filter { it.provider.isCloud } }
                if (localAccounts.isNotEmpty()) {
                    Text(stringResource(R.string.on_this_device), Modifier.padding(start = 14.dp, top = 24.dp, bottom = 9.dp),
                        c.onSurfaceVariant, style = t.labelMedium)
                    localAccounts.forEach { account ->
                        key(account.id) {
                            val active = state.sidebarFilter == SidebarFilter.CLOUD_FILES && account.id == state.selectedAccountId
                            val accountLabel = resolvedLabels[account.id] ?: account.provider.localizedDisplayName()
                            val dropTarget = remember(account.id, accountLabel) { FileDropTarget.AccountRoot(account, accountLabel) }
                            val isDropHovered = dragController?.isTargetHovered(dropTarget.id) == true
                            val rowShape = RoundedCornerShape(15.dp)
                            Row(
                                Modifier.fillMaxWidth()
                                    .fileDropTarget(
                                        target = dropTarget,
                                        enabled = dropEnabled && hasAllFilesAccess,
                                        priority = DROP_PRIORITY_NAVIGATION,
                                        clipToListViewport = false
                                    )
                                    .clip(rowShape)
                                    .background(if (active || isDropHovered) c.primaryContainer else Color.Transparent)
                                    .then(if (isDropHovered) Modifier.border(2.dp, c.primary, rowShape) else Modifier)
                                    .semantics { selected = active }.clickable { select(account) }
                                    .padding(horizontal = 13.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ProviderIcon(account.provider)
                                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                    Text(accountLabel, color = if (active || isDropHovered) c.onPrimaryContainer else c.onSurface,
                                        style = t.bodyLarge, fontWeight = if (isDropHovered) FontWeight.SemiBold else FontWeight.Medium)
                                    Text(stringResource(R.string.internal_storage), style = t.labelSmall, color = c.onSurfaceVariant,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (isDropHovered) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.DriveFileMove,
                                        contentDescription = stringResource(R.string.drag_drop_here),
                                        tint = c.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                if (cloudAccounts.isNotEmpty()) {
                    Text(stringResource(R.string.accounts), Modifier.padding(start = 14.dp, top = 24.dp, bottom = 9.dp),
                        c.onSurfaceVariant, style = t.labelMedium)
                    cloudAccounts.forEach { account ->
                    key(account.id) {
                        val active = state.sidebarFilter == SidebarFilter.CLOUD_FILES && account.id == state.selectedAccountId
                        val accountLabel = resolvedLabels[account.id] ?: account.provider.localizedDisplayName()
                        val dropTarget = remember(account.id, accountLabel) { FileDropTarget.AccountRoot(account, accountLabel) }
                        val isDropHovered = dragController?.isTargetHovered(dropTarget.id) == true
                        val rowShape = RoundedCornerShape(15.dp)
                        Row(
                            Modifier.fillMaxWidth()
                                .fileDropTarget(
                                    target = dropTarget,
                                    enabled = dropEnabled,
                                    priority = DROP_PRIORITY_NAVIGATION,
                                    clipToListViewport = false
                                )
                                .clip(rowShape)
                                .background(if (active || isDropHovered) c.primaryContainer else Color.Transparent)
                                .then(if (isDropHovered) Modifier.border(2.dp, c.primary, rowShape) else Modifier)
                                .semantics { selected = active }.clickable { select(account) }
                                .padding(start = 13.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ProviderIcon(account.provider)
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        accountLabel,
                                        modifier = Modifier.weight(1f, fill = false),
                                        color = if (active || isDropHovered) c.onPrimaryContainer else c.onSurface,
                                        style = t.bodyLarge,
                                        fontWeight = if (isDropHovered) FontWeight.SemiBold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    GoogleTokenExpiryBadge(
                                        provider = account.provider,
                                        expiresAtMillis = state.refreshTokenExpiresAt[account.id],
                                        isMarkedExpired = account.id in state.expiredAccountIds
                                    )
                                }
                                Text(account.email, style = t.labelSmall, color = c.onSurfaceVariant,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            if (isDropHovered) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.DriveFileMove,
                                    contentDescription = stringResource(R.string.drag_drop_here),
                                    tint = c.primary,
                                    modifier = Modifier.padding(end = 12.dp).size(20.dp)
                                )
                            } else {
                                var options by remember { mutableStateOf(false) }
                                Box {
                                    IconButton({ options = true }) {
                                        Icon(Icons.Outlined.MoreHoriz, stringResource(R.string.manage_account), tint = c.onSurfaceVariant, modifier = Modifier.size(20.dp))
                                    }
                                    val showReauthenticate = state.refreshTokenExpiresAt.containsKey(account.id) ||
                                        account.id in state.expiredAccountIds
                                    DropdownMenu(options, { options = false }) {
                                        if (showReauthenticate) {
                                            DropdownMenuItem(
                                                { Text(stringResource(R.string.reauthenticate)) },
                                                { options = false; reauthenticate(account) },
                                                leadingIcon = { Icon(Icons.Outlined.Refresh, null) }
                                            )
                                        }
                                        DropdownMenuItem(
                                            { Text(stringResource(R.string.rename)) },
                                            { options = false; rename(account) },
                                            leadingIcon = { Icon(Icons.Outlined.Edit, null) }
                                        )
                                        DropdownMenuItem(
                                            { Text(stringResource(R.string.remove_account), color = c.error) },
                                            { options = false; remove(account) },
                                            leadingIcon = { Icon(Icons.Outlined.PersonRemove, null, tint = c.error) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    }
                }
                Spacer(Modifier.height(25.dp))
            }
            state.selectedAccount?.takeIf { it.quotaTotalBytes > 0 }?.let { account ->
                val fraction = (account.quotaUsedBytes.toFloat() / account.quotaTotalBytes).coerceIn(0f, 1f)
                Column(Modifier.padding(horizontal = 14.dp, vertical = 19.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Row {
                        val storageLabel = if (account.provider == CloudProviderType.LOCAL_STORAGE) {
                            account.provider.localizedDisplayName()
                        } else {
                            stringResource(
                                R.string.provider_storage,
                                AccountLabels.resolveFor(account, state.accounts)
                            )
                        }
                        Text(
                            storageLabel,
                            Modifier.weight(1f),
                            style = t.labelMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text("${(fraction * 100).toInt()}%", color = c.onSurfaceVariant, style = t.labelSmall)
                    }
                    Box(Modifier.fillMaxWidth().height(6.dp).background(c.outline.copy(.18f), CircleShape)) {
                        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(
                            Brush.horizontalGradient(listOf(RoyalBlue, Color(0xFF56BEFF))), CircleShape))
                    }
                    val used = FileUtils.formatBytes(account.quotaUsedBytes)
                    val total = FileUtils.formatBytes(account.quotaTotalBytes)
                    Text(if (slim) "$used / $total" else stringResource(R.string.quota, used, total),
                        style = t.labelSmall, color = c.onSurfaceVariant)
                }
            }
            HorizontalDivider()
            Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { SideAction(stringResource(R.string.settings), Icons.Outlined.Settings, click = settings) }
                IconButton(showKeyboardShortcuts) {
                    Icon(Icons.Outlined.Keyboard, stringResource(R.string.shortcuts_dialog_title))
                }
            }
        }
    }
}

@Composable
internal fun BrowserIconRail(
    state: BrowserUiState,
    modifier: Modifier,
    dropEnabled: Boolean = true,
    hasAllFilesAccess: Boolean = true,
    toggleSidebar: () -> Unit,
    select: (AccountEntity) -> Unit,
    navigate: (SidebarFilter) -> Unit,
    openPinned: (PinnedFolder) -> Unit,
    showKeyboardShortcuts: () -> Unit,
    settings: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val dragController = LocalFileDragDropController.current
    Column(
        modifier = modifier.fillMaxHeight().background(sideGradient()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.padding(top = 24.dp, bottom = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            IconButton(onClick = toggleSidebar, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.Menu, stringResource(R.string.sidebar), tint = c.onSurface)
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            for (filter in SidebarFilter.entries) {
                if (filter == SidebarFilter.CLOUD_FILES) continue
                val active = state.sidebarFilter == filter
                val icon = when (filter) {
                    SidebarFilter.CLOUD_FILES -> Icons.Outlined.CloudQueue
                    SidebarFilter.RECENT_OPENED -> Icons.Outlined.Schedule
                    SidebarFilter.PINNED_OFFLINE -> if (active) Icons.Filled.CloudDone else Icons.Outlined.CloudDone
                    SidebarFilter.PENDING_SYNC -> Icons.Outlined.CloudSync
                }
                val badgeCount = when (filter) {
                    SidebarFilter.PENDING_SYNC -> state.attentionCount
                    SidebarFilter.PINNED_OFFLINE -> state.offlineFiles.size
                    else -> 0
                }
                RailIconItem(
                    active = active,
                    contentDescription = filter.title,
                    badgeCount = badgeCount,
                    attention = filter == SidebarFilter.PENDING_SYNC,
                    onClick = { navigate(filter) }
                ) {
                    Icon(icon, filter.title, Modifier.size(23.dp), c.primary)
                }
            }

            if (state.pinnedFolders.isNotEmpty()) {
                val accountsById = state.accounts.associateBy { it.id }
                HorizontalDivider(Modifier.width(36.dp).padding(vertical = 6.dp))
                state.pinnedFolders.forEach { folder ->
                    key(folder.key) {
                        val active = state.sidebarFilter == SidebarFilter.CLOUD_FILES &&
                            state.selectedAccountId == folder.accountId &&
                            state.currentFolderId == folder.folderId
                        val account = accountsById[folder.accountId]
                        val dropTarget = remember(folder) { FileDropTarget.PinnedDestination(folder) }
                        val canDropHere = dropEnabled && account != null && (account.provider.isCloud || hasAllFilesAccess)
                        val isDropHovered = dragController?.isTargetHovered(dropTarget.id) == true
                        RailIconItem(
                            active = active,
                            isDropHovered = isDropHovered,
                            contentDescription = folder.name,
                            modifier = Modifier.fileDropTarget(
                                target = dropTarget,
                                enabled = canDropHere,
                                priority = DROP_PRIORITY_NAVIGATION,
                                clipToListViewport = false
                            ),
                            onClick = { openPinned(folder) }
                        ) {
                            FolderArt(folder.name, 26.dp)
                        }
                    }
                }
            }

            val resolvedLabels = remember(state.accounts) { AccountLabels.resolveAll(state.accounts) }
            val localAccounts = remember(state.accounts) { state.accounts.filter { !it.provider.isCloud } }
            val cloudAccounts = remember(state.accounts) { state.accounts.filter { it.provider.isCloud } }
            if (localAccounts.isNotEmpty() || cloudAccounts.isNotEmpty()) {
                HorizontalDivider(Modifier.width(36.dp).padding(vertical = 6.dp))
            }
            localAccounts.forEach { account ->
                key(account.id) {
                    val active = state.sidebarFilter == SidebarFilter.CLOUD_FILES && account.id == state.selectedAccountId
                    val accountLabel = resolvedLabels[account.id] ?: account.provider.localizedDisplayName()
                    val dropTarget = remember(account.id, accountLabel) { FileDropTarget.AccountRoot(account, accountLabel) }
                    val isDropHovered = dragController?.isTargetHovered(dropTarget.id) == true
                    RailIconItem(
                        active = active,
                        isDropHovered = isDropHovered,
                        contentDescription = accountLabel,
                        modifier = Modifier.fileDropTarget(
                            target = dropTarget,
                            enabled = dropEnabled && hasAllFilesAccess,
                            priority = DROP_PRIORITY_NAVIGATION,
                            clipToListViewport = false
                        ),
                        onClick = { select(account) }
                    ) {
                        ProviderIcon(account.provider)
                    }
                }
            }
            cloudAccounts.forEach { account ->
                key(account.id) {
                    val active = state.sidebarFilter == SidebarFilter.CLOUD_FILES && account.id == state.selectedAccountId
                    val accountLabel = resolvedLabels[account.id] ?: account.provider.localizedDisplayName()
                    val dropTarget = remember(account.id, accountLabel) { FileDropTarget.AccountRoot(account, accountLabel) }
                    val isDropHovered = dragController?.isTargetHovered(dropTarget.id) == true
                    RailIconItem(
                        active = active,
                        isDropHovered = isDropHovered,
                        contentDescription = accountLabel,
                        modifier = Modifier.fileDropTarget(
                            target = dropTarget,
                            enabled = dropEnabled,
                            priority = DROP_PRIORITY_NAVIGATION,
                            clipToListViewport = false
                        ),
                        onClick = { select(account) }
                    ) {
                        ProviderIcon(account.provider)
                    }
                }
            }
        }
        HorizontalDivider(Modifier.width(44.dp))
        Column(
            modifier = Modifier.padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            IconButton(showKeyboardShortcuts, Modifier.size(46.dp)) {
                Icon(Icons.Outlined.Keyboard, stringResource(R.string.shortcuts_dialog_title), tint = c.onSurfaceVariant)
            }
            IconButton(settings, Modifier.size(46.dp)) {
                Icon(Icons.Outlined.Settings, stringResource(R.string.settings), tint = c.primary)
            }
        }
    }
}

@Composable
private fun RailIconItem(
    active: Boolean,
    contentDescription: String,
    modifier: Modifier = Modifier,
    isDropHovered: Boolean = false,
    badgeCount: Int = 0,
    attention: Boolean = false,
    onClick: () -> Unit,
    content: @Composable BoxScope.() -> Unit
) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(shape)
            .background(if (active || isDropHovered) c.primaryContainer else Color.Transparent)
            .then(if (isDropHovered) Modifier.border(2.dp, c.primary, shape) else Modifier)
            .semantics {
                selected = active
                semanticsContentDescription = contentDescription
            }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
        if (badgeCount > 0) {
            val badgeText = if (badgeCount > 99) "99+" else "$badgeCount"
            Text(
                text = badgeText,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 3.dp, end = 3.dp)
                    .background(if (attention) Color(0xFFFFAB3F) else c.surfaceVariant, CircleShape)
                    .padding(horizontal = 5.dp, vertical = 1.dp),
                color = if (attention) Color(0xFF472500) else c.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

@Composable
private fun CollapsibleSectionHeader(
    title: String,
    expanded: Boolean,
    badgeCount: Int = 0,
    attention: Boolean = false,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val rotation by animateFloatAsState(targetValue = if (expanded) 180f else 0f, label = "sectionChevron")
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onToggle)
            .padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(title, Modifier.weight(1f), color = c.onSurfaceVariant, style = t.labelMedium)
        if (badgeCount > 0) {
            Text(
                "$badgeCount",
                Modifier
                    .background(if (attention) Color(0xFFFFAB3F) else c.surfaceVariant, CircleShape)
                    .padding(horizontal = 7.dp, vertical = 1.dp),
                color = if (attention) Color(0xFF472500) else c.onSurfaceVariant,
                style = t.labelSmall
            )
        }
        Icon(
            imageVector = Icons.Outlined.ExpandMore,
            contentDescription = stringResource(if (expanded) R.string.collapse_section else R.string.expand_section),
            modifier = Modifier.size(18.dp).rotate(rotation),
            tint = c.onSurfaceVariant
        )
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
    state: BrowserUiState,
    showMenuButton: Boolean = true,
    toggle: () -> Unit,
    allFiles: () -> Unit,
    navigate: (Int) -> Unit,
    up: () -> Unit,
    exitSearch: () -> Unit,
    selectScope: (CloudBrowseScope) -> Unit,
    change: (String) -> Unit, submit: () -> Unit, refresh: () -> Unit,
    view: (FileViewMode) -> Unit, folder: () -> Unit, create: (NewDocumentType) -> Unit,
    togglePinCurrent: () -> Unit,
    searchFocusRequester: FocusRequester,
    isSearchFocused: Boolean,
    onSearchFocusChanged: (Boolean) -> Unit,
    onAdvanceSearchScope: () -> Unit,
    onSearchBoxBoundsChanged: (Rect) -> Unit
) {
    val c = MaterialTheme.colorScheme
    val cloud = state.sidebarFilter == SidebarFilter.CLOUD_FILES && state.selectedAccount != null
    val offlineFolder = state.sidebarFilter == SidebarFilter.PINNED_OFFLINE
    val showSearchAndSync = cloud || offlineFolder
    val nested = cloud && state.breadcrumbs.size > 1
    val selectedAccountLabel = state.selectedAccount?.let { selected ->
        if (selected.provider.isCloud) AccountLabels.resolveFor(selected, state.accounts)
        else selected.provider.localizedDisplayName()
    }.orEmpty()
    val effectiveSearchScope = when (val scope = state.searchScope) {
        SearchScope.CURRENT_FOLDER -> if (state.currentFolderId != null) SearchScope.CURRENT_FOLDER else SearchScope.CURRENT_ACCOUNT
        SearchScope.CURRENT_ACCOUNT, SearchScope.ALL_ACCOUNTS -> scope
    }
    val showSearchScopeChip = cloud && !state.isTrashScope
    val searchScopeChipLabel = when (effectiveSearchScope) {
        SearchScope.CURRENT_FOLDER -> stringResource(
            R.string.search_in_target,
            state.breadcrumbs.lastOrNull()?.name?.takeIf { it.isNotBlank() } ?: selectedAccountLabel
        )
        SearchScope.CURRENT_ACCOUNT -> stringResource(R.string.search_in_target, selectedAccountLabel)
        SearchScope.ALL_ACCOUNTS -> stringResource(R.string.search_all_storage)
    }
    val canDismissSearchScope = effectiveSearchScope != SearchScope.ALL_ACCOUNTS
    val inSearchResults = cloud && state.searchResults
    val showScopeSwitcher = cloud && !state.isLocalStorage && !inSearchResults
    val title = when {
        inSearchResults -> stringResource(R.string.search_results_title)
        nested -> state.breadcrumbs.last().name
        state.isTrashScope -> stringResource(R.string.trash_bin)
        state.isSharedWithMeScope -> stringResource(R.string.shared_with_me)
        cloud -> {
            val selected = state.selectedAccount!!
            if (selected.provider.isCloud) {
                AccountLabels.resolveFor(selected, state.accounts)
            } else {
                selected.provider.localizedDisplayName()
            }
        }
        else -> state.sidebarFilter.title
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth < 780.dp
        val narrow = maxWidth < 520.dp
        Column(Modifier.padding(top = if (compact) 10.dp else 20.dp, bottom = if (compact) 8.dp else 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (narrow) 2.dp else 12.dp)) {
                if (showMenuButton) {
                    IconButton(toggle) { Icon(Icons.Outlined.Menu, stringResource(R.string.sidebar), tint = c.onSurface) }
                }
                if (state.sidebarFilter != SidebarFilter.CLOUD_FILES) IconButton(allFiles) {
                    Icon(Icons.Outlined.ChevronLeft, stringResource(R.string.all_files), tint = c.primary)
                }
                if (inSearchResults) IconButton(exitSearch) {
                    Icon(Icons.Outlined.ChevronLeft, stringResource(R.string.back), tint = c.primary)
                } else if (nested && (!narrow || state.canReturnToResults)) IconButton(up) {
                    Icon(Icons.Outlined.ChevronLeft, stringResource(if (state.canReturnToResults) R.string.back_results else R.string.back), tint = c.primary)
                }
                if (offlineFolder) {
                    Icon(
                        imageVector = Icons.Filled.CloudDone,
                        contentDescription = null,
                        tint = c.primary,
                        modifier = Modifier.size(if (compact) 24.dp else 30.dp)
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = if (compact) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (offlineFolder) {
                        val offlineSummary = if (state.offlineFiles.isEmpty()) {
                            stringResource(R.string.offline_folder_subtitle_empty)
                        } else {
                            stringResource(
                                R.string.offline_folder_subtitle,
                                state.offlineFiles.size,
                                FileUtils.formatBytes(state.offlineTotalBytes)
                            )
                        }
                        Text(
                            text = offlineSummary,
                            style = MaterialTheme.typography.labelMedium,
                            color = c.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (nested && !inSearchResults) {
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
                if (showSearchAndSync && !compact) {
                    SearchBox(
                        query = state.searchQuery,
                        change = change,
                        submit = submit,
                        placeholder = stringResource(if (offlineFolder) R.string.search_offline_files else if (state.isLocalStorage) R.string.search_device else R.string.search_files),
                        focusRequester = searchFocusRequester,
                        isFocused = isSearchFocused,
                        showScopeChip = showSearchScopeChip,
                        scopeChipLabel = searchScopeChipLabel,
                        canDismissScope = canDismissSearchScope,
                        onDismissScope = onAdvanceSearchScope,
                        onFocusChanged = onSearchFocusChanged,
                        onBoundsChanged = onSearchBoxBoundsChanged,
                        modifier = Modifier.width((this@BoxWithConstraints.maxWidth * .27f).coerceAtMost(300.dp))
                    )
                    IconButton(refresh) {
                        Icon(
                            if (offlineFolder) Icons.Outlined.Sync else Icons.Outlined.Refresh,
                            stringResource(if (offlineFolder) R.string.sync_offline_files else R.string.refresh),
                            tint = c.primary
                        )
                    }
                }
                if (!narrow && (state.accounts.isNotEmpty() || offlineFolder)) ViewSwitcher(state.viewMode, view)
                if (state.canWriteInCurrentFolder) {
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
            if (showScopeSwitcher) {
                Row(
                    modifier = Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Segments(
                        options = listOf(CloudBrowseScope.MY_FILES, CloudBrowseScope.SHARED_WITH_ME, CloudBrowseScope.TRASH),
                        selected = state.browseScope,
                        onSelect = selectScope,
                        equalWidth = false
                    ) { scopeItem ->
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = when (scopeItem) {
                                    CloudBrowseScope.MY_FILES -> Icons.Outlined.CloudQueue
                                    CloudBrowseScope.SHARED_WITH_ME -> Icons.Outlined.PeopleOutline
                                    CloudBrowseScope.TRASH -> Icons.Outlined.DeleteOutline
                                },
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(
                                    when (scopeItem) {
                                        CloudBrowseScope.MY_FILES -> R.string.my_files
                                        CloudBrowseScope.SHARED_WITH_ME -> R.string.shared_with_me
                                        CloudBrowseScope.TRASH -> R.string.trash_bin
                                    }
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
            if (compact && (state.accounts.isNotEmpty() || offlineFolder)) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (showSearchAndSync) {
                        SearchBox(
                            query = state.searchQuery,
                            change = change,
                            submit = submit,
                            placeholder = stringResource(if (offlineFolder) R.string.search_offline_files else if (state.isLocalStorage) R.string.search_device else R.string.search_files),
                            focusRequester = searchFocusRequester,
                            isFocused = isSearchFocused,
                            showScopeChip = showSearchScopeChip,
                            scopeChipLabel = searchScopeChipLabel,
                            canDismissScope = canDismissSearchScope,
                            onDismissScope = onAdvanceSearchScope,
                            onFocusChanged = onSearchFocusChanged,
                            onBoundsChanged = onSearchBoxBoundsChanged,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(refresh) {
                            Icon(
                                if (offlineFolder) Icons.Outlined.Sync else Icons.Outlined.Refresh,
                                stringResource(if (offlineFolder) R.string.sync_offline_files else R.string.refresh),
                                tint = c.primary
                            )
                        }
                    } else Spacer(Modifier.weight(1f))
                    if (narrow) ViewSwitcher(state.viewMode, view)
                }
            }
            if (inSearchResults && state.resultsScope == SearchScope.ALL_ACCOUNTS) {
                Text(
                    text = stringResource(R.string.search_scope_everywhere),
                    color = c.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp)
                )
            } else if (inSearchResults && state.resultsScope == SearchScope.CURRENT_ACCOUNT) {
                Text(
                    text = selectedAccountLabel,
                    color = c.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp)
                )
            } else if (nested) {
                val dragController = LocalFileDragDropController.current
                val accountId = state.selectedAccountId
                val scroll = rememberScrollState()
                LaunchedEffect(state.currentFolderId) { scroll.scrollTo(scroll.maxValue) }
                Row(Modifier.horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
                    state.breadcrumbs.forEachIndexed { index, crumb ->
                        if (index > 0) Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), c.onSurfaceVariant)
                        val crumbLabel = when {
                            index != 0 -> crumb.name
                            crumb.id == SHARED_ROOT_BREADCRUMB_ID -> stringResource(R.string.shared_with_me)
                            crumb.id == TRASH_ROOT_BREADCRUMB_ID -> stringResource(R.string.trash_bin)
                            else -> {
                                val selected = state.selectedAccount
                                when {
                                    selected == null -> stringResource(R.string.home)
                                    selected.provider.isCloud -> AccountLabels.resolveFor(selected, state.accounts)
                                    else -> selected.provider.localizedDisplayName()
                                }
                            }
                        }
                        val isParentCrumb = accountId != null &&
                            index < state.breadcrumbs.lastIndex &&
                            crumb.id != SHARED_ROOT_BREADCRUMB_ID &&
                            crumb.id != TRASH_ROOT_BREADCRUMB_ID &&
                            !state.isTrashScope
                        val dropTarget = if (isParentCrumb) {
                            FileDropTarget.BreadcrumbFolder(
                                index = index,
                                crumb = crumb,
                                accountId = accountId!!,
                                breadcrumbs = state.breadcrumbs.take(index + 1),
                                label = crumbLabel
                            )
                        } else null
                        val isDropHovered = dropTarget != null && dragController?.isTargetHovered(dropTarget.id) == true
                        val pillShape = RoundedCornerShape(12.dp)
                        TextButton(
                            onClick = { navigate(index) },
                            modifier = Modifier
                                .fileDropTarget(
                                    target = dropTarget,
                                    enabled = isParentCrumb,
                                    priority = DROP_PRIORITY_NAVIGATION,
                                    clipToListViewport = false
                                )
                                .then(
                                    if (isDropHovered) {
                                        Modifier
                                            .clip(pillShape)
                                            .background(c.primaryContainer)
                                            .border(2.dp, c.primary, pillShape)
                                    } else Modifier
                                )
                        ) {
                            Text(
                                crumbLabel,
                                maxLines = 1,
                                fontWeight = if (isDropHovered) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isDropHovered) c.primary else c.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchBox(
    query: String,
    change: (String) -> Unit,
    submit: () -> Unit,
    placeholder: String,
    focusRequester: FocusRequester,
    isFocused: Boolean,
    showScopeChip: Boolean,
    scopeChipLabel: String,
    canDismissScope: Boolean,
    onDismissScope: () -> Unit,
    onFocusChanged: (Boolean) -> Unit,
    onBoundsChanged: (Rect) -> Unit,
    modifier: Modifier
) {
    val c = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    val density = LocalDensity.current
    val search = { submit(); focus.clearFocus() }
    var boxHeightPx by remember { mutableIntStateOf(0) }
    val chipGapPx = remember(density) { with(density) { 6.dp.roundToPx() } }

    Box(
        modifier = modifier
            .onGloballyPositioned { onBoundsChanged(it.boundsInRoot()) }
            .onSizeChanged { boxHeightPx = it.height }
    ) {
        BasicTextField(
            value = query,
            onValueChange = change,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(15.dp))
                .background(c.surfaceVariant)
                .focusRequester(focusRequester)
                .onFocusChanged { onFocusChanged(it.isFocused) },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.onSurface),
            cursorBrush = SolidColor(c.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() })
        ) { field ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(search) { Icon(Icons.Outlined.Search, stringResource(R.string.search), tint = c.onSurfaceVariant) }
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text(placeholder, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    field()
                }
                if (query.isNotEmpty()) IconButton({ change(""); search() }) {
                    Icon(Icons.Outlined.Cancel, stringResource(R.string.clear_search), tint = c.onSurfaceVariant)
                }
            }
        }
        if (isFocused && showScopeChip && boxHeightPx > 0) {
            Popup(
                alignment = Alignment.TopStart,
                offset = IntOffset(0, boxHeightPx + chipGapPx),
                properties = PopupProperties(focusable = false)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (canDismissScope) c.primaryContainer else c.surfaceVariant,
                    border = BorderStroke(
                        1.dp,
                        if (canDismissScope) c.primary.copy(alpha = 0.28f) else c.outlineVariant
                    ),
                    shadowElevation = 3.dp
                ) {
                    Row(
                        modifier = Modifier
                            .widthIn(max = 280.dp)
                            .padding(
                                start = 12.dp,
                                end = if (canDismissScope) 6.dp else 12.dp,
                                top = 5.dp,
                                bottom = 5.dp
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (!canDismissScope) {
                            Icon(
                                imageVector = Icons.Outlined.Public,
                                contentDescription = null,
                                tint = c.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Text(
                            text = scopeChipLabel,
                            modifier = Modifier.weight(1f, fill = false),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = if (canDismissScope) c.primary else c.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (canDismissScope) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .clickable(onClick = onDismissScope),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.close),
                                    tint = c.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewSwitcher(mode: FileViewMode, view: (FileViewMode) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    fun icon(option: FileViewMode) = when (option) {
        FileViewMode.LIST -> Icons.AutoMirrored.Outlined.FormatListBulleted
        FileViewMode.DETAILS -> Icons.Outlined.TableRows
        FileViewMode.TILES -> Icons.Outlined.ViewAgenda
        FileViewMode.GRID -> Icons.Outlined.GridOn
        FileViewMode.GRID_LARGE -> Icons.Outlined.GridView
        FileViewMode.GRID_EXTRA_LARGE -> Icons.Outlined.CropSquare
    }
    Box {
        Surface(onClick = { expanded = true }, shape = RoundedCornerShape(15.dp),
            color = MaterialTheme.colorScheme.surfaceVariant) {
            Row(Modifier.height(48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon(mode), stringResource(R.string.view) + " · " + stringResource(mode.label),
                    tint = MaterialTheme.colorScheme.primary)
                Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
            }
        }
        DropdownMenu(expanded, { expanded = false }) {
            FileViewMode.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(stringResource(option.label)) },
                    leadingIcon = { Icon(icon(option), null) },
                    trailingIcon = { if (mode == option) Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary) },
                    onClick = { expanded = false; view(option) }
                )
            }
            HorizontalDivider()
            Text(
                stringResource(R.string.pinch_view_hint),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
