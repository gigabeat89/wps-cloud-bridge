package th.gigabeat.wpscloudbridge.ui.browser

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.WrapText
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.ui.theme.RoyalBlue
import th.gigabeat.wpscloudbridge.util.FileUtils
import th.gigabeat.wpscloudbridge.util.PreviewKind
import th.gigabeat.wpscloudbridge.util.QuickPreviewHelper
import th.gigabeat.wpscloudbridge.util.TextPreviewContent
import java.io.File

@Composable
internal fun QuickPreviewDialog(
    state: QuickPreviewState,
    currentIndex: Int = -1,
    totalCount: Int = 0,
    onPrevious: (() -> Unit)? = null,
    onNext: (() -> Unit)? = null,
    onOpenInWps: () -> Unit,
    onRetry: () -> Unit,
    onCopyText: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    var subtitleDetail by remember(state.item.id, state.localFile?.absolutePath) { mutableStateOf<String?>(null) }
    val dialogFocusRequester = remember { FocusRequester() }
    val latestOnPrevious by rememberUpdatedState(onPrevious)
    val latestOnNext by rememberUpdatedState(onNext)
    val latestOnDismiss by rememberUpdatedState(onDismiss)

    LaunchedEffect(Unit) {
        runCatching { dialogFocusRequester.requestFocus() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .fillMaxHeight(0.90f)
                .widthIn(max = 1120.dp)
                .focusRequester(dialogFocusRequester)
                .focusable()
                .onPreviewKeyEvent { keyEvent ->
                    if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (keyEvent.key) {
                        Key.DirectionLeft -> {
                            latestOnPrevious?.invoke()
                            latestOnPrevious != null
                        }
                        Key.DirectionRight -> {
                            latestOnNext?.invoke()
                            latestOnNext != null
                        }
                        Key.Escape, Key.Spacebar -> {
                            latestOnDismiss()
                            true
                        }
                        else -> false
                    }
                },
            shape = RoundedCornerShape(22.dp),
            color = c.surface,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, c.outlineVariant)
        ) {
            Column(Modifier.fillMaxSize()) {
                BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                    val compact = maxWidth < 720.dp
                    val tiny = maxWidth < 340.dp
                    val tools: @Composable RowScope.() -> Unit = {
                        if (totalCount > 1 && currentIndex >= 0) {
                            Surface(
                                shape = CircleShape,
                                color = c.surfaceVariant.copy(alpha = 0.75f),
                                border = BorderStroke(1.dp, c.outlineVariant.copy(alpha = 0.7f))
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 2.dp)
                                ) {
                                    IconButton(
                                        onClick = { onPrevious?.invoke() },
                                        enabled = onPrevious != null,
                                        modifier = Modifier.size(44.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ChevronLeft,
                                            contentDescription = stringResource(R.string.preview_previous),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Text(
                                        text = "${currentIndex + 1} / $totalCount",
                                        style = t.labelMedium,
                                        color = c.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 4.dp)
                                    )
                                    IconButton(
                                        onClick = { onNext?.invoke() },
                                        enabled = onNext != null,
                                        modifier = Modifier.size(44.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ChevronRight,
                                            contentDescription = stringResource(R.string.preview_next),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                        Button(
                            onClick = onOpenInWps,
                            colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue, contentColor = Color.White),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            val btnLabelRes = when {
                                state.item.isFolder -> R.string.preview_open_folder
                                state.item.isGoogleNativeDoc -> R.string.open_docs
                                state.canOpenInWps -> R.string.open_wps
                                else -> R.string.open_with
                            }
                            Icon(
                                imageVector = when {
                                    state.item.isFolder -> Icons.Outlined.FolderOpen
                                    state.canOpenInWps || state.item.isGoogleNativeDoc -> Icons.AutoMirrored.Outlined.OpenInNew
                                    else -> Icons.Outlined.Apps
                                },
                                contentDescription = if (tiny) stringResource(btnLabelRes) else null,
                                modifier = Modifier.size(18.dp)
                            )
                            if (!tiny) Spacer(Modifier.width(6.dp))
                            if (!tiny) Text(
                                text = stringResource(btnLabelRes),
                                maxLines = 1
                            )
                        }
                    }
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (state.item.isFolder) {
                                FolderArt(state.item.name, 36.dp, isVault = state.item.isVault)
                            } else {
                                Paper(state.item.extension, state.item.mimeType)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = state.item.name,
                                    style = t.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val cloudPdfBadge = if (state.isCloudConvertedPdf) stringResource(R.string.preview_cloud_pdf_badge) else null
                                val meta = buildList {
                                    if (!state.item.isFolder && state.item.sizeBytes > 0L) add(FileUtils.formatBytes(state.item.sizeBytes))
                                    cloudPdfBadge?.let(::add)
                                    subtitleDetail?.takeIf { it.isNotBlank() }?.let(::add)
                                }.joinToString(" · ")
                                if (meta.isNotEmpty()) {
                                    Text(
                                        text = meta,
                                        style = t.labelSmall,
                                        color = c.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (!compact) tools()
                            IconButton(onClick = onDismiss) {
                                Icon(Icons.Outlined.Close, stringResource(R.string.close))
                            }
                        }
                        if (compact) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween) { tools() }
                    }
                }
                HorizontalDivider()

                // Body
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        state.isLoading -> {
                            Column(
                                modifier = Modifier.align(Alignment.Center).padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                val progress = state.downloadProgress
                                if (progress != null) {
                                    LinearProgressIndicator(
                                        progress = { progress },
                                        modifier = Modifier.width(240.dp)
                                    )
                                    Text(
                                        text = "${stringResource(R.string.preview_loading)} ${(progress * 100).toInt()}%",
                                        style = t.bodyMedium,
                                        color = c.onSurfaceVariant
                                    )
                                } else {
                                    CircularProgressIndicator()
                                    Text(
                                        text = stringResource(R.string.preview_loading),
                                        style = t.bodyMedium,
                                        color = c.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        state.errorMessage != null -> {
                            Column(
                                modifier = Modifier.align(Alignment.Center).padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(44.dp), tint = c.error)
                                Text(
                                    text = state.errorMessage,
                                    style = t.bodyMedium,
                                    color = c.error
                                )
                                FilledTonalButton(onClick = onRetry) {
                                    Text(stringResource(R.string.retry))
                                }
                            }
                        }
                        state.kind == PreviewKind.INFO_CARD -> {
                            UniversalInfoCardBody(
                                item = state.item,
                                tracked = state.tracked,
                                canOpenInWps = state.canOpenInWps,
                                onPrimaryAction = onOpenInWps
                            )
                        }
                        state.kind == PreviewKind.VIDEO && (state.localFile != null || !state.streamUrl.isNullOrBlank()) -> {
                            VideoPreviewBody(
                                localFile = state.localFile,
                                streamUrl = state.streamUrl,
                                streamHeaders = state.streamHeaders,
                                onMetaReady = { subtitleDetail = it }
                            )
                        }
                        state.kind == PreviewKind.AUDIO && (state.localFile != null || !state.streamUrl.isNullOrBlank()) -> {
                            AudioPreviewBody(
                                fileName = state.item.name,
                                localFile = state.localFile,
                                streamUrl = state.streamUrl,
                                streamHeaders = state.streamHeaders,
                                onMetaReady = { subtitleDetail = it }
                            )
                        }
                        state.localFile != null -> {
                            when (state.kind) {
                                PreviewKind.PDF -> PdfPreviewBody(
                                    file = state.localFile,
                                    onPageInfoChanged = { subtitleDetail = it }
                                )
                                PreviewKind.OFFICE -> OfficeOoxmlPreviewBody(
                                    file = state.localFile,
                                    fileName = state.item.name,
                                    onMetaReady = { subtitleDetail = it }
                                )
                                PreviewKind.SVG -> SvgPreviewBody(
                                    file = state.localFile,
                                    onMetaReady = { subtitleDetail = it }
                                )
                                PreviewKind.IMAGE -> {
                                    if (QuickPreviewHelper.isAnimatedImage(state.item.name, state.item.mimeType) &&
                                        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P
                                    ) {
                                        AnimatedGifPreviewBody(
                                            file = state.localFile,
                                            onMetaReady = { subtitleDetail = it }
                                        )
                                    } else {
                                        ImagePreviewBody(
                                            file = state.localFile,
                                            onDimensionsLoaded = { subtitleDetail = it }
                                        )
                                    }
                                }
                                PreviewKind.TEXT -> {
                                    if (QuickPreviewHelper.isCsvOrTsv(state.item.name)) {
                                        val delimiter = if (state.item.extension.equals("tsv", ignoreCase = true)) '\t' else ','
                                        CsvPreviewBody(
                                            file = state.localFile,
                                            delimiter = delimiter,
                                            onCopyText = onCopyText,
                                            onMetaReady = { subtitleDetail = it }
                                        )
                                    } else {
                                        TextPreviewBody(
                                            file = state.localFile,
                                            onStatsLoaded = { subtitleDetail = it },
                                            onCopyAll = { text -> onCopyText(state.item.name, text) }
                                        )
                                    }
                                }
                                PreviewKind.ARCHIVE -> ArchivePreviewBody(
                                    file = state.localFile,
                                    onMetaReady = { subtitleDetail = it }
                                )
                                PreviewKind.VIDEO, PreviewKind.AUDIO, PreviewKind.INFO_CARD -> Unit
                            }
                        }
                    }

                    if (onPrevious != null) {
                        FilledTonalIconButton(
                            onClick = onPrevious,
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .padding(start = 12.dp)
                                .size(44.dp),
                            shape = CircleShape,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = c.surface.copy(alpha = 0.82f),
                                contentColor = c.onSurface
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ChevronLeft,
                                contentDescription = stringResource(R.string.preview_previous)
                            )
                        }
                    }
                    if (onNext != null) {
                        FilledTonalIconButton(
                            onClick = onNext,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = 12.dp)
                                .size(44.dp),
                            shape = CircleShape,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = c.surface.copy(alpha = 0.82f),
                                contentColor = c.onSurface
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ChevronRight,
                                contentDescription = stringResource(R.string.preview_next)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfPreviewBody(
    file: File,
    onPageInfoChanged: (String) -> Unit
) {
    val c = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var rendererHolder by remember(file.absolutePath) { mutableStateOf<PdfSession?>(null) }
    var openError by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    var zoom by remember(file.absolutePath) { mutableFloatStateOf(1f) }
    val pageCache = remember(file.absolutePath) { mutableStateMapOf<Pair<Int, Int>, ImageBitmap>() }

    DisposableEffect(file.absolutePath) {
        val job = scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                    val renderer = PdfRenderer(pfd)
                    PdfSession(pfd, renderer, Mutex())
                }
            }
            result.onSuccess { session ->
                rendererHolder = session
            }.onFailure { err ->
                openError = err.message ?: "Failed to open PDF"
            }
        }
        onDispose {
            job.cancel()
            rendererHolder?.closeQuietly()
            rendererHolder = null
            pageCache.clear()
        }
    }

    val session = rendererHolder
    val pageCount = session?.renderer?.pageCount ?: 0
    val currentPage by remember { derivedStateOf { (listState.firstVisibleItemIndex + 1).coerceIn(1, pageCount.coerceAtLeast(1)) } }
    val pageLabel = if (pageCount > 0) stringResource(R.string.preview_pdf_pages, currentPage, pageCount) else ""
    LaunchedEffect(pageLabel) {
        if (pageLabel.isNotEmpty()) onPageInfoChanged(pageLabel)
    }

    when {
        openError != null -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(openError!!, color = c.error)
            }
        }
        session == null -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        pageCount == 0 -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.preview_empty_pdf), color = c.onSurfaceVariant)
            }
        }
        else -> {
            Column(Modifier.fillMaxSize()) {
                // PDF Controls
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(c.surfaceVariant.copy(alpha = 0.55f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(
                        onClick = { scope.launch { listState.animateScrollToItem((currentPage - 2).coerceAtLeast(0)) } },
                        enabled = currentPage > 1
                    ) {
                        Icon(Icons.Outlined.ChevronLeft, stringResource(R.string.preview_prev_page))
                    }
                    Text(
                        text = pageLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium
                    )
                    IconButton(
                        onClick = { scope.launch { listState.animateScrollToItem(currentPage.coerceAtMost(pageCount - 1)) } },
                        enabled = currentPage < pageCount
                    ) {
                        Icon(Icons.Outlined.ChevronRight, stringResource(R.string.preview_next_page))
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        onClick = { zoom = (zoom - 0.25f).coerceAtLeast(0.75f) },
                        enabled = zoom > 0.75f
                    ) {
                        Icon(Icons.Outlined.ZoomOut, stringResource(R.string.preview_zoom_out))
                    }
                    TextButton(onClick = { zoom = 1f }) {
                        Text("${(zoom * 100).toInt()}%")
                    }
                    IconButton(
                        onClick = { zoom = (zoom + 0.25f).coerceAtMost(2.5f) },
                        enabled = zoom < 2.5f
                    ) {
                        Icon(Icons.Outlined.ZoomIn, stringResource(R.string.preview_zoom_in))
                    }
                }
                BoxWithConstraints(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(c.surfaceContainerLow)
                ) {
                    val baseWidthDp = (maxWidth - 32.dp).coerceIn(280.dp, 900.dp)
                    val targetWidthDp = baseWidthDp * zoom
                    val renderBucketPx = with(density) { targetWidthDp.roundToPx() }.coerceIn(480, 1800)
                    val hScroll = rememberScrollState()
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (zoom > 1.01f) Modifier.horizontalScroll(hScroll) else Modifier),
                        contentPadding = PaddingValues(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(pageCount, key = { it }) { pageIndex ->
                            val cacheKey = pageIndex to (renderBucketPx / 120)
                            val rendered = pageCache[cacheKey]
                            LaunchedEffect(cacheKey) {
                                if (pageCache[cacheKey] != null) return@LaunchedEffect
                                val bmp = renderPdfPage(session, pageIndex, renderBucketPx)
                                if (bmp != null) {
                                    // Keep at most 8 rendered pages in memory
                                    if (pageCache.size >= 8) {
                                        val farthest = pageCache.keys.maxByOrNull { kotlin.math.abs(it.first - pageIndex) }
                                        if (farthest != null) pageCache.remove(farthest)
                                    }
                                    pageCache[cacheKey] = bmp.asImageBitmap()
                                }
                            }
                            Surface(
                                modifier = Modifier.width(targetWidthDp),
                                shape = RoundedCornerShape(8.dp),
                                color = Color.White,
                                shadowElevation = 2.dp
                            ) {
                                if (rendered != null) {
                                    val aspect = rendered.width.toFloat() / rendered.height.coerceAtLeast(1).toFloat()
                                    Image(
                                        bitmap = rendered,
                                        contentDescription = stringResource(R.string.preview_pdf_pages, pageIndex + 1, pageCount),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(aspect),
                                        contentScale = ContentScale.FillWidth
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(420.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CircularProgressIndicator(Modifier.size(28.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private class PdfSession(
    private val pfd: ParcelFileDescriptor,
    val renderer: PdfRenderer,
    val mutex: Mutex
) {
    @Volatile
    var closed: Boolean = false
        private set

    fun closeQuietly() {
        closed = true
        runCatching { renderer.close() }
        runCatching { pfd.close() }
    }
}

private suspend fun renderPdfPage(session: PdfSession, index: Int, targetWidthPx: Int): Bitmap? =
    withContext(Dispatchers.IO) {
        session.mutex.withLock {
            if (session.closed) return@withLock null
            runCatching {
                session.renderer.openPage(index).use { page ->
                    val scale = targetWidthPx.toFloat() / page.width.coerceAtLeast(1).toFloat()
                    val width = targetWidthPx.coerceAtLeast(1)
                    val height = (page.height * scale).toInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bitmap)
                    canvas.drawColor(AndroidColor.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap
                }
            }.getOrNull()
        }
    }

@Composable
private fun ImagePreviewBody(
    file: File,
    onDimensionsLoaded: (String) -> Unit
) {
    val c = MaterialTheme.colorScheme
    var bitmap by remember(file.absolutePath) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(file.absolutePath) { mutableStateOf(false) }
    var scale by remember(file.absolutePath) { mutableFloatStateOf(1f) }
    var offset by remember(file.absolutePath) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(file.absolutePath) {
        val (decoded, dims) = withContext(Dispatchers.IO) {
            QuickPreviewHelper.decodeSampledBitmap(file)
        }
        if (decoded != null) {
            bitmap = decoded.asImageBitmap()
            if (dims.first > 0 && dims.second > 0) {
                onDimensionsLoaded("${dims.first} × ${dims.second} px")
            }
        } else {
            failed = true
        }
    }

    when {
        failed -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.preview_image_failed), color = c.error)
            }
        }
        bitmap == null -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        else -> {
            Column(Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(Color(0xFF111318))
                        .pointerInput(file.absolutePath) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (scale > 1.05f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                    } else {
                                        scale = 2.5f
                                    }
                                }
                            )
                        }
                        .pointerInput(file.absolutePath) {
                            detectTransformGestures { _, pan, zoomChange, _ ->
                                val nextScale = (scale * zoomChange).coerceIn(1f, 5f)
                                scale = nextScale
                                offset = if (nextScale <= 1.01f) Offset.Zero else offset + pan
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = bitmap!!,
                        contentDescription = file.name,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offset.x
                                translationY = offset.y
                            },
                        contentScale = ContentScale.Fit
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(c.surfaceVariant.copy(alpha = 0.55f))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            scale = (scale - 0.5f).coerceAtLeast(1f)
                            if (scale <= 1.01f) offset = Offset.Zero
                        },
                        enabled = scale > 1f
                    ) {
                        Icon(Icons.Outlined.ZoomOut, stringResource(R.string.preview_zoom_out))
                    }
                    TextButton(onClick = { scale = 1f; offset = Offset.Zero }) {
                        Text("${(scale * 100).toInt()}%")
                    }
                    IconButton(
                        onClick = { scale = (scale + 0.5f).coerceAtMost(5f) },
                        enabled = scale < 5f
                    ) {
                        Icon(Icons.Outlined.ZoomIn, stringResource(R.string.preview_zoom_in))
                    }
                }
            }
        }
    }
}

@Composable
private fun TextPreviewBody(
    file: File,
    onStatsLoaded: (String) -> Unit,
    onCopyAll: (String) -> Unit
) {
    val c = MaterialTheme.colorScheme
    var content by remember(file.absolutePath) { mutableStateOf<TextPreviewContent?>(null) }
    var error by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    var wrapLines by remember { mutableStateOf(true) }

    LaunchedEffect(file.absolutePath) {
        val result = withContext(Dispatchers.IO) {
            runCatching { QuickPreviewHelper.loadTextPreview(file) }
        }
        result.onSuccess { loaded ->
            content = loaded
        }.onFailure { err ->
            error = err.message ?: "Failed to read text file"
        }
    }

    val loaded = content
    val lineLabel = if (loaded != null) stringResource(R.string.preview_text_lines, loaded.lineCount) else ""
    LaunchedEffect(lineLabel) {
        if (lineLabel.isNotEmpty()) onStatsLoaded(lineLabel)
    }

    when {
        error != null -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(error!!, color = c.error)
            }
        }
        loaded == null -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        else -> {
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(c.surfaceVariant.copy(alpha = 0.55f))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (loaded.isTruncated) {
                        Text(
                            text = stringResource(
                                R.string.preview_text_truncated,
                                FileUtils.formatBytes(QuickPreviewHelper.MAX_TEXT_PREVIEW_BYTES.toLong())
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = c.primary,
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    FilterChip(
                        selected = wrapLines,
                        onClick = { wrapLines = !wrapLines },
                        label = { Text(stringResource(R.string.preview_word_wrap)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Outlined.WrapText, null, Modifier.size(16.dp)) }
                    )
                    TextButton(onClick = { onCopyAll(loaded.text) }) {
                        Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.copy))
                    }
                }
                val vScroll = rememberScrollState()
                val hScroll = rememberScrollState()
                SelectionContainer(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(c.surfaceContainerLow)
                        .verticalScroll(vScroll)
                        .then(if (!wrapLines) Modifier.horizontalScroll(hScroll) else Modifier)
                        .padding(16.dp)
                ) {
                    Text(
                        text = loaded.text.ifEmpty { stringResource(R.string.preview_empty_text) },
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            lineHeight = 20.sp
                        ),
                        softWrap = wrapLines,
                        color = if (loaded.text.isEmpty()) c.onSurfaceVariant else c.onSurface
                    )
                }
            }
        }
    }
}
