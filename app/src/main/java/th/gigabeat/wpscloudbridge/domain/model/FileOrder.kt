package th.gigabeat.wpscloudbridge.domain.model

enum class FileSortField(val label: String) {
    NAME("ชื่อ"),
    MODIFIED("แก้ไขล่าสุด"),
    TYPE("ประเภท"),
    SIZE("ขนาด")
}

data class FileOrder(
    val field: FileSortField = FileSortField.MODIFIED,
    val ascending: Boolean = field == FileSortField.NAME || field == FileSortField.TYPE
) {
    fun select(next: FileSortField): FileOrder =
        if (field == next) copy(ascending = !ascending) else FileOrder(next)
}
