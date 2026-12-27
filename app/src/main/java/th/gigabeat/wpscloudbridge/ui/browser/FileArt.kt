package th.gigabeat.wpscloudbridge.ui.browser

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Subject
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.util.LocalThumbnailLoader
import th.gigabeat.wpscloudbridge.util.PreviewKind
import th.gigabeat.wpscloudbridge.util.QuickPreviewHelper
import th.gigabeat.wpscloudbridge.util.ThumbnailRequest

private val FolderShadowShape = RoundedCornerShape(10.dp)
private val PaperTagShape = RoundedCornerShape(3.dp)
private val ThumbShapeSmall = RoundedCornerShape(8.dp)
private val ThumbShapeLarge = RoundedCornerShape(10.dp)

@Composable
internal fun FolderArt(name: String, width: Dp, isVault: Boolean = false) {
    val symbol = if (isVault) {
        null
    } else with(Icons.Outlined) {
        when (name.lowercase()) {
            "documents", "เอกสาร" -> Description
            "pictures", "photos", "รูปภาพ" -> Photo
            "desktop", "เดสก์ท็อป" -> DesktopWindows
            "business", "projects", "work", "งาน" -> WorkOutline
            "scans", "scan" -> CropFree
            "shared", "team", "แชร์" -> People
            "music", "เพลง" -> MusicNote
            "downloads", "ดาวน์โหลด" -> FileDownload
            "videos", "วิดีโอ" -> Videocam
            "attachments" -> AttachFile
            "backup" -> CloudQueue
            else -> null
        }
    }
    Box(Modifier.width(width).aspectRatio(108f / 88), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth(.9f).fillMaxHeight(.48f).offset(y = width * .18f)
            .shadow(6.dp, FolderShadowShape, ambientColor = Color(0xFF0063B6), spotColor = Color(0xFF0063B6))
            .background(Color(0xFF45B6FF), FolderShadowShape))
        Image(painterResource(R.drawable.ic_directory), null, Modifier.fillMaxSize())
        if (symbol != null) {
            Icon(
                symbol,
                null,
                Modifier.size(width * .31f).offset(y = width * .1f),
                Color(0x990376B4)
            )
        }
        if (isVault) {
            val badgeSize = (width * .42f).coerceAtLeast(15.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = width * .04f, y = width * .04f)
                    .size(badgeSize)
                    .shadow(2.dp, CircleShape)
                    .background(Color.White, CircleShape)
                    .border(1.dp, Color(0x33014F86), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = null,
                    modifier = Modifier.size(badgeSize * .62f),
                    tint = Color(0xFF0B57D0)
                )
            }
        }
    }
}

private val PaperPagePath = Path().apply {
    moveTo(8f, 2f); lineTo(27f, 2f); lineTo(37f, 12f); lineTo(37f, 39f)
    quadraticTo(37f, 42f, 34f, 42f); lineTo(8f, 42f)
    quadraticTo(5f, 42f, 5f, 39f); lineTo(5f, 5f)
    quadraticTo(5f, 2f, 8f, 2f); close()
}

private val PaperFoldPath = Path().apply {
    moveTo(27f, 2f); lineTo(27f, 12f); lineTo(37f, 12f); close()
}

private val PaperStroke = Stroke(1f)

