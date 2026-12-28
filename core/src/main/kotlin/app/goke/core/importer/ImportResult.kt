package app.goke.core.importer

/** 解析器统一返回类型：成功值 + 结构化警告 + 结构化错误（不直接抛给界面）。 */
data class ImportResult<out T>(
    val value: T?,
    val warnings: List<ImportWarning> = emptyList(),
    val errors: List<ImportError> = emptyList(),
) {
    val ok: Boolean get() = value != null && errors.isEmpty()

    companion object {
        fun <T> failure(vararg errors: ImportError): ImportResult<T> = ImportResult(null, emptyList(), errors.toList())
    }
}
