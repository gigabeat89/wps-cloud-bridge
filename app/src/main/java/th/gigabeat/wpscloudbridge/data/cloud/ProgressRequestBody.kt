package th.gigabeat.wpscloudbridge.data.cloud

import okhttp3.MediaType
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.File
import java.io.FileInputStream

internal fun File.asProgressRequestBody(
    contentType: MediaType?,
    onProgress: (bytesWritten: Long, totalBytes: Long) -> Unit
): RequestBody = object : RequestBody() {
    override fun contentType(): MediaType? = contentType

    override fun contentLength(): Long = length()

    override fun writeTo(sink: BufferedSink) {
        val total = length()
        var written = 0L
        val buffer = ByteArray(16 * 1024)
        FileInputStream(this@asProgressRequestBody).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                sink.write(buffer, 0, read)
                written += read
                onProgress(written, total)
            }
        }
        if (total == 0L) {
            onProgress(0L, 0L)
        }
    }
}