@Composable
internal fun Paper(ext: String, mime: String = "", factor: Float = 1f) {
    val bounds = Modifier.size(40.dp * factor, 44.dp * factor)
    val office = officeIcon(ext)
    if (office != null) {
        Image(painterResource(office.drawable), contentDescription = office.label, modifier = bounds)
        return
    }

    val googleSymbol = when (mime) {
        CloudItem.GOOGLE_DOC_MIME -> Icons.AutoMirrored.Outlined.Subject
        CloudItem.GOOGLE_SHEET_MIME -> Icons.Outlined.GridOn
        CloudItem.GOOGLE_SLIDE_MIME -> Icons.Outlined.Slideshow
        else -> null
    }
    val tag = ext.uppercase().take(4).ifBlank { "FILE" }
    val label = resolveFileTypeLabel(ext, mime, false)
    val tint = when (label) {
        "Word", "Google Docs" -> Color(0xFF1D70EE)
        "Excel", "Google Sheets" -> Color(0xFF008A5A)
        "PowerPoint", "Google Slides" -> Color(0xFFE55619)
        "PDF" -> Color(0xFFDF333D)
        else -> Color(0xFF657790)
    }
    val lineTint = tint.copy(alpha = 0.58f)
    if (googleSymbol != null) {
        Box(bounds, contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                scale(size.width / 40f, pivot = Offset.Zero) {
                    drawPath(PaperPagePath, tint)
                    drawPath(PaperFoldPath, Color.White.copy(alpha = .48f))
                }
            }
            Icon(googleSymbol, label, Modifier.offset(y = 3.dp * factor).size(22.dp * factor), Color.White)
        }
        return
    }
    Box(bounds) {
        Canvas(Modifier.fillMaxSize()) {
            scale(size.width / 40f, pivot = Offset.Zero) {
                drawPath(PaperPagePath, Color(0xFFFAFCFF))
                drawPath(PaperPagePath, Color(0xFFC8D2E0), style = PaperStroke)
                drawPath(PaperFoldPath, Color(0xFFD8E0EC))
                drawLine(lineTint, Offset(11f, 15f), Offset(28f, 15f), 1.8f)
                drawLine(lineTint, Offset(11f, 19f), Offset(28f, 19f), 1.8f)
            }
        }
        Box(Modifier.offset(1.dp * factor, 23.dp * factor).size(34.dp * factor, 16.dp * factor)
            .background(tint, PaperTagShape), contentAlignment = Alignment.Center) {
            Text(tag, color = Color.White, fontSize = (9.5f * factor).sp, lineHeight = (12 * factor).sp,
                fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
internal fun FileVisual(
    item: CloudItem,
    tracked: TrackedFileEntity?,
    accountId: String?,
    provider: CloudProviderType?,
    isLocal: Boolean,
    mode: FileViewMode
) {
    val large = mode.isGrid
    val factor = mode.iconScale
    val isImage = QuickPreviewHelper.detectKind(item.name, item.mimeType) == PreviewKind.IMAGE
    val loader = if (isImage) LocalThumbnailLoader.current else null
    val localPath = if (isLocal) item.id else tracked?.localPath
    val thumbUrl = item.thumbnailUrl
    val hasSource = !localPath.isNullOrBlank() || !thumbUrl.isNullOrBlank()

    if (!isImage || loader == null || !hasSource) {
        Paper(item.extension, item.mimeType, factor = factor)
        return
    }

    val targetPx = if (large) ThumbnailRequest.THUMB_GRID_PX else ThumbnailRequest.THUMB_LIST_PX
    val effectiveAccountId = tracked?.accountId ?: accountId
    val effectiveProvider = tracked?.provider ?: provider
    val cacheKey = "${effectiveAccountId.orEmpty()}|${item.id}|${item.modifiedTimeMillis}|$targetPx"
    var bitmap by remember(cacheKey) { mutableStateOf(loader.getMemoryCached(cacheKey)) }

    LaunchedEffect(cacheKey, localPath, thumbUrl) {
        if (bitmap == null) {
            bitmap = loader.load(
                ThumbnailRequest(
                    cacheKey = cacheKey,
                    localFilePath = localPath,
                    thumbnailUrl = thumbUrl,
                    accountId = effectiveAccountId,
                    allowBearerAuthFallback = effectiveProvider == CloudProviderType.GOOGLE_DRIVE,
                    targetPx = targetPx
                )
            )
        }
    }

    val loaded = bitmap
    if (loaded == null) {
        Paper(item.extension, item.mimeType, factor = factor)
    } else {
        val c = MaterialTheme.colorScheme
        val shape = if (large) ThumbShapeLarge else ThumbShapeSmall
        Box(
            modifier = Modifier.size((if (large) 62.dp else 40.dp) * factor, 44.dp * factor)
                .clip(shape)
                .background(c.surfaceVariant)
                .border(1.dp, c.outlineVariant.copy(alpha = 0.7f), shape)
        ) {
            Image(
                bitmap = loaded,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
    }
}
