package th.gigabeat.wpscloudbridge.ui.browser

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.media.AudioAttributes
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.webkit.WebView
import android.widget.ImageView
import android.widget.VideoView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.ui.theme.RoyalBlue
import th.gigabeat.wpscloudbridge.util.ArchivePreviewData
import th.gigabeat.wpscloudbridge.util.CsvPreviewData
import th.gigabeat.wpscloudbridge.util.FileUtils
import th.gigabeat.wpscloudbridge.util.OfficeDocumentParser
import th.gigabeat.wpscloudbridge.util.OfficePreviewDocument
import th.gigabeat.wpscloudbridge.util.QuickPreviewHelper
import th.gigabeat.wpscloudbridge.util.SheetData
import th.gigabeat.wpscloudbridge.util.SlideData
import th.gigabeat.wpscloudbridge.util.WordBlock
import java.io.File

@Composable
internal fun OfficeOoxmlPreviewBody(
    file: File,
    fileName: String,
    onMetaReady: (String) -> Unit
) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    var parsed by remember(file.absolutePath) { mutableStateOf<OfficePreviewDocument?>(null) }
    var loading by remember(file.absolutePath) { mutableStateOf(true) }
    var error by remember(file.absolutePath) { mutableStateOf(false) }
    val offlineLabel = stringResource(R.string.preview_offline_office_badge)

    LaunchedEffect(file.absolutePath) {
        loading = true
        error = false
        val doc = withContext(Dispatchers.IO) {
            runCatching { OfficeDocumentParser.parse(file, fileName) }.getOrNull()
        }
        parsed = doc
        error = doc == null
        loading = false
        when (doc) {
            is OfficePreviewDocument.Word -> onMetaReady(offlineLabel)
            is OfficePreviewDocument.Spreadsheet -> onMetaReady("$offlineLabel · ${doc.sheets.size} sheet(s)")
            is OfficePreviewDocument.Presentation -> onMetaReady("$offlineLabel · ${doc.slides.size} slide(s)")
            null -> Unit
        }
    }

    when {
        loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        error || parsed == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.preview_office_parse_failed), color = c.onSurfaceVariant)
        }
        else -> when (val doc = parsed!!) {
            is OfficePreviewDocument.Word -> WordDocumentViewer(doc)
            is OfficePreviewDocument.Spreadsheet -> SpreadsheetViewer(doc)
            is OfficePreviewDocument.Presentation -> PresentationViewer(doc)
        }
    }
}

