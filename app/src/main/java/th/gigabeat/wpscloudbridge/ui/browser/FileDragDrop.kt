package th.gigabeat.wpscloudbridge.ui.browser

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.withTimeoutOrNull
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.local.db.AccountEntity
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.domain.model.Breadcrumb
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.domain.model.PinnedFolder
import th.gigabeat.wpscloudbridge.domain.model.isSelfOrDescendantDestination
import kotlin.math.roundToInt

internal const val DROP_PRIORITY_FOLDER_ITEM = 1
internal const val DROP_PRIORITY_NAVIGATION = 2

@Immutable
data class FileDragPayload(
    val sourceAccountId: String,
    val sourceProvider: CloudProviderType,
    val sourceFolderId: String?,
    val sourceIsDirectFolderListing: Boolean,
    val items: List<CloudItem>,
    val isMouseDrag: Boolean = false
) {
    val itemIds: Set<String> = items.mapTo(mutableSetOf()) { it.selectionKey }
}

@Immutable
sealed interface FileDropTarget {
    val id: String
    val label: String
    val accountId: String
    val folderId: String?
    val breadcrumbs: List<Breadcrumb>

    data class FolderItem(
        val folder: CloudItem,
        override val accountId: String,
        override val breadcrumbs: List<Breadcrumb>
    ) : FileDropTarget {
        override val id: String = "folder:$accountId:${folder.id}"
        override val label: String = folder.name
        override val folderId: String = folder.id
    }

    data class BreadcrumbFolder(
        val index: Int,
        val crumb: Breadcrumb,
        override val accountId: String,
        override val breadcrumbs: List<Breadcrumb>,
        override val label: String = crumb.name
    ) : FileDropTarget {
        override val id: String = "crumb:$accountId:$index:${crumb.id ?: "root"}"
        override val folderId: String? = crumb.id
    }

    data class PinnedDestination(
        val pinned: PinnedFolder
    ) : FileDropTarget {
        override val id: String = "pinned:${pinned.key}"
        override val label: String = pinned.name
        override val accountId: String = pinned.accountId
        override val folderId: String? = pinned.folderId
        override val breadcrumbs: List<Breadcrumb> = pinned.breadcrumbs
    }

    data class AccountRoot(
        val account: AccountEntity,
        override val label: String
    ) : FileDropTarget {
        override val id: String = "account:${account.id}"
        override val accountId: String = account.id
        override val folderId: String? = null
        override val breadcrumbs: List<Breadcrumb> = listOf(Breadcrumb(null, label))
    }
}

internal data class RegisteredDropTarget(
    val target: FileDropTarget,
    val boundsInRoot: Rect,
    val priority: Int,
    val clipToListViewport: Boolean
)

internal fun canDropOnTarget(
    payload: FileDragPayload,
    target: FileDropTarget
): Boolean {
    if (payload.items.isEmpty()) return false
    if (target.folderId == SHARED_ROOT_BREADCRUMB_ID || target.folderId == TRASH_ROOT_BREADCRUMB_ID) {
        return false
    }
    val sameAccountItems = payload.items.filter { (it.accountId ?: payload.sourceAccountId) == target.accountId }
    if (sameAccountItems.isNotEmpty()) {
        val hasCycle = sameAccountItems.any { item ->
            item.isFolder && isSelfOrDescendantDestination(
                folderId = item.id,
                destFolderId = target.folderId,
                destBreadcrumbs = target.breadcrumbs
            )
        }
        if (hasCycle) return false

        val allAlreadyInTarget = sameAccountItems.size == payload.items.size && sameAccountItems.all { item ->
            val effectiveParent = item.parentId ?: payload.sourceFolderId
            effectiveParent == target.folderId ||
                (payload.sourceIsDirectFolderListing && payload.sourceFolderId == target.folderId)
        }
        if (allAlreadyInTarget) return false
    }
    return true
}

