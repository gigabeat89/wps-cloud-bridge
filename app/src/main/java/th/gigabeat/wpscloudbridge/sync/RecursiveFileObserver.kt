package th.gigabeat.wpscloudbridge.sync

import android.os.FileObserver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import th.gigabeat.wpscloudbridge.util.FileUtils
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Debounces raw file events, skips WPS temporary/lock files (e.g., .~*, ~*, *.tmp),
 * and fires [onFileStable] only after [debounceMillisProvider] ms of quiet time.
 * Separated from Android's FileObserver so it can be thoroughly unit-tested on JVM.
 */
class DebouncedFileEventProcessor(
    private val scope: CoroutineScope,
    private val debounceMillisProvider: () -> Long,
    private val onFileStable: suspend (File) -> Unit
) {
    private val pendingJobs = ConcurrentHashMap<String, Job>()

    fun onRawEvent(file: File) {
        if (FileUtils.isWpsTempOrLockFile(file.name)) return
        if (!file.exists() || !file.isFile) return

        val key = file.absolutePath
        pendingJobs.remove(key)?.cancel()
        val delayMs = debounceMillisProvider().coerceIn(500L, 10_000L)
        pendingJobs[key] = scope.launch {
            delay(delayMs)
            pendingJobs.remove(key)
            if (file.exists() && file.isFile && !FileUtils.isWpsTempOrLockFile(file.name)) {
                onFileStable(file)
            }
        }
    }

    fun cancelAll() {
        pendingJobs.values.forEach { it.cancel() }
        pendingJobs.clear()
    }

    fun pendingCount(): Int = pendingJobs.size
}

/**
 * Watches /sdcard/PCEngine/Documents/.cloud_work/ recursively for WPS Linux atomic saves
 * (CLOSE_WRITE | MOVED_TO) and newly created subdirectories.
 */
class RecursiveFileObserver(
    private val rootDir: File,
    private val processor: DebouncedFileEventProcessor
) {
    private val observers = ConcurrentHashMap<String, FileObserver>()

    @Volatile
    private var started = false

    fun start() {
        if (started) return
        if (!rootDir.exists()) rootDir.mkdirs()
        started = true
        attachRecursively(rootDir)
    }

    fun stop() {
        started = false
        observers.values.forEach { it.stopWatching() }
        observers.clear()
        processor.cancelAll()
    }

    fun ensureWatching(file: File) {
        if (!started) start()
        val dir = if (file.isDirectory) file else file.parentFile ?: return
        if (dir.exists() && dir.absolutePath.startsWith(rootDir.absolutePath)) {
            attachRecursively(dir)
        }
    }

    private fun attachRecursively(dir: File) {
        if (!started || !dir.exists() || !dir.isDirectory) return
        val path = dir.absolutePath
        if (observers.containsKey(path)) return

        val mask = FileObserver.CLOSE_WRITE or
            FileObserver.MOVED_TO or
            FileObserver.CREATE or
            FileObserver.DELETE or
            FileObserver.DELETE_SELF or
            FileObserver.MOVE_SELF

        val observer = object : FileObserver(dir, mask) {
            override fun onEvent(event: Int, childName: String?) {
                val masked = event and FileObserver.ALL_EVENTS
                if (masked == FileObserver.DELETE_SELF || masked == FileObserver.MOVE_SELF) {
                    observers.remove(path)?.stopWatching()
                    return
                }
                if (childName.isNullOrEmpty()) return
                val child = File(dir, childName)
                when {
                    (masked and FileObserver.CREATE) != 0 && child.isDirectory -> {
                        attachRecursively(child)
                    }
                    (masked and FileObserver.MOVED_TO) != 0 && child.isDirectory -> {
                        attachRecursively(child)
                    }
                    (masked and FileObserver.DELETE) != 0 -> {
                        observers.remove(child.absolutePath)?.stopWatching()
                    }
                    (masked and (FileObserver.CLOSE_WRITE or FileObserver.MOVED_TO)) != 0 -> {
                        processor.onRawEvent(child)
                    }
                }
            }
        }
        observer.startWatching()
        observers[path] = observer

        dir.listFiles()?.forEach { child ->
            if (child.isDirectory && !child.name.startsWith(".")) {
                attachRecursively(child)
            }
        }
    }
}