@Composable
private fun WordDocumentViewer(doc: OfficePreviewDocument.Word) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    if (doc.blocks.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.preview_office_empty), color = c.onSurfaceVariant)
        }
        return
    }
    Box(
        modifier = Modifier.fillMaxSize().background(c.surfaceVariant.copy(alpha = 0.35f)),
        contentAlignment = Alignment.TopCenter
    ) {
        SelectionContainer {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 840.dp)
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = c.surface,
                        border = BorderStroke(1.dp, c.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            doc.blocks.forEach { block ->
                                when (block) {
                                    is WordBlock.Paragraph -> {
                                        val style = when (block.headingLevel) {
                                            1 -> t.headlineSmall.copy(fontWeight = FontWeight.Bold)
                                            2 -> t.titleLarge.copy(fontWeight = FontWeight.SemiBold)
                                            3 -> t.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                            else -> t.bodyMedium.copy(lineHeight = 22.sp)
                                        }
                                        val prefix = if (block.isBullet) "•  " else ""
                                        Text(
                                            text = prefix + block.text,
                                            style = style,
                                            color = if (block.headingLevel > 0) c.onSurface else c.onSurface.copy(alpha = 0.9f),
                                            modifier = Modifier.padding(
                                                start = if (block.isBullet) 12.dp else 0.dp,
                                                top = if (block.headingLevel > 0) 6.dp else 0.dp
                                            )
                                        )
                                    }
                                    is WordBlock.Table -> {
                                        SimpleDataTable(rows = block.rows, showExcelHeaders = false)
                                    }
                                }
                            }
                        }
                    }
                }
                if (doc.isTruncated) {
                    item {
                        Text(
                            text = stringResource(R.string.preview_office_truncated),
                            style = t.labelSmall,
                            color = c.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpreadsheetViewer(doc: OfficePreviewDocument.Spreadsheet) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    if (doc.sheets.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.preview_office_empty), color = c.onSurfaceVariant)
        }
        return
    }
    var selectedSheet by remember(doc) { mutableIntStateOf(0) }
    val sheet = doc.sheets.getOrElse(selectedSheet) { doc.sheets.first() }

    Column(Modifier.fillMaxSize()) {
        if (doc.sheets.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(c.surfaceVariant.copy(alpha = 0.45f))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                doc.sheets.forEachIndexed { idx, s ->
                    FilterChip(
                        selected = idx == selectedSheet,
                        onClick = { selectedSheet = idx },
                        label = { Text(s.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }
            }
            HorizontalDivider()
        }
        if (sheet.rows.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.preview_office_empty), color = c.onSurfaceVariant)
            }
        } else {
            val hScroll = rememberScrollState()
            SelectionContainer {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(12.dp)
                ) {
                    item(key = "header_${selectedSheet}") {
                        Row(Modifier.horizontalScroll(hScroll)) {
                            Box(
                                modifier = Modifier
                                    .width(46.dp)
                                    .height(34.dp)
                                    .background(c.surfaceVariant)
                                    .border(0.5.dp, c.outlineVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("#", style = t.labelSmall, color = c.onSurfaceVariant)
                            }
                            for (col in 0 until sheet.maxColumns) {
                                Box(
                                    modifier = Modifier
                                        .width(128.dp)
                                        .height(34.dp)
                                        .background(c.surfaceVariant)
                                        .border(0.5.dp, c.outlineVariant)
                                        .padding(horizontal = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = OfficeDocumentParser.columnLabel(col),
                                        style = t.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = c.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    itemsIndexed(sheet.rows, key = { idx, _ -> "r_${selectedSheet}_$idx" }) { rowIdx, row ->
                        Row(Modifier.horizontalScroll(hScroll)) {
                            Box(
                                modifier = Modifier
                                    .width(46.dp)
                                    .heightIn(min = 34.dp)
                                    .background(c.surfaceVariant.copy(alpha = 0.55f))
                                    .border(0.5.dp, c.outlineVariant)
                                    .padding(horizontal = 4.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("${rowIdx + 1}", style = t.labelSmall, color = c.onSurfaceVariant)
                            }
                            for (col in 0 until sheet.maxColumns) {
                                val cellText = row.getOrNull(col).orEmpty()
                                Box(
                                    modifier = Modifier
                                        .width(128.dp)
                                        .heightIn(min = 34.dp)
                                        .background(if (rowIdx == 0) c.primaryContainer.copy(alpha = 0.22f) else c.surface)
                                        .border(0.5.dp, c.outlineVariant)
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    Text(
                                        text = cellText,
                                        style = t.bodySmall,
                                        fontWeight = if (rowIdx == 0) FontWeight.SemiBold else FontWeight.Normal,
                                        color = c.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    if (sheet.isTruncated) {
                        item {
                            Text(
                                text = stringResource(R.string.preview_office_truncated),
                                style = t.labelSmall,
                                color = c.onSurfaceVariant,
                                modifier = Modifier.padding(top = 10.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PresentationViewer(doc: OfficePreviewDocument.Presentation) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    if (doc.slides.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.preview_office_empty), color = c.onSurfaceVariant)
        }
        return
    }
    Box(
        modifier = Modifier.fillMaxSize().background(c.surfaceVariant.copy(alpha = 0.35f)),
        contentAlignment = Alignment.TopCenter
    ) {
        SelectionContainer {
            LazyColumn(
                modifier = Modifier.widthIn(max = 860.dp).fillMaxSize(),
                contentPadding = PaddingValues(18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(doc.slides, key = { it.number }) { slide ->
                    SlideCard(slide)
                }
                if (doc.isTruncated) {
                    item {
                        Text(
                            text = stringResource(R.string.preview_office_truncated),
                            style = t.labelSmall,
                            color = c.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SlideCard(slide: SlideData) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = c.surface,
        border = BorderStroke(1.dp, c.outlineVariant),
        tonalElevation = 1.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = c.primaryContainer
            ) {
                Text(
                    text = stringResource(R.string.preview_slide_number, slide.number),
                    style = t.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = c.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
            if (!slide.title.isNullOrBlank()) {
                Text(
                    text = slide.title,
                    style = t.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = c.onSurface
                )
            }
            if (slide.paragraphs.isEmpty() && slide.tables.isEmpty() && slide.title.isNullOrBlank()) {
                Text(
                    text = stringResource(R.string.preview_slide_no_text),
                    style = t.bodySmall,
                    color = c.onSurfaceVariant
                )
            }
            slide.paragraphs.forEach { line ->
                Text(
                    text = "•  $line",
                    style = t.bodyMedium,
                    color = c.onSurface.copy(alpha = 0.9f),
                    modifier = Modifier.padding(start = 6.dp)
                )
            }
            slide.tables.forEach { rows ->
                SimpleDataTable(rows = rows, showExcelHeaders = false)
            }
        }
    }
}

@Composable
private fun SimpleDataTable(rows: List<List<String>>, showExcelHeaders: Boolean) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val maxCols = rows.maxOfOrNull { it.size } ?: return
    val hScroll = rememberScrollState()
    Column(Modifier.horizontalScroll(hScroll)) {
        if (showExcelHeaders) {
            Row {
                for (col in 0 until maxCols) {
                    Box(
                        modifier = Modifier
                            .width(124.dp)
                            .background(c.surfaceVariant)
                            .border(0.5.dp, c.outlineVariant)
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Text(OfficeDocumentParser.columnLabel(col), style = t.labelSmall, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        rows.forEachIndexed { rIdx, row ->
            Row {
                for (col in 0 until maxCols) {
                    Box(
                        modifier = Modifier
                            .width(136.dp)
                            .heightIn(min = 34.dp)
                            .background(if (rIdx == 0) c.surfaceVariant.copy(alpha = 0.6f) else c.surface)
                            .border(0.5.dp, c.outlineVariant)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = row.getOrNull(col).orEmpty(),
                            style = t.bodySmall,
                            fontWeight = if (rIdx == 0) FontWeight.SemiBold else FontWeight.Normal,
                            color = c.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun VideoPreviewBody(
    localFile: File?,
    streamUrl: String?,
    streamHeaders: Map<String, String>,
    onMetaReady: (String) -> Unit
) {
    val c = MaterialTheme.colorScheme
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }
    var mediaPlayerRef by remember { mutableStateOf<MediaPlayer?>(null) }
    var isPrepared by remember(localFile?.absolutePath, streamUrl) { mutableStateOf(false) }
    var isPlaying by remember(localFile?.absolutePath, streamUrl) { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(false) }
    var durationMs by remember(localFile?.absolutePath, streamUrl) { mutableIntStateOf(0) }
    var positionMs by remember(localFile?.absolutePath, streamUrl) { mutableIntStateOf(0) }
    var errorMsg by remember(localFile?.absolutePath, streamUrl) { mutableStateOf<String?>(null) }

    LaunchedEffect(isPrepared, isPlaying) {
        while (isPrepared && isPlaying) {
            val vv = videoViewRef
            if (vv != null) {
                positionMs = runCatching { vv.currentPosition }.getOrDefault(positionMs)
            }
            delay(250L)
        }
    }

    DisposableEffect(localFile?.absolutePath, streamUrl) {
        onDispose {
            runCatching { videoViewRef?.stopPlayback() }
            mediaPlayerRef = null
            videoViewRef = null
        }
    }

    Box(
        modifier = Modifier.fillMaxSize().background(Color(0xFF0A0C10)),
        contentAlignment = Alignment.Center
    ) {
        if (errorMsg != null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(24.dp)
            ) {
                Icon(Icons.Outlined.ErrorOutline, null, tint = c.error, modifier = Modifier.size(44.dp))
                Text(errorMsg!!, color = Color.White, textAlign = TextAlign.Center)
            }
        } else {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    VideoView(ctx).apply {
                        setOnPreparedListener { mp ->
                            mediaPlayerRef = mp
                            durationMs = mp.duration.coerceAtLeast(0)
                            isPrepared = true
                            val vol = if (isMuted) 0f else 1f
                            mp.setVolume(vol, vol)
                            val w = mp.videoWidth
                            val h = mp.videoHeight
                            val dur = QuickPreviewHelper.formatDurationMs(durationMs.toLong())
                            onMetaReady(if (w > 0 && h > 0) "${w} × ${h} · $dur" else dur)
                            start()
                            isPlaying = true
                        }
                        setOnCompletionListener {
                            isPlaying = false
                            positionMs = durationMs
                        }
                        setOnErrorListener { _, _, _ ->
                            errorMsg = ctx.getString(R.string.preview_media_failed)
                            isPrepared = false
                            isPlaying = false
                            true
                        }
                        when {
                            localFile != null -> setVideoPath(localFile.absolutePath)
                            !streamUrl.isNullOrBlank() -> {
                                if (streamHeaders.isNotEmpty()) {
                                    setVideoURI(Uri.parse(streamUrl), streamHeaders)
                                } else {
                                    setVideoURI(Uri.parse(streamUrl))
                                }
                            }
                        }
                        videoViewRef = this
                    }
                }
            )
            if (!isPrepared) {
                CircularProgressIndicator(color = Color.White)
            }
            // Bottom control bar
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(14.dp),
                shape = RoundedCornerShape(16.dp),
                color = Color.Black.copy(alpha = 0.72f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
            ) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                    if (durationMs > 0) {
                        Slider(
                            value = positionMs.toFloat().coerceIn(0f, durationMs.toFloat()),
                            onValueChange = { pos ->
                                positionMs = pos.toInt()
                                runCatching { videoViewRef?.seekTo(positionMs) }
                            },
                            valueRange = 0f..durationMs.toFloat(),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IconButton(onClick = {
                            val next = (positionMs - 10_000).coerceAtLeast(0)
                            positionMs = next
                            runCatching { videoViewRef?.seekTo(next) }
                        }) {
                            Icon(Icons.Outlined.Replay10, null, tint = Color.White)
                        }
                        IconButton(onClick = {
                            val vv = videoViewRef ?: return@IconButton
                            if (isPlaying) {
                                runCatching { vv.pause() }
                                isPlaying = false
                            } else {
                                runCatching { vv.start() }
                                isPlaying = true
                            }
                        }) {
                            Icon(
                                if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                null,
                                tint = Color.White,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                        IconButton(onClick = {
                            val next = (positionMs + 10_000).coerceAtMost(durationMs)
                            positionMs = next
                            runCatching { videoViewRef?.seekTo(next) }
                        }) {
                            Icon(Icons.Outlined.Forward10, null, tint = Color.White)
                        }
                        Text(
                            text = "${QuickPreviewHelper.formatDurationMs(positionMs.toLong())} / ${QuickPreviewHelper.formatDurationMs(durationMs.toLong())}",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.9f),
                            modifier = Modifier.weight(1f).padding(start = 6.dp)
                        )
                        IconButton(onClick = {
                            isMuted = !isMuted
                            val vol = if (isMuted) 0f else 1f
                            runCatching { mediaPlayerRef?.setVolume(vol, vol) }
                        }) {
                            Icon(
                                if (isMuted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
                                null,
                                tint = Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AudioPreviewBody(
    fileName: String,
    localFile: File?,
    streamUrl: String?,
    streamHeaders: Map<String, String>,
    onMetaReady: (String) -> Unit
) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    var player by remember(localFile?.absolutePath, streamUrl) { mutableStateOf<MediaPlayer?>(null) }
    var isPrepared by remember(localFile?.absolutePath, streamUrl) { mutableStateOf(false) }
    var isPlaying by remember(localFile?.absolutePath, streamUrl) { mutableStateOf(false) }
    var durationMs by remember(localFile?.absolutePath, streamUrl) { mutableIntStateOf(0) }
    var positionMs by remember(localFile?.absolutePath, streamUrl) { mutableIntStateOf(0) }
    var errorMsg by remember(localFile?.absolutePath, streamUrl) { mutableStateOf<String?>(null) }

    var artwork by remember(localFile?.absolutePath) { mutableStateOf<Bitmap?>(null) }
    var trackTitle by remember(localFile?.absolutePath, fileName) { mutableStateOf(fileName.substringBeforeLast('.')) }
    var trackArtist by remember(localFile?.absolutePath) { mutableStateOf<String?>(null) }

    LaunchedEffect(localFile?.absolutePath) {
        if (localFile != null) {
            withContext(Dispatchers.IO) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(localFile.absolutePath)
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                        ?.takeIf { it.isNotBlank() }?.let { trackTitle = it }
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                        ?.takeIf { it.isNotBlank() }?.let { trackArtist = it }
                    val artBytes = retriever.embeddedPicture
                    if (artBytes != null && artBytes.isNotEmpty()) {
                        artwork = BitmapFactory.decodeByteArray(artBytes, 0, artBytes.size)
                    }
                } catch (_: Throwable) {
                } finally {
                    runCatching { retriever.release() }
                }
            }
        }
    }

    DisposableEffect(localFile?.absolutePath, streamUrl) {
        val mp = MediaPlayer()
        player = mp
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            mp.setOnPreparedListener { ready ->
                durationMs = ready.duration.coerceAtLeast(0)
                isPrepared = true
                onMetaReady(QuickPreviewHelper.formatDurationMs(durationMs.toLong()))
                ready.start()
                isPlaying = true
            }
            mp.setOnCompletionListener {
                isPlaying = false
                positionMs = durationMs
            }
            mp.setOnErrorListener { _, _, _ ->
                errorMsg = context.getString(R.string.preview_media_failed)
                isPrepared = false
                isPlaying = false
                true
            }
            when {
                localFile != null -> mp.setDataSource(localFile.absolutePath)
                !streamUrl.isNullOrBlank() -> mp.setDataSource(context, Uri.parse(streamUrl), streamHeaders)
            }
            mp.prepareAsync()
        } catch (_: Throwable) {
            errorMsg = context.getString(R.string.preview_media_failed)
        }
        onDispose {
            runCatching { mp.stop() }
            runCatching { mp.release() }
            player = null
        }
    }

    LaunchedEffect(isPrepared, isPlaying) {
        while (isPrepared && isPlaying) {
            player?.let { mp ->
                positionMs = runCatching { mp.currentPosition }.getOrDefault(positionMs)
            }
            delay(250L)
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (errorMsg != null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(24.dp)
            ) {
                Icon(Icons.Outlined.ErrorOutline, null, tint = c.error, modifier = Modifier.size(44.dp))
                Text(errorMsg!!, color = c.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        } else {
            Surface(
                modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(24.dp),
                shape = RoundedCornerShape(22.dp),
                color = c.surfaceVariant.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, c.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    val bmp = artwork
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(176.dp).clip(RoundedCornerShape(18.dp))
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(156.dp)
                                .clip(RoundedCornerShape(22.dp))
                                .background(Brush.linearGradient(listOf(RoyalBlue, Color(0xFF56BEFF)))),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Outlined.MusicNote, null, tint = Color.White, modifier = Modifier.size(72.dp))
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = trackTitle,
                            style = t.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                        if (!trackArtist.isNullOrBlank()) {
                            Text(
                                text = trackArtist!!,
                                style = t.bodySmall,
                                color = c.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (!isPrepared) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    } else {
                        Column(Modifier.fillMaxWidth()) {
                            if (durationMs > 0) {
                                Slider(
                                    value = positionMs.toFloat().coerceIn(0f, durationMs.toFloat()),
                                    onValueChange = { pos ->
                                        positionMs = pos.toInt()
                                        runCatching { player?.seekTo(positionMs) }
                                    },
                                    valueRange = 0f..durationMs.toFloat(),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(QuickPreviewHelper.formatDurationMs(positionMs.toLong()), style = t.labelSmall, color = c.onSurfaceVariant)
                                Text(QuickPreviewHelper.formatDurationMs(durationMs.toLong()), style = t.labelSmall, color = c.onSurfaceVariant)
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            IconButton(onClick = {
                                val next = (positionMs - 10_000).coerceAtLeast(0)
                                positionMs = next
                                runCatching { player?.seekTo(next) }
                            }) {
                                Icon(Icons.Outlined.Replay10, null, modifier = Modifier.size(28.dp))
                            }
                            FilledIconButton(
                                onClick = {
                                    val mp = player ?: return@FilledIconButton
                                    if (isPlaying) {
                                        runCatching { mp.pause() }
                                        isPlaying = false
                                    } else {
                                        runCatching { mp.start() }
                                        isPlaying = true
                                    }
                                },
                                modifier = Modifier.size(56.dp),
                                colors = IconButtonDefaults.filledIconButtonColors(containerColor = RoyalBlue, contentColor = Color.White)
                            ) {
                                Icon(
                                    if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                    null,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                            IconButton(onClick = {
                                val next = (positionMs + 10_000).coerceAtMost(durationMs)
                                positionMs = next
                                runCatching { player?.seekTo(next) }
                            }) {
                                Icon(Icons.Outlined.Forward10, null, modifier = Modifier.size(28.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SvgPreviewBody(
    file: File,
    onMetaReady: (String) -> Unit
) {
    val c = MaterialTheme.colorScheme
    var svgHtml by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    var failed by remember(file.absolutePath) { mutableStateOf(false) }

    LaunchedEffect(file.absolutePath) {
        failed = false
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val maxBytes = 1024 * 1024
                if (file.length() > maxBytes) return@runCatching null
                val raw = file.readText(Charsets.UTF_8)
                """
                    <!DOCTYPE html>
                    <html><head><meta name="viewport" content="width=device-width,initial-scale=1"/>
                    <style>
                      html,body{margin:0;padding:16px;width:100%;height:100%;box-sizing:border-box;
                        display:flex;align-items:center;justify-content:center;background:transparent;}
                      svg{max-width:100%;max-height:100%;width:auto;height:auto;}
                    </style></head><body>$raw</body></html>
                """.trimIndent()
            }.getOrNull()
        }
        svgHtml = loaded
        failed = loaded == null
        if (loaded != null) onMetaReady("SVG")
    }

    when {
        failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.preview_image_failed), color = c.onSurfaceVariant)
        }
        svgHtml == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        else -> AndroidView(
            modifier = Modifier.fillMaxSize().background(c.surfaceVariant.copy(alpha = 0.25f)),
            factory = { ctx ->
                WebView(ctx).apply {
                    setBackgroundColor(AndroidColor.TRANSPARENT)
                    settings.javaScriptEnabled = false
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    loadDataWithBaseURL(null, svgHtml!!, "text/html", "UTF-8", null)
                }
            }
        )
    }
}

@Composable
internal fun AnimatedGifPreviewBody(
    file: File,
    onMetaReady: (String) -> Unit
) {
    val c = MaterialTheme.colorScheme
    var drawable by remember(file.absolutePath) { mutableStateOf<android.graphics.drawable.Drawable?>(null) }
    var failed by remember(file.absolutePath) { mutableStateOf(false) }

    LaunchedEffect(file.absolutePath) {
        failed = false
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val src = ImageDecoder.createSource(file)
                    ImageDecoder.decodeDrawable(src)
                } else null
            }.getOrNull()
        }
        drawable = loaded
        failed = loaded == null
        if (loaded != null) {
            val w = loaded.intrinsicWidth
            val h = loaded.intrinsicHeight
            onMetaReady(if (w > 0 && h > 0) "${w} × ${h} · GIF" else "GIF")
        }
    }

    DisposableEffect(drawable) {
        onDispose {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                (drawable as? AnimatedImageDrawable)?.stop()
            }
        }
    }

    when {
        failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.preview_image_failed), color = c.onSurfaceVariant)
        }
        drawable == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        else -> Box(
            modifier = Modifier.fillMaxSize().background(c.surfaceVariant.copy(alpha = 0.35f)),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                factory = { ctx ->
                    ImageView(ctx).apply {
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        setImageDrawable(drawable)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            (drawable as? AnimatedImageDrawable)?.start()
                        }
                    }
                }
            )
        }
    }
}

@Composable
internal fun CsvPreviewBody(
    file: File,
    delimiter: Char,
    onCopyText: (String, String) -> Unit,
    onMetaReady: (String) -> Unit
) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    var rawText by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    var csvData by remember(file.absolutePath) { mutableStateOf<CsvPreviewData?>(null) }
    var showRaw by remember(file.absolutePath) { mutableStateOf(false) }

    LaunchedEffect(file.absolutePath) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val content = QuickPreviewHelper.loadTextPreview(file)
                val parsed = QuickPreviewHelper.parseCsvPreview(content.text, delimiter = delimiter)
                content.text to parsed
            }.getOrNull()
        }
        rawText = loaded?.first
        csvData = loaded?.second
        loaded?.second?.let { onMetaReady("${it.rows.size} rows · ${it.maxColumns} cols") }
    }

    val data = csvData
    if (data == null || rawText == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(c.surfaceVariant.copy(alpha = 0.5f))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = !showRaw,
                onClick = { showRaw = false },
                label = { Text(stringResource(R.string.preview_table_view)) }
            )
            FilterChip(
                selected = showRaw,
                onClick = { showRaw = true },
                label = { Text(stringResource(R.string.preview_raw_view)) }
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { onCopyText(file.name, rawText!!) }) {
                Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.copy))
            }
        }
        HorizontalDivider()
        if (showRaw) {
            SelectionContainer {
                Text(
                    text = rawText!!,
                    style = t.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                        .padding(14.dp)
                )
            }
        } else {
            val hScroll = rememberScrollState()
            SelectionContainer {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(12.dp)
                ) {
                    itemsIndexed(data.rows) { rowIdx, row ->
                        Row(Modifier.horizontalScroll(hScroll)) {
                            Box(
                                modifier = Modifier
                                    .width(44.dp)
                                    .heightIn(min = 34.dp)
                                    .background(c.surfaceVariant.copy(alpha = 0.55f))
                                    .border(0.5.dp, c.outlineVariant)
                                    .padding(4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("${rowIdx + 1}", style = t.labelSmall, color = c.onSurfaceVariant)
                            }
                            for (col in 0 until data.maxColumns) {
                                Box(
                                    modifier = Modifier
                                        .width(136.dp)
                                        .heightIn(min = 34.dp)
                                        .background(if (rowIdx == 0) c.primaryContainer.copy(alpha = 0.25f) else c.surface)
                                        .border(0.5.dp, c.outlineVariant)
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    Text(
                                        text = row.getOrNull(col).orEmpty(),
                                        style = t.bodySmall,
                                        fontWeight = if (rowIdx == 0) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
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

@Composable
internal fun ArchivePreviewBody(
    file: File,
    onMetaReady: (String) -> Unit
) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    var data by remember(file.absolutePath) { mutableStateOf<ArchivePreviewData?>(null) }
    var loading by remember(file.absolutePath) { mutableStateOf(true) }
    var failed by remember(file.absolutePath) { mutableStateOf(false) }

    LaunchedEffect(file.absolutePath) {
        loading = true
        failed = false
        val parsed = withContext(Dispatchers.IO) {
            runCatching { QuickPreviewHelper.loadArchivePreview(file) }.getOrNull()
        }
        data = parsed
        failed = parsed == null
        loading = false
        if (parsed != null) {
            onMetaReady("${parsed.totalEntries} item(s) · ${FileUtils.formatBytes(parsed.totalUncompressedBytes)}")
        }
    }

    when {
        loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        failed || data == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.preview_archive_failed), color = c.onSurfaceVariant)
        }
        else -> {
            val archive = data!!
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(archive.entries, key = { it.path }) { entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (entry.isDirectory) Icons.Outlined.Folder else Icons.AutoMirrored.Outlined.InsertDriveFile,
                            contentDescription = null,
                            tint = if (entry.isDirectory) c.primary else c.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = entry.path,
                            style = t.bodyMedium,
                            color = c.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (!entry.isDirectory) {
                            Text(
                                text = FileUtils.formatBytes(entry.sizeBytes),
                                style = t.labelSmall,
                                color = c.onSurfaceVariant
                            )
                        }
                    }
                    HorizontalDivider(color = c.outlineVariant.copy(alpha = 0.45f))
                }
                if (archive.isTruncated) {
                    item {
                        Text(
                            text = stringResource(R.string.preview_archive_truncated, archive.entries.size, archive.totalEntries),
                            style = t.labelSmall,
                            color = c.onSurfaceVariant,
                            modifier = Modifier.padding(top = 10.dp, start = 10.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun UniversalInfoCardBody(
    item: CloudItem,
    tracked: TrackedFileEntity?,
    canOpenInWps: Boolean,
    onPrimaryAction: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Surface(
            modifier = Modifier.widthIn(max = 500.dp).fillMaxWidth().padding(24.dp),
            shape = RoundedCornerShape(22.dp),
            color = c.surfaceVariant.copy(alpha = 0.45f),
            border = BorderStroke(1.dp, c.outlineVariant)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (item.isFolder) {
                    FolderArt(item.name, 88.dp, isVault = item.isVault)
                } else {
                    Paper(item.extension, item.mimeType, factor = 1.65f)
                }
                Text(
                    text = item.name,
                    style = t.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    InfoPairRow(
                        label = stringResource(R.string.sort_type),
                        value = when {
                            item.isFolder -> stringResource(R.string.folder)
                            item.extension.isNotBlank() -> item.extension.uppercase()
                            item.mimeType.isNotBlank() -> item.mimeType
                            else -> stringResource(R.string.file)
                        }
                    )
                    if (!item.isFolder && item.sizeBytes > 0L) {
                        InfoPairRow(stringResource(R.string.sort_size), FileUtils.formatBytes(item.sizeBytes))
                    }
                    if (item.modifiedTimeMillis > 0L) {
                        InfoPairRow(stringResource(R.string.sort_modified), formatTimestamp(item.modifiedTimeMillis))
                    }
                    val location = tracked?.remotePathDisplay?.takeIf { it.isNotBlank() } ?: item.pathDisplay
                    if (location.isNotBlank()) {
                        InfoPairRow(stringResource(R.string.prop_location), location)
                    }
                }
                Text(
                    text = stringResource(
                        if (item.isFolder) R.string.preview_folder_hint else R.string.preview_info_only_hint
                    ),
                    style = t.bodySmall,
                    color = c.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = onPrimaryAction,
                    colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = when {
                            item.isFolder -> Icons.Outlined.FolderOpen
                            canOpenInWps -> Icons.AutoMirrored.Outlined.OpenInNew
                            else -> Icons.Outlined.Apps
                        },
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(
                            when {
                                item.isFolder -> R.string.preview_open_folder
                                canOpenInWps -> R.string.open_wps
                                else -> R.string.open_with
                            }
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoPairRow(label: String, value: String) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = t.labelMedium,
            color = c.onSurfaceVariant,
            modifier = Modifier.width(88.dp)
        )
        Text(
            text = value,
            style = t.bodySmall,
            color = c.onSurface,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
