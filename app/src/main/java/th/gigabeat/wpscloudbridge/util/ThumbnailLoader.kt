package th.gigabeat.wpscloudbridge.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.util.LruCache
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

data class ThumbnailRequest(
    val cacheKey: String,
    val localFilePath: String? = null,
    val thumbnailUrl: String? = null,
    val accountId: String? = null,
    val allowBearerAuthFallback: Boolean = false,
    val targetPx: Int = THUMB_LIST_PX
) {
    companion object {
        const val THUMB_LIST_PX = 96
        const val THUMB_GRID_PX = 256
    }
}

val LocalThumbnailLoader = staticCompositionLocalOf<ThumbnailLoader?> { null }

class ThumbnailLoader(
    context: Context,
    private val httpClient: OkHttpClient,
    private val accessTokenProvider: suspend (String) -> String
) {
    private val diskDir = File(context.cacheDir, "thumbnails").apply { mkdirs() }
    private val loadSemaphore = Semaphore(MAX_CONCURRENT_LOADS)
    private val writesSincePrune = AtomicInteger(0)

    private val memoryCache: LruCache<String, ImageBitmap> = run {
        val maxKb = ((Runtime.getRuntime().maxMemory() / 1024L) / 10L)
            .toInt()
            .coerceIn(4 * 1024, 24 * 1024)
        object : LruCache<String, ImageBitmap>(maxKb) {
            override fun sizeOf(key: String, value: ImageBitmap): Int {
                val bytes = value.width.toLong() * value.height.toLong() * 4L
                return (bytes / 1024L).toInt().coerceAtLeast(1)
            }
        }
    }

    fun getMemoryCached(cacheKey: String): ImageBitmap? = memoryCache.get(cacheKey)

    suspend fun load(request: ThumbnailRequest): ImageBitmap? {
        memoryCache.get(request.cacheKey)?.let { return it }

        return withContext(Dispatchers.IO) {
            memoryCache.get(request.cacheKey)?.let { return@withContext it }

            val diskFile = diskCacheFile(request.cacheKey)
            if (diskFile.exists() && diskFile.length() > 0L) {
                val decoded = decodeFileToBitmap(diskFile, request.targetPx)
                if (decoded != null) {
                    val img = decoded.asImageBitmap()
                    memoryCache.put(request.cacheKey, img)
                    return@withContext img
                }
            }

            loadSemaphore.withPermit {
                memoryCache.get(request.cacheKey)?.let { return@withPermit it }

                val bitmap = loadFromSource(request) ?: return@withPermit null
                persistToDisk(diskFile, bitmap)
                val img = bitmap.asImageBitmap()
                memoryCache.put(request.cacheKey, img)
                img
            }
        }
    }

    private suspend fun loadFromSource(request: ThumbnailRequest): Bitmap? {
        // 1. Prefer local file on disk (Local Storage or locally cached cloud file)
        val localPath = request.localFilePath
        if (!localPath.isNullOrBlank()) {
            val file = File(localPath)
            if (file.exists() && file.isFile && file.length() > 0L) {
                decodeFileToBitmap(file, request.targetPx)?.let { return it }
            }
        }

        // 2. Fetch cloud thumbnail URL if available
        val url = request.thumbnailUrl?.takeIf { it.isNotBlank() } ?: return null
        val bytes = fetchBytes(url, bearerToken = null)
            ?: if (request.allowBearerAuthFallback && !request.accountId.isNullOrBlank()) {
                val token = runCatching { accessTokenProvider(request.accountId) }.getOrNull()
                if (!token.isNullOrBlank()) fetchBytes(url, bearerToken = token) else null
            } else null

        if (bytes == null || bytes.isEmpty()) return null
        return decodeBytesToBitmap(bytes, request.targetPx)
    }

    private fun fetchBytes(url: String, bearerToken: String?): ByteArray? = runCatching {
        val reqBuilder = Request.Builder().url(url).get()
        if (!bearerToken.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer $bearerToken")
        }
        httpClient.newCall(reqBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) return@runCatching null
            val body = response.body ?: return@runCatching null
            val contentLength = body.contentLength()
            if (contentLength > MAX_REMOTE_THUMB_BYTES) return@runCatching null
            body.bytes()
        }
    }.getOrNull()

    private fun decodeFileToBitmap(file: File, targetPx: Int): Bitmap? {
        val fromDecoder = runCatching {
            val source = ImageDecoder.createSource(file)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val (w, h) = computeTargetDimensions(info.size.width, info.size.height, targetPx)
                decoder.setTargetSize(w, h)
            }
        }.getOrNull()
        if (fromDecoder != null) return fromDecoder

        return runCatching {
            val (bmp, _) = QuickPreviewHelper.decodeSampledBitmap(file, maxDimensionPx = targetPx)
            bmp
        }.getOrNull()
    }

    private fun decodeBytesToBitmap(bytes: ByteArray, targetPx: Int): Bitmap? {
        val fromDecoder = runCatching {
            val source = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val (w, h) = computeTargetDimensions(info.size.width, info.size.height, targetPx)
                decoder.setTargetSize(w, h)
            }
        }.getOrNull()
        if (fromDecoder != null) return fromDecoder

        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val origW = bounds.outWidth
            val origH = bounds.outHeight
            if (origW <= 0 || origH <= 0) return@runCatching null
            var sample = 1
            val maxSide = maxOf(origW, origH)
            while (maxSide / sample > targetPx) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        }.getOrNull()
    }

    private fun persistToDisk(dest: File, bitmap: Bitmap) {
        runCatching {
            if (!diskDir.exists()) diskDir.mkdirs()
            val tmp = File(diskDir, "${dest.name}.tmp")
            FileOutputStream(tmp).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
            }
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
            if (writesSincePrune.incrementAndGet() >= PRUNE_INTERVAL_WRITES) {
                writesSincePrune.set(0)
                pruneDiskCacheIfNeeded()
            }
        }
    }

    private fun pruneDiskCacheIfNeeded() {
        val files = diskDir.listFiles()?.filter { it.isFile } ?: return
        var totalBytes = files.sumOf { it.length() }
        if (totalBytes <= MAX_DISK_CACHE_BYTES) return
        val sortedOldestFirst = files.sortedBy { it.lastModified() }
        for (file in sortedOldestFirst) {
            if (totalBytes <= TARGET_DISK_CACHE_BYTES) break
            val len = file.length()
            if (file.delete()) {
                totalBytes -= len
            }
        }
    }

    private fun diskCacheFile(cacheKey: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(cacheKey.toByteArray(Charsets.UTF_8))
        val hex = buildString(32) {
            for (i in 0 until 16) {
                val b = digest[i].toInt() and 0xFF
                append(HEX_CHARS[b ushr 4])
                append(HEX_CHARS[b and 0x0F])
            }
        }
        return File(diskDir, "$hex.jpg")
    }

    companion object {
        private const val MAX_CONCURRENT_LOADS = 4
        private const val MAX_REMOTE_THUMB_BYTES = 4L * 1024L * 1024L
        private const val MAX_DISK_CACHE_BYTES = 45L * 1024L * 1024L
        private const val TARGET_DISK_CACHE_BYTES = 35L * 1024L * 1024L
        private const val PRUNE_INTERVAL_WRITES = 24
        private const val HEX_CHARS = "0123456789abcdef"

        internal fun computeTargetDimensions(origW: Int, origH: Int, maxSide: Int): Pair<Int, Int> {
            if (origW <= 0 || origH <= 0) return maxSide to maxSide
            val longest = maxOf(origW, origH)
            if (longest <= maxSide) return origW to origH
            val scale = maxSide.toFloat() / longest.toFloat()
            val w = (origW * scale).toInt().coerceAtLeast(1)
            val h = (origH * scale).toInt().coerceAtLeast(1)
            return w to h
        }
    }
}