internal fun resolveDropTarget(
    pointerInRoot: Offset,
    payload: FileDragPayload,
    targets: Collection<RegisteredDropTarget>,
    listViewportBounds: Rect?
): FileDropTarget? {
    var best: RegisteredDropTarget? = null
    var bestArea = Float.MAX_VALUE
    for (entry in targets) {
        val raw = entry.boundsInRoot
        val effectiveBounds = if (entry.clipToListViewport && listViewportBounds != null) {
            raw.intersect(listViewportBounds)
        } else {
            raw
        }
        if (effectiveBounds.width <= 1f || effectiveBounds.height <= 1f) continue
        if (!effectiveBounds.contains(pointerInRoot)) continue
        if (!canDropOnTarget(payload, entry.target)) continue

        val area = effectiveBounds.width * effectiveBounds.height
        val isBetter = best == null ||
            entry.priority > best.priority ||
            (entry.priority == best.priority && area < bestArea)
        if (isBetter) {
            best = entry
            bestArea = area
        }
    }
    return best?.target
}

@Stable
internal class FileDragDropController {
    var activeDrag by mutableStateOf<FileDragPayload?>(null)
        private set

    var pointerInRoot by mutableStateOf(Offset.Unspecified)
        private set

    var armedItemKey by mutableStateOf<String?>(null)
        private set

    var hoveredTarget by mutableStateOf<FileDropTarget?>(null)
        private set

    var listViewportBounds by mutableStateOf<Rect?>(null)

    var rootOriginInRoot by mutableStateOf(Offset.Zero)
    var rootSizePx by mutableStateOf(IntSize.Zero)

    private val targetResolvers = LinkedHashMap<String, () -> RegisteredDropTarget?>()

    val isDragging: Boolean
        get() = activeDrag != null

    fun isItemBeingDragged(itemId: String): Boolean =
        activeDrag?.itemIds?.contains(itemId) == true

    fun isTargetHovered(targetId: String): Boolean =
        activeDrag != null && hoveredTarget?.id == targetId

    fun setArmedItem(key: String) {
        armedItemKey = key
    }

    fun clearArmedItem(key: String) {
        if (armedItemKey == key) {
            armedItemKey = null
        }
    }

    fun startDrag(payload: FileDragPayload, initialPointerInRoot: Offset) {
        armedItemKey = null
        activeDrag = payload
        pointerInRoot = initialPointerInRoot
        recomputeHoveredTarget()
    }

    fun updatePointer(newPointerInRoot: Offset) {
        if (activeDrag == null) return
        pointerInRoot = newPointerInRoot
        recomputeHoveredTarget()
    }

    fun completeDrag(onDrop: (FileDragPayload, FileDropTarget) -> Unit) {
        val payload = activeDrag
        val target = hoveredTarget
        resetDragState()
        if (payload != null && target != null && canDropOnTarget(payload, target)) {
            onDrop(payload, target)
        }
    }

    fun cancelDrag() {
        resetDragState()
    }

    private fun resetDragState() {
        activeDrag = null
        pointerInRoot = Offset.Unspecified
        hoveredTarget = null
        armedItemKey = null
    }

    fun registerTargetResolver(
        targetId: String,
        resolver: () -> RegisteredDropTarget?
    ) {
        targetResolvers[targetId] = resolver
        if (activeDrag != null) {
            recomputeHoveredTarget()
        }
    }

    fun unregisterTarget(targetId: String) {
        val removed = targetResolvers.remove(targetId)
        if (removed != null && hoveredTarget?.id == targetId) {
            recomputeHoveredTarget()
        }
    }

    fun notifyTargetGeometryChanged() {
        if (activeDrag != null) {
            recomputeHoveredTarget()
        }
    }

