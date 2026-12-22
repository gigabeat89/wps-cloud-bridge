package th.gigabeat.wpscloudbridge.wps

import android.content.Context
import th.gigabeat.wpscloudbridge.domain.model.NewDocumentType
import java.io.File

class TemplateProvider(private val context: Context) {

    /**
     * Copies a clean blank template for the requested Office type into [destFile].
     * Prefers MatePad's own WPS PC template directory (/sdcard/PCEngine/模板/) if accessible,
     * and falls back to the clean minimal OOXML templates bundled in app assets.
     */
    fun copyTemplateTo(type: NewDocumentType, destFile: File) {
        destFile.parentFile?.mkdirs()
        val wpsTemplateFile = findWpsTemplate(type)
        if (wpsTemplateFile != null && wpsTemplateFile.exists() && wpsTemplateFile.canRead()) {
            wpsTemplateFile.inputStream().use { input ->
                destFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            return
        }

        context.assets.open(type.fallbackAssetName).use { input ->
            destFile.outputStream().use { output ->
                input.copyTo(output)
            }
        }
    }

    private fun findWpsTemplate(type: NewDocumentType): File? {
        val dir = File(WPS_TEMPLATE_DIR)
        if (!dir.exists() || !dir.isDirectory) return null
        val candidates = when (type) {
            NewDocumentType.WORD -> listOf("DOCX Document.docx", "DOCX 文档.docx")
            NewDocumentType.EXCEL -> listOf("XLSX Worksheet.xlsx", "XLSX 工作表.xlsx")
            NewDocumentType.POWERPOINT -> listOf("PPTX Presentation.pptx", "PPTX 演示文稿.pptx")
        }
        return candidates.map { File(dir, it) }.firstOrNull { it.exists() && it.length() > 0L }
    }

    companion object {
        const val WPS_TEMPLATE_DIR = "/sdcard/PCEngine/模板"
    }
}
