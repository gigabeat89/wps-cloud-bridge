package th.gigabeat.wpscloudbridge.sync

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import th.gigabeat.wpscloudbridge.util.FileUtils
import java.io.File
import java.security.MessageDigest
import java.util.UUID

@Serializable
enum class SnapshotReason {
    DOWNLOADED,
    BEFORE_UPLOAD,
    BEFORE_RESTORE
}

@Serializable
data class LocalVersionSnapshot(
    val id: String,
    val localKey: String,
    val fileName: String,
    val createdAtMillis: Long,
    val sizeBytes: Long,
    val sha256: String,
    val reason: SnapshotReason,
    val snapshotFileName: String
)

/**
 * Maintains a bounded ring buffer of local file version snapshots per tracked cloud file
 * inside app-private storage (never inside WPS's working folder).
 */
class LocalVersionSnapshotManager(
    private val rootDir: File,
    private val defaultMaxSnapshots: Int = DEFAULT_MAX_SNAPSHOTS
) {
    constructor(context: Context, defaultMaxSnapshots: Int = DEFAULT_MAX_SNAPSHOTS) : this(
        rootDir = File(context.filesDir, "version_snapshots"),
        defaultMaxSnapshots = defaultMaxSnapshots
    )

    private val lock = Any()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun captureSnapshot(
        localKey: String,
        fileName: String,
        sourceFile: File,
        reason: SnapshotReason,
        maxSnapshots: Int = defaultMaxSnapshots,
        nowMillis: Long = System.currentTimeMillis(),
        knownHash: String? = null
    ): LocalVersionSnapshot? = synchronized(lock) {
        if (!sourceFile.exists() || !sourceFile.isFile) return null
        val limit = maxSnapshots.coerceAtLeast(1)
        val sha256 = knownHash ?: FileUtils.sha256(sourceFile)
        if (sha256.isEmpty()) return null

        val dir = keyDir(localKey).apply { mkdirs() }
        val existing = readIndexLocked(dir)

        // Avoid storing consecutive byte-identical copies
        val latest = existing.firstOrNull()
        if (latest != null && latest.sha256 == sha256 && FileUtils.sha256(File(dir, latest.snapshotFileName)) == sha256) {
            return latest
        }

        val id = "${nowMillis}_${UUID.randomUUID().toString().take(8)}"
        val ext = fileName.substringAfterLast('.', "").takeIf { it.isNotBlank() && it.length <= 10 }
        val snapshotFileName = if (ext != null) "$id.$ext.bak" else "$id.bak"
        val destFile = File(dir, snapshotFileName)
        val tempFile = File(dir, "$snapshotFileName.tmp")

        try {
            sourceFile.copyTo(tempFile, overwrite = true)
            if (FileUtils.sha256(tempFile) != sha256 || !tempFile.renameTo(destFile)) {
                tempFile.delete()
                return null
            }
        } catch (_: Exception) {
            tempFile.delete()
            return null
        }

        val entry = LocalVersionSnapshot(
            id = id,
            localKey = localKey,
            fileName = fileName,
            createdAtMillis = nowMillis,
            sizeBytes = destFile.length(),
            sha256 = sha256,
            reason = reason,
            snapshotFileName = snapshotFileName
        )

        val updated = listOf(entry) + existing
        val kept = updated.take(limit)
        val evicted = updated.drop(limit)
        if (!writeIndexLocked(dir, kept)) {
            destFile.delete()
            return null
        }
        evicted.forEach { old ->
            runCatching { File(dir, old.snapshotFileName).delete() }
        }
        writeIndexLocked(dir, kept)
        entry
    }

    fun listSnapshots(localKey: String): List<LocalVersionSnapshot> = synchronized(lock) {
        val dir = keyDir(localKey)
        if (!dir.exists()) return emptyList()
        val entries = readIndexLocked(dir)
        val valid = entries.filter { File(dir, it.snapshotFileName).isFile }
        if (valid.size != entries.size) {
            writeIndexLocked(dir, valid)
        }
        valid
    }

    fun countSnapshots(localKey: String): Int = listSnapshots(localKey).size

    fun resolveSnapshotFile(localKey: String, snapshotId: String): Pair<LocalVersionSnapshot, File>? = synchronized(lock) {
        val dir = keyDir(localKey)
        val entry = readIndexLocked(dir).firstOrNull { it.id == snapshotId } ?: return null
        val file = File(dir, entry.snapshotFileName)
        if (!file.isFile) return null
        entry to file
    }

    // Stage the requested revision before the new backup rotates the five-slot history.
    fun restoreFile(localKey: String, snapshotId: String, name: String, target: File): Boolean = synchronized(lock) {
        val (entry, source) = resolveSnapshotFile(localKey, snapshotId) ?: return false
        val parent = target.parentFile ?: return false
        parent.mkdirs()
        val staged = File.createTempFile(".restore_", ".tmp", parent)
        try {
            source.copyTo(staged, overwrite = true)
            if (FileUtils.sha256(staged) != entry.sha256) return false
            if (target.exists()) {
                val backup = captureSnapshot(localKey, name, target, SnapshotReason.BEFORE_RESTORE) ?: return false
                if (FileUtils.sha256(target) != backup.sha256) return false
            }
            FileUtils.commitReplacement(staged, target)
            true
        } finally {
            staged.delete()
        }
    }

    fun deleteSnapshot(localKey: String, snapshotId: String): Boolean = synchronized(lock) {
        val dir = keyDir(localKey)
        if (!dir.exists()) return false
        val current = readIndexLocked(dir)
        val target = current.firstOrNull { it.id == snapshotId } ?: return false
        runCatching { File(dir, target.snapshotFileName).delete() }
        val remaining = current.filterNot { it.id == snapshotId }
        if (remaining.isEmpty()) {
            dir.deleteRecursively()
        } else {
            writeIndexLocked(dir, remaining)
        }
        true
    }

    fun deleteAllForKey(localKey: String) = synchronized(lock) {
        runCatching { keyDir(localKey).deleteRecursively() }
        Unit
    }

    private fun keyDir(localKey: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(localKey.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(32)
        return File(rootDir, digest)
    }

    private fun readIndexLocked(dir: File): List<LocalVersionSnapshot> {
        val indexFile = File(dir, INDEX_FILE)
        if (!indexFile.isFile) return emptyList()
        return runCatching {
            json.decodeFromString<List<LocalVersionSnapshot>>(indexFile.readText(Charsets.UTF_8))
        }.getOrDefault(emptyList())
    }

    private fun writeIndexLocked(dir: File, entries: List<LocalVersionSnapshot>): Boolean = runCatching {
        val tmp = File(dir, "$INDEX_FILE.tmp")
        tmp.writeText(json.encodeToString(entries), Charsets.UTF_8)
        tmp.renameTo(File(dir, INDEX_FILE))
    }.getOrDefault(false)

    companion object {
        const val DEFAULT_MAX_SNAPSHOTS = 5
        private const val INDEX_FILE = "index.json"
    }
}
