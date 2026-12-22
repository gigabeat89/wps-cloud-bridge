package th.gigabeat.wpscloudbridge.domain.model

enum class FileSortField(val label: String) {
    NAME("ชื่อ"),
    MODIFIED("แก้ไขล่าสุด"),
    TYPE("ประเภท"),
    SIZE("ขนาด")
}

data class SortRule(
    val field: FileSortField,
    val ascending: Boolean = field == FileSortField.NAME || field == FileSortField.TYPE
)

data class FileOrder(val rules: List<SortRule>) {
    constructor(field: FileSortField = FileSortField.MODIFIED, ascending: Boolean = SortRule(field).ascending) :
        this(listOf(SortRule(field, ascending)))

    init {
        require(rules.isNotEmpty() && rules.distinctBy { it.field }.size == rules.size)
    }

    // A column tap reverses its current level, or replaces the primary field.
    fun select(next: FileSortField): FileOrder {
        if (rules.none { it.field == next }) return FileOrder(listOf(SortRule(next)) + rules.drop(1))
        return FileOrder(rules.map { if (it.field == next) it.copy(ascending = !it.ascending) else it })
    }
}