    private fun recomputeHoveredTarget() {
        val payload = activeDrag
        val pointer = pointerInRoot
        if (payload == null || pointer == Offset.Unspecified) {
            hoveredTarget = null
            return
        }
        val activeTargets = ArrayList<RegisteredDropTarget>(targetResolvers.size)
        for (resolver in targetResolvers.values) {
            resolver()?.let { activeTargets.add(it) }
        }
        hoveredTarget = resolveDropTarget(
            pointerInRoot = pointer,
            payload = payload,
            targets = activeTargets,
            listViewportBounds = listViewportBounds
        )
    }
}

internal val LocalFileDragDropController = compositionLocalOf<FileDragDropController?> { null }

private class FileDropTargetElement(
    val controller: FileDragDropController,
    val target: FileDropTarget,
    val priority: Int,
    val clipToListViewport: Boolean
) : ModifierNodeElement<FileDropTargetNode>() {
    override fun equals(other: Any?) = other is FileDropTargetElement &&
        controller === other.controller && target == other.target &&
        priority == other.priority && clipToListViewport == other.clipToListViewport

    override fun hashCode(): Int =
        ((controller.hashCode() * 31 + target.hashCode()) * 31 + priority) * 31 + clipToListViewport.hashCode()

    override fun create() = FileDropTargetNode(controller, target, priority, clipToListViewport)

    override fun update(node: FileDropTargetNode) {
        node.updateTarget(controller, target, priority, clipToListViewport)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "fileDropTarget"
        properties["targetId"] = target.id
    }
}

private class FileDropTargetNode(
    private var controller: FileDragDropController,
    private var target: FileDropTarget,
    private var priority: Int,
    private var clipToListViewport: Boolean
) : Modifier.Node(), GlobalPositionAwareModifierNode {

    private var registeredId: String? = null
    private var lastCoords: LayoutCoordinates? = null

    private val resolver: () -> RegisteredDropTarget? = {
        val coords = lastCoords
        if (isAttached && coords != null && coords.isAttached) {
            RegisteredDropTarget(
                target = target,
                boundsInRoot = coords.boundsInRoot(),
                priority = priority,
                clipToListViewport = clipToListViewport
            )
        } else null
    }

    override fun onAttach() {
        controller.registerTargetResolver(target.id, resolver)
        registeredId = target.id
    }

    fun updateTarget(
        newController: FileDragDropController,
        newTarget: FileDropTarget,
        newPriority: Int,
        newClip: Boolean
    ) {
        val oldId = registeredId
        if (oldId != null && (controller !== newController || oldId != newTarget.id)) {
            controller.unregisterTarget(oldId)
            registeredId = null
        }
        controller = newController
        target = newTarget
        priority = newPriority
        clipToListViewport = newClip
        if (isAttached && registeredId != target.id) {
            controller.registerTargetResolver(target.id, resolver)
            registeredId = target.id
        } else if (isAttached) {
            controller.notifyTargetGeometryChanged()
        }
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        if (!coordinates.isAttached) return
        lastCoords = coordinates
        if (controller.isDragging) {
            controller.notifyTargetGeometryChanged()
        }
    }

    override fun onDetach() {
        registeredId?.let { controller.unregisterTarget(it) }
        registeredId = null
        lastCoords = null
    }
}

@Composable
internal fun Modifier.fileDropTarget(
    target: FileDropTarget?,
    enabled: Boolean = true,
    priority: Int = DROP_PRIORITY_FOLDER_ITEM,
    clipToListViewport: Boolean = priority == DROP_PRIORITY_FOLDER_ITEM
): Modifier {
    if (target == null || !enabled) return this
    val controller = LocalFileDragDropController.current ?: return this
    return this.then(FileDropTargetElement(controller, target, priority, clipToListViewport))
}

private class CoordsRef(var value: LayoutCoordinates? = null)

