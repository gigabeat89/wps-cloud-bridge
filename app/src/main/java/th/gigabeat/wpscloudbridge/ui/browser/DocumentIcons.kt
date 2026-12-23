package th.gigabeat.wpscloudbridge.ui.browser

import androidx.annotation.DrawableRes
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.domain.model.CloudItem

internal enum class DocumentIcon(@get:DrawableRes val drawable: Int, val label: String, val filter: FileTypeFilter) {
    WORD(R.drawable.ic_file_word, "Word", FileTypeFilter.WORD),
    EXCEL(R.drawable.ic_file_excel, "Excel", FileTypeFilter.EXCEL),
    POWERPOINT(R.drawable.ic_file_powerpoint, "PowerPoint", FileTypeFilter.PPT)
}

// An Office suffix controls the artwork only. Drive's MIME still determines
// how to open/export the file and which type is shown in Properties.
internal fun officeIcon(ext: String): DocumentIcon? = when (ext.lowercase()) {
    "doc", "docx", "docm", "dot", "dotx", "dotm" -> DocumentIcon.WORD
    "xls", "xlsx", "xlsm", "xlsb", "xlt", "xltx", "xltm" -> DocumentIcon.EXCEL
    "ppt", "pptx", "pptm", "pot", "potx", "potm", "pps", "ppsx", "ppsm" -> DocumentIcon.POWERPOINT
    else -> null
}

private fun documentFamily(ext: String): DocumentIcon? = when (ext) {
    "wps", "wpt", "rtf" -> DocumentIcon.WORD
    "et", "csv" -> DocumentIcon.EXCEL
    "dps" -> DocumentIcon.POWERPOINT
    else -> officeIcon(ext)
}

internal fun FileTypeFilter.matches(item: CloudItem): Boolean = when {
    this == FileTypeFilter.ALL -> true
    item.isFolder -> false
    this == FileTypeFilter.GOOGLE_DOCS -> item.isGoogleNativeDoc
    this == FileTypeFilter.PDF -> item.extension == "pdf"
    else -> documentFamily(item.extension)?.filter == this
}

fun resolveFileTypeLabel(ext: String, mimeType: String, isFolder: Boolean): String = when {
    isFolder -> "Folder"
    mimeType == CloudItem.GOOGLE_DOC_MIME -> "Google Docs"
    mimeType == CloudItem.GOOGLE_SHEET_MIME -> "Google Sheets"
    mimeType == CloudItem.GOOGLE_SLIDE_MIME -> "Google Slides"
    else -> documentFamily(ext)?.label ?: ext.uppercase().ifBlank { "File" }
}
