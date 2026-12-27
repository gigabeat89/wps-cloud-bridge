package th.gigabeat.wpscloudbridge.ui.browser

import java.io.File
import th.gigabeat.wpscloudbridge.AppContainer
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.domain.model.TransferOperation
import th.gigabeat.wpscloudbridge.domain.model.TransferSummary

internal fun AppContainer.formatTransferSummary(summary: TransferSummary): String {
    if (summary.cancelled) {
        return appString(R.string.transfer_done_cancelled, summary.succeeded)
    }
    if (summary.succeeded == 0 && summary.failed == 0 && summary.skipped > 0) {
        return appString(R.string.transfer_skipped_only, summary.skipped)
    }
    val base = if (summary.succeeded == 0 && summary.failed > 0) {
        appString(when (summary.operation) {
            TransferOperation.COPY -> R.string.transfer_failed_copy
            TransferOperation.MOVE -> R.string.transfer_failed_move
            TransferOperation.DELETE -> R.string.transfer_failed_delete
            TransferOperation.UPLOAD -> R.string.transfer_failed_upload
        })
    } else when (summary.operation) {
        TransferOperation.MOVE -> appString(R.string.transfer_done_moved, summary.succeeded)
        TransferOperation.COPY -> appString(R.string.transfer_done_copied, summary.succeeded)
        TransferOperation.DELETE -> appString(
            when {
                summary.mixedDeletion -> R.string.transfer_done_deleted_mixed
                summary.isLocalAccount -> R.string.transfer_done_deleted_local
                else -> R.string.transfer_done_deleted
            },
            summary.succeeded
        )
        TransferOperation.UPLOAD -> appString(
            if (summary.isLocalAccount) R.string.transfer_done_saved_local else R.string.transfer_done_uploaded,
            summary.succeeded
        )
    }
    return if (summary.skipped > 0 || summary.failed > 0) {
        val detail = appString(R.string.transfer_done_with_issues, base, summary.skipped, summary.failed)
        if (summary.failed == 0) return detail
        val error = summary.firstError.orEmpty()
        val errorLower = error.lowercase(java.util.Locale.ROOT)
        val reason = when {
            error.startsWith("File not found") || error.startsWith("Item not found") ||
                errorLower.contains("http 404") || errorLower.contains("itemnotfound") -> R.string.transfer_missing_file
            errorLower.contains("http 423") || errorLower.contains("resourcelocked") ||
                errorLower.contains("is locked") -> R.string.transfer_locked
            errorLower.contains("http 403") || errorLower.contains("accessdenied") -> R.string.transfer_permission_denied
            errorLower.contains("http 409") || errorLower.contains("namealreadyexists") -> R.string.transfer_already_exists
            error.startsWith("Folder not empty") -> R.string.transfer_remaining
            error.startsWith("Pending sync") -> R.string.transfer_pending_sync
            error.startsWith("Source changed") -> R.string.transfer_changed
            else -> R.string.transfer_other
        }
        val extractedDetail = if (reason == R.string.transfer_other) {
            extractReadableTransferError(error)
        } else null
        val name = error.substringAfter(": ", "").takeIf {
            reason != R.string.transfer_other && !error.contains("HTTP ") && it.isNotBlank()
        }
        listOfNotNull(detail, name, extractedDetail ?: appString(reason)).joinToString(" · ")
    } else base
}

private fun extractReadableTransferError(raw: String): String? {
    if (raw.isBlank()) return null
    val jsonMessage = Regex("\"message\"\\s*:\\s*\"([^\"]+)\"").find(raw)?.groupValues?.getOrNull(1)
    val httpCode = Regex("HTTP\\s+(\\d{3})").find(raw)?.groupValues?.getOrNull(1)
    return when {
        !jsonMessage.isNullOrBlank() && !httpCode.isNullOrBlank() -> "$jsonMessage (HTTP $httpCode)"
        !jsonMessage.isNullOrBlank() -> jsonMessage
        !httpCode.isNullOrBlank() -> "HTTP $httpCode"
        raw.length <= 120 -> raw
        else -> raw.take(120) + "…"
    }
}