@Composable
internal fun Modifier.fileDragRootHost(
    controller: FileDragDropController,
    onDrop: (FileDragPayload, FileDropTarget) -> Unit
): Modifier {
    val latestOnDrop by rememberUpdatedState(onDrop)
    val rootCoordsRef = remember { CoordsRef() }

    return this
        .onGloballyPositioned { coords ->
            if (coords.isAttached) {
                rootCoordsRef.value = coords
                controller.rootOriginInRoot = coords.positionInRoot()
                controller.rootSizePx = coords.size
            }
        }
        .pointerInput(controller) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (!controller.isDragging) continue

                    val coords = rootCoordsRef.value
                    val primary = event.changes.firstOrNull { it.pressed } ?: event.changes.firstOrNull()
                    if (primary != null && coords != null && coords.isAttached) {
                        val rootPos = coords.localToRoot(primary.position)
                        controller.updatePointer(rootPos)
                    }

                    val anyPressed = event.changes.any { it.pressed }
                    event.changes.forEach { it.consume() }

                    if (!anyPressed) {
                        if (event.type == PointerEventType.Release) {
                            controller.completeDrag(latestOnDrop)
                        } else {
                            controller.cancelDrag()
                        }
                    }
                }
            }
        }
}

private class DragPressState {
    var dragEnabled: Boolean = false
    var canSelect: Boolean = false
    var isSelected: Boolean = false
    var rightClickEnabled: Boolean = false
    var onRightClick: ((Offset) -> Unit)? = null
    var onPointerDown: (Boolean) -> Unit = {}
    var onLongSelect: (() -> Unit)? = null
    var onModifierSelect: ((ctrl: Boolean, shift: Boolean) -> Unit)? = null
    var buildPayload: (isMouseDrag: Boolean) -> FileDragPayload? = { null }
    var coords: LayoutCoordinates? = null
}

