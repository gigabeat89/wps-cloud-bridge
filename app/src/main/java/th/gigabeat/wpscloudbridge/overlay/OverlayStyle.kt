package th.gigabeat.wpscloudbridge.overlay

import android.graphics.Color
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus

/** Palette shared by the two lightweight WindowManager views. */
internal class OverlayStyle(private val dark: Boolean) {
    private fun pair(day: String, night: String) = Color.parseColor(if (dark) night else day)

    val canvas = pair("#F2F5FA", "#14171C")
    val surface = pair("#FFFFFF", "#24282F")
    val text = pair("#181B21", "#F4F6FB")
    val secondary = pair("#60697A", "#BAC3D0")
    val blue = pair("#0068E9", "#75B9FF")
    val tint = pair("#E4EFFF", "#183861")
    val warning = pair("#AC5300", "#FFB967")
    val warningTint = pair("#FFF1DD", "#4A321C")
    val error = pair("#C72A39", "#FF868A")
    val success = pair("#068657", "#5BDDA0")

    fun color(status: SyncStatus) = when (status) {
        SyncStatus.SYNCED -> success
        SyncStatus.UPLOADING -> blue
        SyncStatus.PENDING_UPLOAD -> secondary
        SyncStatus.CONFLICT -> warning
        SyncStatus.ERROR -> error
    }
}

internal val SyncStatus.labelRes get() = when (this) {
    SyncStatus.SYNCED -> R.string.synced
    SyncStatus.UPLOADING -> R.string.uploading
    SyncStatus.PENDING_UPLOAD -> R.string.pending_sync
    SyncStatus.CONFLICT -> R.string.choose_version
    SyncStatus.ERROR -> R.string.sync_failed
}
