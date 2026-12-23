package th.gigabeat.wpscloudbridge.util

import android.content.Context
import android.os.SystemClock
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

object UpdateChecker {
    const val RELEASES_URL = "https://github.com/gigabeat89/wps-cloud-bridge/releases"
    private const val LATEST_API = "https://api.github.com/repos/gigabeat89/wps-cloud-bridge/releases/latest"
    private const val ALLOWED_PREFIX = "https://github.com/gigabeat89/wps-cloud-bridge/"
    private const val MAX_BYTES = 256 * 1024
    private const val MAX_APK_BYTES = 100L * 1024L * 1024L
    private const val MAX_REDIRECTS = 5

    data class Release(
        val version: String,
        val pageUrl: String,
        val apkUrl: String?,
        val notes: String
    )

    @Throws(IOException::class)
    fun fetchLatest(currentVersion: String?): Release {
        val connection = (URL(LATEST_API).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "WPSCloudBridge/${currentVersion.orEmpty().ifBlank { "0" }}")
        }
        return try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                throw IOException("GitHub API returned HTTP $code")
            }
            val json = readBody(connection.inputStream)
            parseRelease(json)
        } finally {
            connection.disconnect()
        }
    }

    @Throws(IOException::class)
    private fun readBody(stream: InputStream): String = stream.use { input ->
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count == -1) break
            total += count
            if (total > MAX_BYTES) throw IOException("Response too large")
            output.write(buffer, 0, count)
        }
        String(output.toByteArray(), StandardCharsets.UTF_8)
    }

    @Throws(IOException::class)
    internal fun parseRelease(payload: String): Release {
        try {
            val root = JSONObject(payload)
            val tag = root.optString("tag_name", "").trim()
            val version = normalize(tag)
            if (version.isEmpty()) throw IOException("Missing release version")
            val htmlUrl = root.optString("html_url", "").trim()
            val pageUrl = if (htmlUrl.startsWith(ALLOWED_PREFIX)) htmlUrl else RELEASES_URL
            var apkUrl: String? = null
            val assets = root.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name", "").lowercase(Locale.ROOT)
                    val url = asset.optString("browser_download_url", "").trim()
                    if (name.endsWith(".apk") && url.startsWith(ALLOWED_PREFIX)) {
                        apkUrl = url
                        break
                    }
                }
            }
            var notes = root.optString("body", "").trim()
            if (notes.length > 1200) {
                notes = notes.substring(0, 1200).trim() + "…"
            }
            return Release(version = version, pageUrl = pageUrl, apkUrl = apkUrl, notes = notes)
        } catch (malformed: JSONException) {
            throw IOException("Invalid release metadata", malformed)
        }
    }

    @Throws(IOException::class)
    fun downloadApk(
        context: Context,
        release: Release,
        currentVersion: String?,
        cancelled: AtomicBoolean?,
        onProgress: ((downloadedBytes: Long, totalBytes: Long) -> Unit)?
    ): File {
        val apkUrl = release.apkUrl
            ?.takeIf { it.startsWith(ALLOWED_PREFIX) }
            ?: throw IOException("Invalid APK URL")
        val dir = File(context.cacheDir, "updates")
        if (!dir.exists() && !dir.mkdirs()) {
            throw IOException("Cannot create update cache directory")
        }
        val safeVersion = normalize(release.version)
            .replace(Regex("[^0-9A-Za-z._-]"), "_")
            .ifEmpty { "latest" }
        val target = File(dir, "update-$safeVersion.apk")
        val tmp = File(dir, "${target.name}.tmp")
        if (tmp.exists()) tmp.delete()

        var currentUrl = apkUrl
        var connection: HttpURLConnection? = null
        try {
            for (hop in 0..MAX_REDIRECTS) {
                if (cancelled?.get() == true) throw IOException("Cancelled")
                if (!currentUrl.startsWith("https://")) {
                    throw IOException("Blocked non-HTTPS redirect")
                }
                val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    requestMethod = "GET"
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    setRequestProperty("User-Agent", "WPSCloudBridge/${currentVersion.orEmpty().ifBlank { "0" }}")
                }
                connection = conn
                val code = conn.responseCode
                if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                    code == HttpURLConnection.HTTP_MOVED_TEMP ||
                    code == HttpURLConnection.HTTP_SEE_OTHER ||
                    code == 307 || code == 308
                ) {
                    val next = conn.getHeaderField("Location")
                    conn.disconnect()
                    connection = null
                    if (next.isNullOrBlank()) throw IOException("Missing redirect location")
                    currentUrl = URL(URL(currentUrl), next.trim()).toString()
                    continue
                }
                if (code != HttpURLConnection.HTTP_OK) {
                    throw IOException("APK download returned HTTP $code")
                }
                break
            }
            val activeConn = connection ?: throw IOException("Too many redirects")
            val total = activeConn.contentLengthLong
            if (total > MAX_APK_BYTES) throw IOException("APK too large")

            var downloaded = 0L
            var lastNotify = 0L
            val header = ByteArray(4)
            var headerRead = 0
            activeConn.inputStream.use { input ->
                FileOutputStream(tmp).use { out ->
                    val buffer = ByteArray(16384)
                    while (true) {
                        val count = input.read(buffer)
                        if (count == -1) break
                        if (cancelled?.get() == true) throw IOException("Cancelled")
                        if (headerRead < 4) {
                            val copy = minOf(4 - headerRead, count)
                            System.arraycopy(buffer, 0, header, headerRead, copy)
                            headerRead += copy
                        }
                        downloaded += count
                        if (downloaded > MAX_APK_BYTES) throw IOException("APK exceeded size limit")
                        out.write(buffer, 0, count)
                        val now = SystemClock.uptimeMillis()
                        if (onProgress != null && (now - lastNotify >= 60L || (total > 0L && downloaded >= total))) {
                            lastNotify = now
                            onProgress(downloaded, total)
                        }
                    }
                    out.fd.sync()
                }
            }
            if (headerRead < 4 || header[0] != 'P'.code.toByte() || header[1] != 'K'.code.toByte() ||
                header[2] != 0x03.toByte() || header[3] != 0x04.toByte()
            ) {
                throw IOException("Downloaded file is not a valid APK")
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                throw IOException("Failed to finalize APK file")
            }
            dir.listFiles()?.forEach { file ->
                if (file.isFile && file.name != target.name) file.delete()
            }
            return target
        } catch (e: IOException) {
            if (tmp.exists()) tmp.delete()
            throw e
        } catch (e: RuntimeException) {
            if (tmp.exists()) tmp.delete()
            throw e
        } finally {
            connection?.disconnect()
        }
    }

    fun normalize(version: String?): String {
        if (version == null) return ""
        val cleaned = version.trim()
        return if (cleaned.startsWith("v", ignoreCase = true)) {
            cleaned.substring(1).trim()
        } else {
            cleaned
        }
    }

    fun isNewer(latest: String?, current: String?): Boolean {
        val latestParts = parseNumbers(latest)
        val currentParts = parseNumbers(current)
        val length = maxOf(latestParts.size, currentParts.size)
        for (i in 0 until length) {
            val l = if (i < latestParts.size) latestParts[i] else 0
            val c = if (i < currentParts.size) currentParts[i] else 0
            if (l != c) return l > c
        }
        return false
    }

    private fun parseNumbers(raw: String?): IntArray {
        var normalized = normalize(raw)
        if (normalized.isEmpty()) return IntArray(0)
        val dash = normalized.indexOf('-')
        if (dash >= 0) normalized = normalized.substring(0, dash)
        val tokens = normalized.split(".")
        return IntArray(tokens.size) { idx ->
            tokens[idx].trim().toIntOrNull() ?: 0
        }
    }
}
