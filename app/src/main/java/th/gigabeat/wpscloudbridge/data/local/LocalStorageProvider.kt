package th.gigabeat.wpscloudbridge.data.local

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import th.gigabeat.wpscloudbridge.data.local.db.AccountEntity
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.cloud.CloudProvider
import th.gigabeat.wpscloudbridge.domain.model.CloudAccountProfile
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.domain.model.FolderStats
import th.gigabeat.wpscloudbridge.domain.model.UploadResult
import th.gigabeat.wpscloudbridge.util.FileUtils
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.util.ArrayDeque
import java.util.Locale
import kotlin.coroutines.coroutineContext

class LocalStorageProvider(
    val rootDir: File = Environment.getExternalStorageDirectory(),
    private val mediaScanner: ((File) -> Unit)? = null
) : CloudProvider {

    constructor(context: Context) : this(
        rootDir = Environment.getExternalStorageDirectory(),
        mediaScanner = { file ->
            try {
                MediaScannerConnection.scanFile(
                    context.applicationContext,
                    arrayOf(file.absolutePath),
                    null,
                    null
                )
            } catch (_: Exception) {
                // Ignore media scanner errors on headless/restricted devices
            }
        }
    )

    override val type: CloudProviderType = CloudProviderType.LOCAL_STORAGE

    fun buildAccountEntity(displayName: String, subtitle: String): AccountEntity {
        val (used, total) = queryStorageStats()
        return AccountEntity(
            id = LOCAL_ACCOUNT_ID,
            provider = CloudProviderType.LOCAL_STORAGE,
            email = subtitle,
            displayName = displayName,
            quotaUsedBytes = used,
            quotaTotalBytes = total,
            addedAt = 0L
        )
    }

    fun queryStorageStats(): Pair<Long, Long> = runCatching {
        val stat = StatFs(rootDir.path)
        val total = stat.totalBytes
        val avail = stat.availableBytes
        val used = (total - avail).coerceAtLeast(0L)
        used to total
    }.getOrDefault(0L to 0L)

    override suspend fun getAccountProfile(accountId: String): CloudAccountProfile {
        val (used, total) = queryStorageStats()
        return CloudAccountProfile(
            remoteAccountId = LOCAL_ACCOUNT_ID,
            email = rootDir.absolutePath,
            displayName = CloudProviderType.LOCAL_STORAGE.displayName,
            quotaUsedBytes = used,
            quotaTotalBytes = total
        )
    }

    override suspend fun listChildren(accountId: String, folderId: String?): List<CloudItem> =
        withContext(Dispatchers.IO) {
            val dir = resolveDir(folderId)
            if (!dir.exists() || !dir.isDirectory) {
                throw IOException("Folder not found: ${dir.name}")
            }
            val raw = dir.listFiles()
                ?: throw IOException("Cannot read folder: ${dir.name}")
            raw.asSequence()
                .filter { !shouldHideEntry(it) }
                .map { toCloudItem(it) }
                .toList()
        }

    // Browsing hides dotfiles. A local transfer must preserve them, including hidden subfolders.
    internal fun transferChildren(folderId: String?): List<CloudItem> {
        val dir = resolveDir(folderId)
        val children = dir.listFiles() ?: throw IOException("Cannot read folder: ${dir.name}")
        return children.map { child ->
            assertInsideRoot(child)
            if (Files.isSymbolicLink(child.toPath())) throw IOException("Unsupported link: ${child.name}")
            toCloudItem(child)
        }
    }

    // A move is not an explicit recursive delete. Never remove newly arrived or skipped children.
    internal fun removeEmptySource(folderId: String) {
        val dir = resolveFile(folderId)
        if (dir.canonicalFile == rootDir.canonicalFile || !dir.isDirectory || dir.list()?.isEmpty() != true || !dir.delete()) {
            throw IOException("Folder not empty: ${dir.name}")
        }
        mediaScanner?.invoke(dir)
    }

    internal fun finishFileMove(item: CloudItem, expectedHash: String) {
        val source = resolveFile(item.id)
        if (!source.isFile || expectedHash.isBlank() || FileUtils.sha256(source) != expectedHash || !source.delete()) {
            throw IOException("Source changed: ${item.name}")
        }
        mediaScanner?.invoke(source)
    }

    internal suspend fun overwriteLocal(sourceId: String, targetId: String, move: Boolean): CloudItem =
        withContext(Dispatchers.IO) {
            val source = resolveFile(sourceId)
            val target = resolveFile(targetId)
            if (!source.isFile) throw IOException("File not found: ${source.name}")
            if (!target.isFile) throw IOException("File not found: ${target.name}")
            if (source.canonicalFile == target.canonicalFile) return@withContext toCloudItem(source)
            coroutineContext.ensureActive()
            if (move) {
                FileUtils.commitReplacement(source, target)
                mediaScanner?.invoke(source)
            } else {
                writeFileSafely(source, target) { _, _ -> }
            }
            mediaScanner?.invoke(target)
            toCloudItem(target)
        }

    override suspend fun searchFiles(accountId: String, query: String, folderId: String?): List<CloudItem> =
        withContext(Dispatchers.IO) {
            val needle = query.trim().lowercase(Locale.ROOT)
            if (needle.isEmpty()) return@withContext emptyList()
            val startDir = folderId?.takeIf { it.isNotBlank() }?.let { resolveDir(it) } ?: rootDir
            if (!startDir.exists() || !startDir.isDirectory) return@withContext emptyList()

            val results = mutableListOf<CloudItem>()
            val queue = ArrayDeque<Pair<File, Int>>()
            queue.add(startDir to 0)

            while (queue.isNotEmpty() && results.size < MAX_SEARCH_RESULTS) {
                coroutineContext.ensureActive()
                val (dir, depth) = queue.removeFirst()
                val children = dir.listFiles() ?: continue
                for (child in children) {
                    if (shouldHideEntry(child)) continue
                    if (child.isDirectory && isRestrictedAndroidSubdir(child)) continue
                    if (child.name.lowercase(Locale.ROOT).contains(needle)) {
                        results += toCloudItem(child)
                        if (results.size >= MAX_SEARCH_RESULTS) break
                    }
                    if (child.isDirectory && depth < MAX_SEARCH_DEPTH) {
                        queue.addLast(child to depth + 1)
                    }
                }
            }
            results
        }

    override suspend fun getMetadata(accountId: String, fileId: String): CloudItem =
        withContext(Dispatchers.IO) {
            val file = resolveFile(fileId)
            if (!file.exists()) {
                throw IOException("Item not found: ${file.name}")
            }
            toCloudItem(file, includeDetails = true)
        }

    override suspend fun computeFolderStats(accountId: String, folderId: String): FolderStats =
        withContext(Dispatchers.IO) {
            val dir = resolveDir(folderId)
            if (!dir.exists() || !dir.isDirectory) {
                throw IOException("Folder not found: ${dir.name}")
            }
            var fileCount = 0
            var folderCount = 0
            var totalBytes = 0L
            var isPartial = false
            val queue = ArrayDeque<Pair<File, Int>>()
            queue.add(dir to 0)

            while (queue.isNotEmpty()) {
                coroutineContext.ensureActive()
                val (current, depth) = queue.removeFirst()
                val children = current.listFiles() ?: continue
                for (child in children) {
                    if (shouldHideEntry(child)) continue
                    if (child.isDirectory && isRestrictedAndroidSubdir(child)) continue
                    if (child.isDirectory) {
                        folderCount++
                        if (depth < MAX_STATS_DEPTH) {
                            queue.addLast(child to depth + 1)
                        } else {
                            isPartial = true
                        }
                    } else {
                        fileCount++
                        totalBytes += child.length().coerceAtLeast(0L)
                    }
                    if ((fileCount + folderCount) >= MAX_STATS_ENTRIES) {
                        isPartial = true
                        break
                    }
                }
                if (isPartial && (fileCount + folderCount) >= MAX_STATS_ENTRIES) break
            }
            FolderStats(
                fileCount = fileCount,
                folderCount = folderCount,
                totalBytes = totalBytes,
                isPartial = isPartial
            )
        }

    fun queryLocalPermissions(fileId: String): String? = runCatching {
        val file = resolveFile(fileId)
        if (!file.exists()) return null
        val r = if (file.canRead()) "r" else "-"
        val w = if (file.canWrite()) "w" else "-"
        val x = if (file.canExecute()) "x" else "-"
        "$r$w$x"
    }.getOrNull()

    override suspend fun downloadFile(
        accountId: String,
        fileId: String,
        destFile: File,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ): CloudItem = withContext(Dispatchers.IO) {
        val source = resolveFile(fileId)
        if (!source.exists() || !source.isFile) {
            throw IOException("File not found: ${source.name}")
        }
        destFile.parentFile?.mkdirs()
        copyStreamWithProgress(source, destFile, onProgress)
        toCloudItem(source)
    }

    override suspend fun uploadUpdate(
        accountId: String,
        item: TrackedFileEntity,
        sourceFile: File,
        forceOverwrite: Boolean
    ): UploadResult {
        throw UnsupportedOperationException("uploadUpdate is not applicable to local storage")
    }

    override suspend fun uploadNewFile(
        accountId: String,
        parentFolderId: String?,
        fileName: String,
        mimeType: String,
        sourceFile: File,
        onProgress: (bytesWritten: Long, totalBytes: Long) -> Unit
    ): CloudItem = withContext(Dispatchers.IO) {
        val dir = resolveDir(parentFolderId)
        if (!dir.exists() && !dir.mkdirs()) {
            throw IOException("Cannot create folder: ${dir.name}")
        }
        val cleanName = validateEntryName(fileName)
        val target = File(dir, cleanName)
        assertInsideRoot(target)
        writeFileSafely(sourceFile, target, onProgress)
        mediaScanner?.invoke(target)
        toCloudItem(target)
    }

    override suspend fun replaceFileContent(
        accountId: String,
        fileId: String,
        mimeType: String,
        sourceFile: File,
        onProgress: (bytesWritten: Long, totalBytes: Long) -> Unit
    ): CloudItem = withContext(Dispatchers.IO) {
        val target = resolveFile(fileId)
        if (target.isDirectory) {
            throw IOException("Cannot replace directory with file: ${target.name}")
        }
        target.parentFile?.mkdirs()
        writeFileSafely(sourceFile, target, onProgress)
        mediaScanner?.invoke(target)
        toCloudItem(target)
    }

    override suspend fun createFolder(
        accountId: String,
        parentFolderId: String?,
        folderName: String
    ): CloudItem = withContext(Dispatchers.IO) {
        val dir = resolveDir(parentFolderId)
        if (!dir.exists() || !dir.isDirectory) {
            throw IOException("Parent folder not found: ${dir.name}")
        }
        val cleanName = validateEntryName(folderName)
        val newDir = File(dir, cleanName)
        assertInsideRoot(newDir)
        if (newDir.exists()) {
            throw IOException("Folder already exists: $cleanName")
        }
        if (!newDir.mkdir()) {
            throw IOException("Could not create folder: $cleanName")
        }
        toCloudItem(newDir)
    }

    override suspend fun renameItem(
        accountId: String,
        fileId: String,
        newName: String
    ): CloudItem = withContext(Dispatchers.IO) {
        val source = resolveFile(fileId)
        if (!source.exists()) {
            throw IOException("Item not found: ${source.name}")
        }
        val cleanName = validateEntryName(newName)
        val parent = source.parentFile ?: throw IOException("Cannot rename root directory")
        val target = File(parent, cleanName)
        assertInsideRoot(target)

        if (source.absolutePath == target.absolutePath) {
            return@withContext toCloudItem(source)
        }
        val isCaseOnlyRename = source.name.equals(cleanName, ignoreCase = true)
        if (target.exists() && !Files.isSameFile(source.toPath(), target.toPath())) {
            throw IOException("An item named \"$cleanName\" already exists")
        }

        val renamed = if (isCaseOnlyRename) {
            val temp = File(parent, ".rename_tmp_${System.nanoTime()}_$cleanName")
            if (!source.renameTo(temp)) false
            else if (temp.renameTo(target)) true
            else {
                temp.renameTo(source)
                false
            }
        } else {
            source.renameTo(target)
        }
        if (!renamed) {
            throw IOException("Could not rename ${source.name}")
        }
        mediaScanner?.invoke(source)
        mediaScanner?.invoke(target)
        toCloudItem(target)
    }

    override suspend fun moveItem(
        accountId: String,
        fileId: String,
        targetParentId: String?,
        currentParentId: String?,
        newName: String?
    ): CloudItem = withContext(Dispatchers.IO) {
        val source = resolveFile(fileId)
        if (!source.exists()) {
            throw IOException("Item not found: ${source.name}")
        }
        val targetDir = resolveDir(targetParentId)
        if (!targetDir.exists() || !targetDir.isDirectory) {
            throw IOException("Destination folder not found: ${targetDir.name}")
        }
        val finalName = newName?.takeIf { it.isNotBlank() }?.let(::validateEntryName) ?: source.name
        val target = File(targetDir, finalName)
        assertInsideRoot(target)

        val srcCanon = source.canonicalPath
        val dstCanon = target.canonicalPath
        if (srcCanon == dstCanon) {
            return@withContext toCloudItem(source)
        }
        if (source.isDirectory && dstCanon.startsWith(srcCanon + File.separator)) {
            throw IOException("Cannot move folder into itself: ${source.name}")
        }
        if (target.exists()) {
            throw IOException("Destination already exists: $finalName")
        }

        if (!source.renameTo(target)) {
            // Fail closed if a mount cannot rename. Never recursively delete after a partial copy.
            throw IOException("Cannot move: ${source.name}")
        }
        mediaScanner?.invoke(source)
        mediaScanner?.invoke(target)
        toCloudItem(target)
    }

    override suspend fun copyFile(
        accountId: String,
        fileId: String,
        targetParentId: String?,
        newName: String?
    ): CloudItem = withContext(Dispatchers.IO) {
        val source = resolveFile(fileId)
        if (!source.exists() || !source.isFile) {
            throw IOException("File not found: ${source.name}")
        }
        val targetDir = resolveDir(targetParentId)
        if (!targetDir.exists() || !targetDir.isDirectory) {
            throw IOException("Destination folder not found: ${targetDir.name}")
        }
        val finalName = newName?.takeIf { it.isNotBlank() }?.let(::validateEntryName) ?: source.name
        val target = File(targetDir, finalName)
        assertInsideRoot(target)

        if (source.canonicalFile == target.canonicalFile) {
            return@withContext toCloudItem(source)
        }
        writeFileSafely(source, target) { _, _ -> }
        mediaScanner?.invoke(target)
        toCloudItem(target)
    }

    override suspend fun moveToTrash(accountId: String, fileId: String) = withContext(Dispatchers.IO) {
        val target = resolveFile(fileId)
        if (!target.exists()) return@withContext
        if (target.canonicalPath == rootDir.canonicalPath) {
            throw IOException("Cannot delete storage root")
        }
        if (!target.deleteRecursively() && target.exists()) {
            throw IOException("Could not delete: ${target.name}")
        }
        mediaScanner?.invoke(target)
        Unit
    }

    override suspend fun createShareLink(accountId: String, fileId: String): String {
        throw UnsupportedOperationException("Share links are only available for cloud storage")
    }

    private fun resolveDir(folderId: String?): File {
        if (folderId.isNullOrBlank()) return rootDir
        val dir = File(folderId)
        assertInsideRoot(dir)
        return dir
    }

    private fun resolveFile(fileId: String): File {
        val file = File(fileId)
        assertInsideRoot(file)
        return file
    }

    private fun assertInsideRoot(file: File) {
        val rootCanon = rootDir.canonicalPath
        val fileCanon = file.canonicalPath
        if (fileCanon != rootCanon && !fileCanon.startsWith(rootCanon + File.separator)) {
            throw SecurityException("Path outside local storage root: ${file.name}")
        }
    }

    private fun validateEntryName(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "." || trimmed == "..") {
            throw IllegalArgumentException("Invalid name")
        }
        if (trimmed.contains('/') || trimmed.contains('\\') || trimmed.contains('\u0000')) {
            throw IllegalArgumentException("Name cannot contain path separators")
        }
        return trimmed
    }

    private fun shouldHideEntry(file: File): Boolean {
        val name = file.name
        if (name.startsWith(".")) return true
        if (file.isFile && FileUtils.isWpsTempOrLockFile(name)) return true
        return false
    }

    private fun isRestrictedAndroidSubdir(dir: File): Boolean {
        val parent = dir.parentFile ?: return false
        if (!parent.name.equals("Android", ignoreCase = true)) return false
        if (parent.parentFile?.canonicalPath != rootDir.canonicalPath) return false
        return dir.name.equals("data", ignoreCase = true) || dir.name.equals("obb", ignoreCase = true)
    }

    private fun toCloudItem(file: File, includeDetails: Boolean = false): CloudItem {
        val isFolder = file.isDirectory
        val parentCanon = file.parentFile?.canonicalPath
        val rootCanon = rootDir.canonicalPath
        val parentId = if (parentCanon == null || parentCanon == rootCanon) null else file.parentFile?.absolutePath
        val relPath = runCatching {
            val fileCanon = file.canonicalPath
            if (fileCanon.startsWith(rootCanon)) {
                fileCanon.removePrefix(rootCanon).ifEmpty { "/" }
            } else {
                file.absolutePath
            }
        }.getOrDefault(file.absolutePath)

        val createdMillis = if (includeDetails) {
            runCatching {
                val attrs = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java)
                attrs.creationTime().toMillis()
            }.getOrDefault(0L)
        } else 0L

        val directChildren = if (includeDetails && isFolder) {
            file.listFiles()?.count { !shouldHideEntry(it) }
        } else null

        return CloudItem(
            id = file.absolutePath,
            name = file.name,
            mimeType = if (isFolder) FOLDER_MIME else FileUtils.mimeTypeForFileName(file.name),
            isFolder = isFolder,
            sizeBytes = if (isFolder) 0L else file.length(),
            modifiedTimeMillis = file.lastModified(),
            createdTimeMillis = createdMillis,
            parentId = parentId,
            pathDisplay = relPath,
            childCount = directChildren
        )
    }

    private suspend fun writeFileSafely(
        source: File,
        target: File,
        onProgress: (bytesWritten: Long, totalBytes: Long) -> Unit
    ) {
        val parent = target.parentFile ?: throw IOException("Missing parent directory")
        val size = source.length()
        val modified = source.lastModified()
        val temp = File.createTempFile(".wps_bridge_tmp_", ".part", parent)
        try {
            copyStreamWithProgress(source, temp, onProgress)
            coroutineContext.ensureActive()
            if (temp.length() != size || !source.isFile || source.length() != size || source.lastModified() != modified) {
                throw IOException("Source changed: ${source.name}")
            }
            FileUtils.commitReplacement(temp, target)
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    private suspend fun copyStreamWithProgress(
        source: File,
        dest: File,
        onProgress: (bytesCopied: Long, totalBytes: Long) -> Unit
    ) {
        val total = source.length()
        var copied = 0L
        FileInputStream(source).use { input ->
            FileOutputStream(dest).use { output ->
                val buffer = ByteArray(COPY_BUFFER_SIZE)
                while (true) {
                    coroutineContext.ensureActive()
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    copied += read
                    onProgress(copied, total)
                }
                output.flush()
                output.fd.sync()
            }
        }
    }

    companion object {
        const val LOCAL_ACCOUNT_ID = "local_storage"
        private const val FOLDER_MIME = "inode/directory"
        private const val COPY_BUFFER_SIZE = 64 * 1024
        private const val MAX_SEARCH_DEPTH = 8
        private const val MAX_SEARCH_RESULTS = 200
        private const val MAX_STATS_DEPTH = 12
        private const val MAX_STATS_ENTRIES = 5000
    }
}