@Composable
internal fun Modifier.fileDragAndLongPress(
    itemKey: String,
    dragEnabled: Boolean,
    canSelect: Boolean,
    isSelected: Boolean = false,
    rightClickEnabled: Boolean = false,
    onRightClick: ((Offset) -> Unit)? = null,
    onLongSelect: (() -> Unit)?,
    onPointerDown: (Boolean) -> Unit = {},
    onModifierSelect: ((ctrl: Boolean, shift: Boolean) -> Unit)? = null,
    buildPayload: (isMouseDrag: Boolean) -> FileDragPayload?
): Modifier {
    val controller = LocalFileDragDropController.current
    val hwMods = LocalHardwareModifierState.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val mouseDragSlopPx = remember(density) { with(density) { 10.dp.toPx() } }

    val state = remember(itemKey) { DragPressState() }
    state.dragEnabled = dragEnabled
    state.canSelect = canSelect
    state.isSelected = isSelected
    state.rightClickEnabled = rightClickEnabled
    state.onRightClick = onRightClick
    state.onPointerDown = onPointerDown
    state.onLongSelect = onLongSelect
    state.onModifierSelect = onModifierSelect
    state.buildPayload = buildPayload

    return this
        .then(
            if (dragEnabled) {
                Modifier.onGloballyPositioned { coords ->
                    if (coords.isAttached) {
                        state.coords = coords
                    }
                }
            } else Modifier
        )
        .pointerInput(controller, itemKey) {
            val touchSlop = viewConfiguration.touchSlop
            val longPressTimeout = viewConfiguration.longPressTimeoutMillis

            awaitPointerEventScope {
                while (true) {
                    val firstEvent = awaitPointerEvent(PointerEventPass.Initial)
                    if (firstEvent.type != PointerEventType.Press) continue
                    if (controller?.isDragging == true) continue
                    if (firstEvent.buttons.isSecondaryPressed) {
                        if (state.rightClickEnabled) {
                            val change = firstEvent.changes.firstOrNull()
                            if (change != null) {
                                change.consume()
                                state.onRightClick?.invoke(change.position)
                            }
                        }
                        continue
                    }

                    val down = firstEvent.changes.firstOrNull { it.pressed && !it.previousPressed }
                        ?: continue
                    if (down.isConsumed) continue

                    val isMouse = down.type == PointerType.Mouse
                    state.onPointerDown(isMouse)
                    val pointerMods = firstEvent.keyboardModifiers
                    val ctrlDown = pointerMods.isCtrlPressed ||
                        pointerMods.isMetaPressed ||
                        (hwMods?.isPrimaryPressed == true)
                    val shiftDown = pointerMods.isShiftPressed ||
                        (hwMods?.isShiftPressed == true)

                    // Hardware keyboard modifier click/tap (Ctrl+Select, Shift+Select, Ctrl+Shift+Select)
                    if ((ctrlDown || shiftDown) && state.canSelect && state.onModifierSelect != null) {
                        if (isMouse && !firstEvent.buttons.isPrimaryPressed) continue
                        val startPos = down.position
                        var moved = false
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (controller?.isDragging == true) break
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed) break
                            if (!change.pressed) {
                                if (!moved && event.type == PointerEventType.Release) {
                                    change.consume()
                                    state.onModifierSelect?.invoke(ctrlDown, shiftDown)
                                }
                                break
                            }
                            if ((change.position - startPos).getDistance() > touchSlop) {
                                moved = true
                                break
                            }
                        }
                        continue
                    }

                    if (isMouse) {
                        if (!firstEvent.buttons.isPrimaryPressed) continue
                        if (!state.dragEnabled || controller == null) continue
                        val startPos = down.position
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (controller.isDragging) break
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed || change.isConsumed) break
                            if ((change.position - startPos).getDistance() >= mouseDragSlopPx) {
                                val coords = state.coords
                                val payload = state.buildPayload(true)
                                if (payload != null && coords != null && coords.isAttached) {
                                    change.consume()
                                    controller.startDrag(payload, coords.localToRoot(change.position))
                                }
                                break
                            }
                        }
                    } else {
                        if (!state.canSelect && !state.dragEnabled) continue
                        val startPos = down.position
                        val startRootPos = state.coords?.takeIf { it.isAttached }?.localToRoot(startPos)
                        val cancelledBeforeLongPress: Boolean = withTimeoutOrNull<Boolean>(longPressTimeout) {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (controller?.isDragging == true) return@withTimeoutOrNull true
                                if (event.changes.count { it.pressed } > 1) return@withTimeoutOrNull true
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: return@withTimeoutOrNull true
                                if (!change.pressed || change.isConsumed) return@withTimeoutOrNull true
                                if ((change.position - startPos).getDistance() > touchSlop) {
                                    return@withTimeoutOrNull true
                                }
                            }
                            @Suppress("UNREACHABLE_CODE")
                            false
                        } ?: false

                        if (cancelledBeforeLongPress) continue

                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)

                        // Enter multi-select immediately on long-press without waiting for finger lift.
                        // Keep an already-selected item selected when drag is enabled so holding drags the selection.
                        if (state.canSelect && (!state.isSelected || !state.dragEnabled)) {
                            state.onLongSelect?.invoke()
                        }

                        if (!state.dragEnabled || controller == null) {
                            // Consume events until release so clickable does not also fire click.
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                change.consume()
                                if (!change.pressed) break
                            }
                            continue
                        }

                        // Compare drag distance in root coordinates so any layout shift from
                        // SelectionActionBar appearing does not falsely trigger drag.
                        val dragAnchorRoot = startRootPos
                            ?: state.coords?.takeIf { it.isAttached }?.localToRoot(startPos)

                        controller.setArmedItem(itemKey)
                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (controller.isDragging) break
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (change.isConsumed) break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                val coords = state.coords
                                val movedDistance = if (dragAnchorRoot != null && coords != null && coords.isAttached) {
                                    (coords.localToRoot(change.position) - dragAnchorRoot).getDistance()
                                } else {
                                    (change.position - startPos).getDistance()
                                }
                                change.consume()
                                if (movedDistance >= touchSlop) {
                                    val payload = state.buildPayload(false)
                                    if (payload != null && coords != null && coords.isAttached) {
                                        controller.startDrag(payload, coords.localToRoot(change.position))
                                    }
                                    break
                                }
                            }
                        } finally {
                            controller.clearArmedItem(itemKey)
                        }
                    }
                }
            }
        }
}

