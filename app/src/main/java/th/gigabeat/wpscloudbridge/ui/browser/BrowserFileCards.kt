package th.gigabeat.wpscloudbridge.ui.browser

import android.os.SystemClock
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.local.db.*
import th.gigabeat.wpscloudbridge.domain.model.*
import th.gigabeat.wpscloudbridge.ui.theme.*
import th.gigabeat.wpscloudbridge.util.FileUtils
import th.gigabeat.wpscloudbridge.util.SourcePathFormatter

private val CardShape16 = RoundedCornerShape(16.dp)
private val RowShape12 = RoundedCornerShape(12.dp)
private val NameShape8 = RoundedCornerShape(8.dp)

private class IntRef(var value: Int = 0)
private class TapTracker {
    private var previousClick = 0L
    private var mouse = false

    fun down(isMouse: Boolean) {
        mouse = isMouse
        if (!isMouse) previousClick = 0L
    }

    fun shouldOpen(timeout: Long, openOnSingleTap: Boolean = true): Boolean {
        if (!mouse) return openOnSingleTap
        mouse = false
        val now = SystemClock.uptimeMillis()
        val open = previousClick != 0L && now - previousClick <= timeout
        previousClick = if (open) 0L else now
        return open
    }
}

// Compact layouts have no Type column. Keep the actual Google format visible
// even when the title ends in an Office extension.
private val BrowserEntry.summaryLabel: String
    @Composable get() = if (item.isGoogleNativeDoc) {
        resolveFileTypeLabel(item.extension, item.mimeType, false)
    } else sizeLabel

@Composable
private fun SelectionBadge(
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    Checkbox(
        checked = checked,
        onCheckedChange = { onToggle() },
        modifier = modifier.size(32.dp)
    )
}

internal fun CloudItem.searchParent(accountPrefix: String? = null): String {
    val rawParent = pathDisplay.substringBeforeLast('/', "").trim()
    val cleanParent = rawParent.trim('/')
    return when {
        !accountPrefix.isNullOrBlank() && cleanParent.isNotEmpty() -> "$accountPrefix/$cleanParent"
        !accountPrefix.isNullOrBlank() -> accountPrefix
        cleanParent.isNotEmpty() -> "/$cleanParent"
        else -> "/"
    }
}

internal fun BrowserEntry.openWith(actions: FileActions) {
    if (shortcut) actions.openTracked(tracked!!) else actions.open(item)
}

private val BrowserEntry.sizeLabel: String @Composable get() = when {
    item.isGoogleNativeDoc -> stringResource(R.string.in_cloud)
    item.sizeBytes > 0 -> FileUtils.formatBytes(item.sizeBytes)
    else -> "—"
}

@Composable
internal fun formatTrackedSourceLocation(
    tracked: TrackedFileEntity,
    accountsById: Map<String, AccountEntity>,
    resolvedAccountLabels: Map<String, String>
): String {
    val account = accountsById[tracked.accountId]
    val providerLabel = when {
        account != null && account.provider.isCloud ->
            resolvedAccountLabels[account.id] ?: tracked.provider.localizedDisplayName()
        else -> tracked.provider.localizedDisplayName()
    }
    val rootLabel = stringResource(R.string.my_files)
    return remember(tracked.localKey, providerLabel, tracked.remotePathDisplay, tracked.fileName, rootLabel) {
        SourcePathFormatter.formatSourceLocation(
            providerLabel = providerLabel,
            accountEmail = account?.email,
            includeAccountEmail = false,
            rawPathDisplay = tracked.remotePathDisplay,
            fileName = tracked.fileName,
            rootLabel = rootLabel
        )
    }
}

