package th.gigabeat.wpscloudbridge.wps

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.appString
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.overlay.WpsForegroundAccessibilityService
import th.gigabeat.wpscloudbridge.util.FileUtils
import java.io.File
import kotlin.coroutines.resume

class WpsLauncher(private val context: Context) {

    sealed class LaunchResult {
        data class Success(val usedUri: Uri, val mode: String) : LaunchResult()
        data class Failure(val message: String, val cause: Throwable? = null) : LaunchResult()
    }

    /**
     * Opens a local file inside /sdcard/PCEngine/Documents/.cloud_work/ in WPS Office PC (com.huawei.hsl).
     * Phase 0 spike on MRDI-W09 confirmed that MediaStore URI (content://media/external/file/<id>)
     * with READ+WRITE grant flags opens in full Read-Write mode, whereas file:// opens Read-Only.
     */
    suspend fun openInWps(localFile: File, mimeType: String): LaunchResult = withContext(Dispatchers.IO) {
        if (!localFile.exists()) {
            return@withContext LaunchResult.Failure(context.appString(R.string.local_not_found, localFile.absolutePath))
        }

        val mediaUri = resolveMediaStoreUri(localFile, mimeType)
        val targetUri: Uri
        val mode: String
        if (mediaUri != null) {
            targetUri = mediaUri
            mode = "MediaStore-RW"
        } else {
            targetUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                localFile
            )
            mode = "FileProvider-Fallback"
        }

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(targetUri, mimeType)
            component = ComponentName(HSL_PACKAGE, WPS_MAIN_ACTIVITY)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }

        try {
            withContext(Dispatchers.Main) {
                context.startActivity(intent)
                WpsForegroundAccessibilityService.showOverlayIfRunning()
            }
            LaunchResult.Success(targetUri, mode)
        } catch (e: ActivityNotFoundException) {
            // Fallback to generic viewer if exact activity name changed in a future HSL update
            val fallbackIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(targetUri, mimeType)
                setPackage(HSL_PACKAGE)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            try {
                withContext(Dispatchers.Main) {
                    context.startActivity(fallbackIntent)
                    WpsForegroundAccessibilityService.showOverlayIfRunning()
                }
                LaunchResult.Success(targetUri, "$mode-PkgFallback")
            } catch (e2: Exception) {
                LaunchResult.Failure(context.appString(R.string.wps_missing), e2)
            }
        } catch (e: Exception) {
            LaunchResult.Failure(context.appString(R.string.open_wps_error, e.message.orEmpty()), e)
        }
    }

    suspend fun openWithSystemApp(localFile: File, mimeType: String): LaunchResult = withContext(Dispatchers.Main) {
        if (!localFile.exists()) {
            return@withContext LaunchResult.Failure(context.appString(R.string.local_not_found, localFile.absolutePath))
        }
        try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                localFile
            )
            val resolvedMime = resolveSystemMimeType(localFile.name, mimeType)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, resolvedMime)
                clipData = ClipData.newRawUri(localFile.name, uri)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            context.startActivity(intent)
            LaunchResult.Success(uri, "SystemApp")
        } catch (e: ActivityNotFoundException) {
            LaunchResult.Failure(context.appString(R.string.no_app_to_open, localFile.name), e)
        } catch (e: Exception) {
            LaunchResult.Failure(context.appString(R.string.open_local_error, e.message.orEmpty()), e)
        }
    }

    suspend fun openWithChooser(localFile: File, mimeType: String): LaunchResult = withContext(Dispatchers.Main) {
        if (!localFile.exists()) {
            return@withContext LaunchResult.Failure(context.appString(R.string.local_not_found, localFile.absolutePath))
        }
        try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                localFile
            )
            val resolvedMime = resolveSystemMimeType(localFile.name, mimeType)
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, resolvedMime)
                clipData = ClipData.newRawUri(localFile.name, uri)
                addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            val chooser = Intent.createChooser(
                viewIntent,
                context.appString(R.string.open_with_chooser_title, localFile.name)
            ).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            context.startActivity(chooser)
            LaunchResult.Success(uri, "Chooser")
        } catch (e: ActivityNotFoundException) {
            LaunchResult.Failure(context.appString(R.string.no_app_to_open, localFile.name), e)
        } catch (e: Exception) {
            LaunchResult.Failure(context.appString(R.string.open_local_error, e.message.orEmpty()), e)
        }
    }

    private fun resolveSystemMimeType(fileName: String, mimeType: String): String {
        val clean = mimeType.trim()
        if (clean.isNotBlank() && clean != "application/octet-stream") return clean
        val fromFileUtils = FileUtils.mimeTypeForFileName(fileName)
        if (fromFileUtils != "application/octet-stream") return fromFileUtils
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val fromSystem = if (ext.isNotEmpty()) {
            android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        } else null
        return fromSystem?.takeIf { it.isNotBlank() } ?: "*/*"
    }

    fun openGoogleNativeDoc(item: CloudItem): LaunchResult {
        val link = item.webViewLink
        if (link.isNullOrBlank()) {
            return LaunchResult.Failure(context.appString(R.string.missing_docs_link))
        }
        val preferredPackage = when (item.mimeType) {
            CloudItem.GOOGLE_DOC_MIME -> "com.google.android.apps.docs.editors.docs"
            CloudItem.GOOGLE_SHEET_MIME -> "com.google.android.apps.docs.editors.sheets"
            CloudItem.GOOGLE_SLIDE_MIME -> "com.google.android.apps.docs.editors.slides"
            else -> null
        }

        val uri = Uri.parse(link)
        if (preferredPackage != null) {
            val appIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage(preferredPackage)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(appIntent)
                return LaunchResult.Success(uri, "GoogleApp:$preferredPackage")
            } catch (_: ActivityNotFoundException) {
                // Fall through to browser
            }
        }

        return try {
            val browserIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(browserIntent)
            LaunchResult.Success(uri, "Browser")
        } catch (e: Exception) {
            LaunchResult.Failure(context.appString(R.string.open_docs_error, e.message.orEmpty()), e)
        }
    }

    private suspend fun resolveMediaStoreUri(file: File, mimeType: String): Uri? {
        val existing = queryMediaStoreUri(file.absolutePath)
        if (existing != null) return existing

        val scanned = suspendCancellableCoroutine<Uri?> { cont ->
            MediaScannerConnection.scanFile(
                context,
                arrayOf(file.absolutePath),
                arrayOf(mimeType)
            ) { _, uri ->
                if (cont.isActive) cont.resume(uri)
            }
        }
        return scanned ?: queryMediaStoreUri(file.absolutePath)
    }

    private fun queryMediaStoreUri(absolutePath: String): Uri? {
        val collection = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(MediaStore.Files.FileColumns._ID)
        val selection = "${MediaStore.Files.FileColumns.DATA} = ?"
        return try {
            context.contentResolver.query(collection, projection, selection, arrayOf(absolutePath), null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val id = cursor.getLong(0)
                        Uri.withAppendedPath(collection, id.toString())
                    } else null
                }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val HSL_PACKAGE = "com.huawei.hsl"
        const val WPS_MAIN_ACTIVITY = "com.huawei.hsl.activity.WpsMainActivity"
    }
}