@Composable
internal fun FileDragGhostOverlay(
    controller: FileDragDropController,
    modifier: Modifier = Modifier
) {
    val payload = controller.activeDrag ?: return
    val pointer = controller.pointerInRoot
    if (pointer == Offset.Unspecified) return

    val density = LocalDensity.current
    val c = MaterialTheme.colorScheme
    val hovered = controller.hoveredTarget
    var cardSize by remember { mutableStateOf(IntSize.Zero) }

    val localPointer = pointer - controller.rootOriginInRoot
    val padPx = with(density) { 12.dp.toPx() }
    val touchLiftPx = with(density) { 32.dp.toPx() }
    val mouseOffsetPx = with(density) { 16.dp.toPx() }

    val rawX = if (payload.isMouseDrag) {
        localPointer.x + mouseOffsetPx
    } else {
        localPointer.x - cardSize.width / 2f
    }
    val rawY = if (payload.isMouseDrag) {
        localPointer.y + mouseOffsetPx
    } else {
        localPointer.y - cardSize.height - touchLiftPx
    }

    val maxX = (controller.rootSizePx.width - cardSize.width - padPx).coerceAtLeast(padPx)
    val maxY = (controller.rootSizePx.height - cardSize.height - padPx).coerceAtLeast(padPx)
    val clampedX = if (cardSize.width > 0 && controller.rootSizePx.width > 0) {
        rawX.coerceIn(padPx, maxX)
    } else rawX
    val clampedY = if (cardSize.height > 0 && controller.rootSizePx.height > 0) {
        rawY.coerceIn(padPx, maxY)
    } else rawY

    val borderColor by animateColorAsState(
        targetValue = if (hovered != null) c.primary else c.outlineVariant,
        label = "dragGhostBorder"
    )
    val containerColor by animateColorAsState(
        targetValue = if (hovered != null) c.primaryContainer else c.surfaceContainerHigh,
        label = "dragGhostContainer"
    )

    val first = payload.items.first()
    val count = payload.items.size
    val title = if (count == 1) first.name else stringResource(R.string.drag_items_count, count)
    val subtitle = if (hovered != null) {
        stringResource(R.string.drag_move_to_folder, hovered.label.ifEmpty { stringResource(R.string.home) })
    } else {
        stringResource(R.string.drag_drop_hint)
    }

    Box(modifier.fillMaxSize()) {
        Surface(
            modifier = Modifier
                .offset { IntOffset(clampedX.roundToInt(), clampedY.roundToInt()) }
                .onSizeChanged { cardSize = it }
                .widthIn(min = 180.dp, max = 300.dp),
            shape = RoundedCornerShape(16.dp),
            color = containerColor.copy(alpha = 0.96f),
            border = BorderStroke(if (hovered != null) 2.dp else 1.dp, borderColor),
            shadowElevation = 12.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(contentAlignment = Alignment.BottomEnd) {
                    if (count > 1) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .background(c.primary.copy(alpha = 0.14f), RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.FolderOpen,
                                contentDescription = null,
                                tint = c.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    } else if (first.isFolder) {
                        FolderArt(first.name, 36.dp)
                    } else {
                        Paper(first.extension, first.mimeType)
                    }
                    if (count > 1) {
                        Box(
                            modifier = Modifier
                                .background(c.primary, CircleShape)
                                .padding(horizontal = 6.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = "$count",
                                color = c.onPrimary,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (hovered != null) c.onPrimaryContainer else c.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (hovered != null) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.DriveFileMove,
                                contentDescription = null,
                                tint = c.primary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (hovered != null) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (hovered != null) c.primary else c.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