@Composable
internal fun FolderCard(
    entry: BrowserEntry,
    folderWidth: Dp,
    folderSortField: FileSortField,
    parentLabel: String?,
    isLocal: Boolean,
    isSharedRoot: Boolean,
    isTrash: Boolean,
    focused: Boolean,
    selected: Boolean,
    selectionMode: Boolean,
    canSelect: Boolean,
    isCut: Boolean,
    dragEnabled: Boolean,
    dropTarget: FileDropTarget?,
    isDropHovered: Boolean,
    isBeingDragged: Boolean,
    isArmed: Boolean,
    onBuildDragPayload: (BrowserEntry, Boolean) -> FileDragPayload?,
    onFocusedKeyChange: (String?) -> Unit,
    actions: FileActions,
    modifier: Modifier = Modifier
) {
    val c = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val doubleTapTimeoutMs = LocalViewConfiguration.current.doubleTapTimeoutMillis
    val highlighted = if (selectionMode) selected else focused
    val folderScale = when {
        isDropHovered -> 1.04f
        isArmed -> 1.02f
        else -> 1f
    }
    val shape = CardShape16
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val hoverAlpha by animateFloatAsState(if (hovered && !highlighted) .07f else 0f, label = "File hover")
    var contextMenuOpen by remember(entry.key) { mutableStateOf(false) }
    var contextMenuOffset by remember(entry.key) { mutableStateOf(DpOffset.Zero) }
    val boxHeightRef = remember(entry.key) { IntRef() }
    val tapTracker = remember(entry.key) { TapTracker() }
    val onFocus = remember(entry.key, onFocusedKeyChange) { { onFocusedKeyChange(entry.key) } }
    val onToggleSelect = remember(entry.key, entry.item, onFocusedKeyChange, actions) {
        {
            onFocusedKeyChange(entry.key)
            actions.toggleSelect(entry.item)
        }
    }
    Box(
        modifier
            .onSizeChanged { boxHeightRef.value = it.height }
            .fileDropTarget(dropTarget, enabled = dropTarget != null)
            .fileDragAndLongPress(
                itemKey = entry.key,
                dragEnabled = dragEnabled,
                canSelect = canSelect,
                isSelected = selected,
                rightClickEnabled = !selectionMode,
                onRightClick = { pos ->
                    onFocus()
                    contextMenuOffset = with(density) {
                        DpOffset(pos.x.toDp(), (pos.y - boxHeightRef.value).toDp())
                    }
                    contextMenuOpen = true
                },
                onPointerDown = tapTracker::down,
                onLongSelect = if (canSelect) onToggleSelect else null,
                onModifierSelect = if (canSelect) { ctrl, shift -> actions.modifierSelect(entry.item, ctrl, shift) } else null,
                buildPayload = { onBuildDragPayload(entry, it) }
            )
            .then(
                if (folderScale != 1f) Modifier.graphicsLayer {
                    scaleX = folderScale
                    scaleY = folderScale
                } else Modifier
            )
            .alpha(if (isBeingDragged) 0.42f else if (isCut) 0.55f else 1f)
            .clip(shape)
            .background(
                when {
                    isDropHovered -> c.primaryContainer.copy(alpha = 0.88f)
                    highlighted || isArmed -> c.primaryContainer.copy(alpha = .68f)
                    else -> Color.Transparent
                }
            )
            .then(
                when {
                    isDropHovered -> Modifier.border(2.dp, c.primary, shape)
                    selectionMode && selected && focused -> Modifier.border(2.dp, c.primary, shape)
                    highlighted || isArmed || focused -> Modifier.border(1.5.dp, c.primary.copy(alpha = .65f), shape)
                    else -> Modifier
                }
            )
            .hoverable(hover).background(c.primary.copy(alpha = hoverAlpha)).semantics { this.selected = highlighted }
            .clickable {
                if (selectionMode) {
                    onToggleSelect()
                } else {
                    onFocus()
                    if (tapTracker.shouldOpen(doubleTapTimeoutMs, openOnSingleTap = focused)) entry.openWith(actions)
                }
            }
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            FolderArt(entry.item.name, folderWidth, isVault = entry.item.isVault)
            val nameModifier = Modifier
                .padding(top = 6.dp)
                .clip(NameShape8)
                .padding(horizontal = 6.dp, vertical = 3.dp)
            Text(
                entry.item.name,
                nameModifier,
                color = if (highlighted || isDropHovered || isArmed) c.primary else c.onSurface,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (highlighted || isDropHovered) FontWeight.SemiBold else FontWeight.Medium,
                textAlign = TextAlign.Center,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (isDropHovered) {
                DropHereBadge(Modifier.padding(top = 4.dp))
            } else {
                val detail = parentLabel ?: when (folderSortField) {
                    FileSortField.MODIFIED -> formatTimestamp(entry.item.modifiedTimeMillis)
                    FileSortField.SIZE -> entry.sizeLabel
                    else -> entry.item.sharedBy?.let { stringResource(R.string.shared_by, it) } ?: ""
                }
                if (detail.isNotEmpty()) Text(
                    detail, color = c.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall, maxLines = if (parentLabel != null) 2 else 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (!selectionMode) {
            AnimatedVisibility(
                visible = (hovered || focused) && !isBeingDragged && !isDropHovered,
                modifier = Modifier.align(Alignment.TopEnd),
                enter = fadeIn(tween(140)),
                exit = fadeOut(tween(100))
            ) {
                FileMenu(
                    floating = true,
                    entry = entry,
                    actions = actions,
                    isLocal = isLocal,
                    isSharedRoot = isSharedRoot,
                    isTrash = isTrash,
                    onOpenMenu = onFocus
                )
            }
            FilePopup(
                expanded = contextMenuOpen,
                onDismissRequest = { contextMenuOpen = false },
                offset = contextMenuOffset
            ) {
                FileMenuContent(
                    entry = entry,
                    actions = actions,
                    isLocal = isLocal,
                    isSharedRoot = isSharedRoot,
                    isTrash = isTrash,
                    onDismiss = { contextMenuOpen = false }
                )
            }
        }
        if (selectionMode) {
            SelectionBadge(
                checked = selected,
                onToggle = onToggleSelect,
                modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
            )
        } else if (entry.isPinned) {
            Box(Modifier.align(Alignment.TopStart).padding(top = 12.dp, start = 4.dp)) {
                PinMark(stringResource(R.string.pinned))
            }
        }
    }
}

@Composable
internal fun FileRow(
    entry: BrowserEntry,
    accountId: String?,
    provider: CloudProviderType?,
    sourceLocation: String?,
    isLocal: Boolean,
    isSharedRoot: Boolean,
    isTrash: Boolean,
    focused: Boolean,
    selected: Boolean,
    selectionMode: Boolean,
    canSelect: Boolean,
    isCut: Boolean,
    dragEnabled: Boolean,
    dropTarget: FileDropTarget?,
    isDropHovered: Boolean,
    isBeingDragged: Boolean,
    isArmed: Boolean,
    onBuildDragPayload: (BrowserEntry, Boolean) -> FileDragPayload?,
    onFocusedKeyChange: (String?) -> Unit,
    actions: FileActions,
    locationWidth: Dp,
    details: Boolean,
    wide: Boolean,
    mode: FileViewMode,
    width: Dp,
    columnWidths: DetailsColumnWidths = DetailsColumnWidths()
) {
    val item = entry.item
    val tracked = entry.tracked
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val density = LocalDensity.current
    val doubleTapTimeoutMs = LocalViewConfiguration.current.doubleTapTimeoutMillis
    val date = formatTimestamp(item.modifiedTimeMillis).ifEmpty { "—" }
    val tile = mode == FileViewMode.TILES
    val compact = mode == FileViewMode.LIST
    val thin = tile || width < 510.dp
    val highlighted = if (selectionMode) selected else focused
    val shape = if (tile) CardShape16 else RowShape12
    val containerColor = when {
        isDropHovered -> c.primaryContainer.copy(alpha = 0.88f)
        highlighted || isArmed -> c.primaryContainer.copy(alpha = if (tile) .68f else .55f)
        tile -> c.surfaceVariant
        else -> Color.Transparent
    }
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val hoverAlpha by animateFloatAsState(if (hovered && !highlighted) .07f else 0f, label = "File hover")
    var contextMenuOpen by remember(entry.key) { mutableStateOf(false) }
    var contextMenuOffset by remember(entry.key) { mutableStateOf(DpOffset.Zero) }
    val boxHeightRef = remember(entry.key) { IntRef() }
    val tapTracker = remember(entry.key) { TapTracker() }
    val onFocus = remember(entry.key, onFocusedKeyChange) { { onFocusedKeyChange(entry.key) } }
    val onToggleSelect = remember(entry.key, item, onFocusedKeyChange, actions) {
        {
            onFocusedKeyChange(entry.key)
            actions.toggleSelect(item)
        }
    }
    val card = Modifier
        .padding(vertical = if (tile) 6.dp else 2.dp)
        .alpha(if (isBeingDragged) 0.42f else if (isCut) 0.55f else 1f)
        .clip(shape)
        .background(containerColor)
        .then(
            when {
                isDropHovered -> Modifier.border(2.dp, c.primary, shape)
                selectionMode && selected && focused -> Modifier.border(2.dp, c.primary, shape)
                highlighted || isArmed || focused -> Modifier.border(1.5.dp, c.primary.copy(alpha = .65f), shape)
                else -> Modifier
            }
        )
        .hoverable(hover).background(c.primary.copy(alpha = hoverAlpha)).semantics { this.selected = highlighted }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .onSizeChanged { boxHeightRef.value = it.height }
            .fileDropTarget(dropTarget, enabled = dropTarget != null)
            .fileDragAndLongPress(
                itemKey = entry.key,
                dragEnabled = dragEnabled,
                canSelect = canSelect,
                isSelected = selected,
                rightClickEnabled = !selectionMode,
                onRightClick = { pos ->
                    onFocus()
                    contextMenuOffset = with(density) {
                        DpOffset(pos.x.toDp(), (pos.y - boxHeightRef.value).toDp())
                    }
                    contextMenuOpen = true
                },
                onPointerDown = tapTracker::down,
                onLongSelect = if (canSelect) onToggleSelect else null,
                onModifierSelect = if (canSelect) { ctrl, shift -> actions.modifierSelect(item, ctrl, shift) } else null,
                buildPayload = { onBuildDragPayload(entry, it) }
            )
    ) {
        Row(
            card.fillMaxWidth().heightIn(min = if (compact) 54.dp else 70.dp).clickable {
                if (selectionMode) {
                    onToggleSelect()
                } else {
                    onFocus()
                    if (tapTracker.shouldOpen(doubleTapTimeoutMs)) entry.openWith(actions)
                }
            }.padding(start = if (tile) 13.dp else 8.dp).padding(vertical = if (compact) 3.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectionMode) {
                Checkbox(
                    checked = selected,
                    onCheckedChange = { onToggleSelect() },
                    modifier = Modifier.padding(end = 4.dp)
                )
            }
            if (item.isFolder) FolderArt(item.name, 40.dp * mode.iconScale, isVault = item.isVault)
            else FileVisual(
                item = item,
                tracked = tracked,
                accountId = accountId,
                provider = provider,
                isLocal = isLocal,
                mode = mode
            )
            Column(Modifier.weight(1f).padding(horizontal = if (thin) 8.dp else 15.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val nameModifier = Modifier
                        .weight(1f, fill = false)
                        .clip(NameShape8)
                        .padding(horizontal = 4.dp, vertical = 3.dp)
                    Text(
                        item.name,
                        nameModifier,
                        color = if (highlighted || isDropHovered || isArmed) c.primary else c.onSurface,
                        style = if (compact) t.bodyLarge else t.titleMedium,
                        fontWeight = if (highlighted || isDropHovered) FontWeight.SemiBold else FontWeight.Medium,
                        minLines = if (tile) 2 else 1,
                        maxLines = if (compact) 1 else 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isDropHovered) {
                        DropHereBadge(Modifier.padding(start = 6.dp))
                    }
                    if (entry.isPinned && item.isFolder) {
                        PinMark(stringResource(R.string.pinned))
                    }
                }
                if (locationWidth == 0.dp && !sourceLocation.isNullOrBlank()) {
                    Row(
                        modifier = Modifier.padding(top = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = c.onSurfaceVariant
                        )
                        Text(
                            text = sourceLocation,
                            style = t.labelSmall,
                            color = c.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (!entry.shortcut && !item.sharedBy.isNullOrBlank()) {
                    Text(
                        stringResource(R.string.shared_by, item.sharedBy),
                        style = t.labelSmall,
                        color = c.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!details) Text("$date  ·  ${entry.summaryLabel}", style = t.labelSmall, color = c.onSurfaceVariant, maxLines = 1)
                if (tracked?.lastError != null &&
                    (tracked.syncStatus == SyncStatus.ERROR ||
                        tracked.syncStatus == SyncStatus.CONFLICT ||
                        tracked.syncStatus == SyncStatus.PENDING_UPLOAD)
                ) {
                    val errorTint = when (tracked.syncStatus) {
                        SyncStatus.ERROR -> c.error
                        SyncStatus.CONFLICT -> warningColor
                        else -> c.onSurfaceVariant
                    }
                    Text(tracked.lastError, color = errorTint, style = t.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (thin) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Status(entry, isLocal, isTrash, actions)
                        if (!selectionMode && entry.canKeepOffline(isLocal, isTrash)) {
                            OfflineToggleButton(
                                keptOffline = tracked?.isPinned == true,
                                onClick = {
                                    onFocus()
                                    if (entry.shortcut) actions.pinTracked(tracked!!) else actions.pin(item)
                                }
                            )
                        }
                    }
                }
            }
            if (details) {
                if (locationWidth > 0.dp) Text(sourceLocation ?: "—",
                    Modifier.width(locationWidth).padding(horizontal = 10.dp),
                    color = c.onSurfaceVariant, style = t.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    date,
                    Modifier.width(columnWidths.modifiedDp.dp).padding(start = 10.dp, end = 6.dp),
                    c.onSurfaceVariant,
                    style = t.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (wide) Text(
                    when {
                        item.isFolder -> stringResource(R.string.folder)
                        item.extension.isEmpty() && !item.isGoogleNativeDoc -> stringResource(R.string.file)
                        else -> resolveFileTypeLabel(item.extension, item.mimeType, false)
                    },
                    Modifier.width(columnWidths.typeDp.dp).padding(start = 10.dp, end = 6.dp),
                    c.onSurfaceVariant,
                    style = t.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    entry.sizeLabel,
                    Modifier.width(columnWidths.sizeDp.dp).padding(start = 10.dp, end = 6.dp),
                    c.onSurfaceVariant,
                    style = t.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!thin) Box(
                Modifier.width(if (details) columnWidths.statusDp.dp else 136.dp)
                    .padding(start = if (details) 10.dp else 0.dp, end = if (details) 6.dp else 0.dp)
            ) { Status(entry, isLocal, isTrash, actions) }
            if (!thin) {
                if (!selectionMode && entry.canKeepOffline(isLocal, isTrash)) {
                    OfflineToggleButton(
                        keptOffline = tracked?.isPinned == true,
                        onClick = {
                            onFocus()
                            if (entry.shortcut) actions.pinTracked(tracked!!) else actions.pin(item)
                        }
                    )
                } else if (!isLocal && !isTrash) {
                    Spacer(Modifier.width(40.dp))
                }
            }
            if (!selectionMode) {
                FileMenu(entry, actions, isLocal = isLocal, isSharedRoot = isSharedRoot, isTrash = isTrash, onOpenMenu = onFocus)
            } else {
                Spacer(Modifier.width(48.dp))
            }
        }
        if (!selectionMode) {
            FilePopup(
                expanded = contextMenuOpen,
                onDismissRequest = { contextMenuOpen = false },
                offset = contextMenuOffset
            ) {
                FileMenuContent(
                    entry = entry,
                    actions = actions,
                    isLocal = isLocal,
                    isSharedRoot = isSharedRoot,
                    isTrash = isTrash,
                    onDismiss = { contextMenuOpen = false }
                )
            }
        }
    }
}

@Composable
private fun PinMark(description: String = stringResource(R.string.pinned)) {
    Icon(Icons.Outlined.PushPin, description, Modifier.padding(start = 7.dp).size(16.dp).rotate(28f), MaterialTheme.colorScheme.primary)
}

internal fun BrowserEntry.canKeepOffline(isLocal: Boolean, isTrash: Boolean): Boolean =
    !isLocal && !isTrash && !item.isFolder && !item.isGoogleNativeDoc

@Composable
private fun OfflineToggleButton(
    keptOffline: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = MaterialTheme.colorScheme
    FileHint(stringResource(if (keptOffline) R.string.remove_offline else R.string.make_offline)) {
        IconButton(onClick = onClick, modifier = modifier.size(40.dp)) {
            Icon(
                imageVector = if (keptOffline) Icons.Filled.CloudDone else Icons.Outlined.CloudDone,
                contentDescription = stringResource(if (keptOffline) R.string.remove_offline else R.string.make_offline),
                modifier = Modifier.size(21.dp),
                tint = if (keptOffline) c.primary else c.onSurfaceVariant.copy(alpha = 0.65f)
            )
        }
    }
}

@Composable
private fun DropHereBadge(modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(c.primary)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.DriveFileMove,
            contentDescription = null,
            tint = c.onPrimary,
            modifier = Modifier.size(12.dp)
        )
        Text(
            text = stringResource(R.string.drag_drop_here),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = c.onPrimary,
            maxLines = 1
        )
    }
}

@Composable
internal fun GridFile(
    mode: FileViewMode,
    entry: BrowserEntry,
    accountId: String?,
    provider: CloudProviderType?,
    sourceLocation: String?,
    isLocal: Boolean,
    isSharedRoot: Boolean,
    isTrash: Boolean,
    focused: Boolean,
    selected: Boolean,
    selectionMode: Boolean,
    canSelect: Boolean,
    isCut: Boolean,
    dragEnabled: Boolean,
    dropTarget: FileDropTarget?,
    isDropHovered: Boolean,
    isBeingDragged: Boolean,
    isArmed: Boolean,
    onBuildDragPayload: (BrowserEntry, Boolean) -> FileDragPayload?,
    onFocusedKeyChange: (String?) -> Unit,
    actions: FileActions
) {
    val c = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val doubleTapTimeoutMs = LocalViewConfiguration.current.doubleTapTimeoutMillis
    val highlighted = if (selectionMode) selected else focused
    val cardScale = when {
        isDropHovered -> 1.04f
        isArmed -> 1.02f
        else -> 1f
    }
    val shape = CardShape16
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val hoverAlpha by animateFloatAsState(if (hovered && !highlighted) .07f else 0f, label = "File hover")
    var contextMenuOpen by remember(entry.key) { mutableStateOf(false) }
    var contextMenuOffset by remember(entry.key) { mutableStateOf(DpOffset.Zero) }
    val boxHeightRef = remember(entry.key) { IntRef() }
    val tapTracker = remember(entry.key) { TapTracker() }
    val onFocus = remember(entry.key, onFocusedKeyChange) { { onFocusedKeyChange(entry.key) } }
    val onToggleSelect = remember(entry.key, entry.item, onFocusedKeyChange, actions) {
        {
            onFocusedKeyChange(entry.key)
            actions.toggleSelect(entry.item)
        }
    }
    Box(
        Modifier
            .padding(vertical = 6.dp)
            .fillMaxWidth()
            .onSizeChanged { boxHeightRef.value = it.height }
            .fileDropTarget(dropTarget, enabled = dropTarget != null)
            .fileDragAndLongPress(
                itemKey = entry.key,
                dragEnabled = dragEnabled,
                canSelect = canSelect,
                isSelected = selected,
                rightClickEnabled = !selectionMode,
                onRightClick = { pos ->
                    onFocus()
                    contextMenuOffset = with(density) {
                        DpOffset(pos.x.toDp(), (pos.y - boxHeightRef.value).toDp())
                    }
                    contextMenuOpen = true
                },
                onPointerDown = tapTracker::down,
                onLongSelect = if (canSelect) onToggleSelect else null,
                onModifierSelect = if (canSelect) { ctrl, shift -> actions.modifierSelect(entry.item, ctrl, shift) } else null,
                buildPayload = { onBuildDragPayload(entry, it) }
            )
            .then(
                if (cardScale != 1f) Modifier.graphicsLayer {
                    scaleX = cardScale
                    scaleY = cardScale
                } else Modifier
            )
            .alpha(if (isBeingDragged) 0.42f else if (isCut) 0.55f else 1f)
            .clip(shape)
            .background(
                when {
                    isDropHovered -> c.primaryContainer.copy(alpha = 0.88f)
                    highlighted || isArmed -> c.primaryContainer.copy(alpha = .68f)
                    else -> c.surfaceVariant.copy(alpha = .66f)
                }
            )
            .then(
                when {
                    isDropHovered -> Modifier.border(2.dp, c.primary, shape)
                    selectionMode && selected && focused -> Modifier.border(2.dp, c.primary, shape)
                    highlighted || isArmed || focused -> Modifier.border(1.5.dp, c.primary.copy(alpha = .65f), shape)
                    else -> Modifier
                }
            )
            .hoverable(hover).background(c.primary.copy(alpha = hoverAlpha)).semantics { this.selected = highlighted }
            .clickable {
                if (selectionMode) {
                    onToggleSelect()
                } else {
                    onFocus()
                    if (tapTracker.shouldOpen(doubleTapTimeoutMs)) entry.openWith(actions)
                }
            }
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (entry.item.isFolder) FolderArt(entry.item.name, 54.dp * mode.iconScale, isVault = entry.item.isVault)
            else FileVisual(
                item = entry.item,
                tracked = entry.tracked,
                accountId = accountId,
                provider = provider,
                isLocal = isLocal,
                mode = mode
            )
            val nameModifier = Modifier
                .padding(top = 8.dp)
                .clip(NameShape8)
                .padding(horizontal = 6.dp, vertical = 3.dp)
            Text(
                entry.item.name,
                nameModifier,
                color = if (highlighted || isDropHovered || isArmed) c.primary else c.onSurface,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (highlighted || isDropHovered) FontWeight.SemiBold else FontWeight.Medium,
                textAlign = TextAlign.Center,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (isDropHovered) {
                DropHereBadge(Modifier.padding(top = 4.dp))
            }
            if (!sourceLocation.isNullOrBlank()) {
                Row(
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                        tint = c.onSurfaceVariant
                    )
                    Text(
                        text = sourceLocation,
                        style = MaterialTheme.typography.labelSmall,
                        color = c.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (!entry.shortcut && !entry.item.sharedBy.isNullOrBlank()) {
                Text(
                    stringResource(R.string.shared_by, entry.item.sharedBy),
                    style = MaterialTheme.typography.labelSmall,
                    color = c.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(entry.summaryLabel, style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Status(entry, isLocal, isTrash, actions)
                if (!selectionMode && entry.canKeepOffline(isLocal, isTrash)) {
                    OfflineToggleButton(
                        keptOffline = entry.tracked?.isPinned == true,
                        onClick = {
                            onFocus()
                            if (entry.shortcut) actions.pinTracked(entry.tracked!!) else actions.pin(entry.item)
                        }
                    )
                }
            }
        }
        if (!selectionMode) {
            Box(Modifier.align(Alignment.TopEnd)) {
                FileMenu(entry, actions, isLocal = isLocal, isSharedRoot = isSharedRoot, isTrash = isTrash, onOpenMenu = onFocus)
            }
            FilePopup(
                expanded = contextMenuOpen,
                onDismissRequest = { contextMenuOpen = false },
                offset = contextMenuOffset
            ) {
                FileMenuContent(
                    entry = entry,
                    actions = actions,
                    isLocal = isLocal,
                    isSharedRoot = isSharedRoot,
                    isTrash = isTrash,
                    onDismiss = { contextMenuOpen = false }
                )
            }
        }
        if (selectionMode) {
            SelectionBadge(
                checked = selected,
                onToggle = onToggleSelect,
                modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
            )
        } else if (entry.isPinned && entry.item.isFolder) {
            Box(Modifier.padding(top = 16.dp)) {
                PinMark(stringResource(R.string.pinned))
            }
        }
    }
}

@Composable
private fun Status(entry: BrowserEntry, isLocal: Boolean, isTrash: Boolean, actions: FileActions) {
    val c = MaterialTheme.colorScheme
    if (isTrash) {
        Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(18.dp), c.onSurfaceVariant)
            Text(stringResource(R.string.trash_bin), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
        return
    }
    if (isLocal) {
        Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Outlined.TabletAndroid, null, Modifier.size(18.dp), c.onSurfaceVariant)
            Text(stringResource(R.string.on_device), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
        return
    }
    val status = entry.tracked?.syncStatus
    val (label, icon, color) = when (status) {
        null -> Triple(stringResource(R.string.in_cloud), Icons.Outlined.CloudQueue, c.onSurfaceVariant)
        SyncStatus.SYNCED -> Triple(stringResource(R.string.synced), Icons.Outlined.CheckCircle, c.onSecondaryContainer)
        SyncStatus.CONFLICT -> Triple(stringResource(R.string.choose_version), Icons.Outlined.WarningAmber, warningColor)
        SyncStatus.ERROR -> Triple(stringResource(R.string.sync_failed), Icons.Outlined.ErrorOutline, c.error)
        SyncStatus.UPLOADING -> Triple(stringResource(R.string.uploading), Icons.Outlined.CloudUpload, c.primary)
        SyncStatus.PENDING_UPLOAD -> Triple(stringResource(R.string.pending_sync), Icons.Outlined.CloudSync, c.primary)
    }
    val modifier = if (status == SyncStatus.CONFLICT) Modifier.clip(CircleShape)
        .background(Color(0x22FF9A00)).clickable { actions.conflict(entry.tracked!!) }.padding(horizontal = 9.dp, vertical = 5.dp)
        else Modifier.padding(vertical = 3.dp)
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, null, Modifier.size(18.dp), color)
        Text(label, style = if (status == null) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall, color = if (status == SyncStatus.SYNCED) c.onSurfaceVariant else color)
    }
}
