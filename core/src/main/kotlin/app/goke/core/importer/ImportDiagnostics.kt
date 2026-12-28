package app.goke.core.importer

/**
 * 结构化导入错误：由 `:core` 解析器产出，UI 层按具体类型映射为本地化文案，
 * 不向用户暴露内部错误码、原始异常消息或调试标记。
 */
sealed interface ImportError {
    data object XlsxTooLarge : ImportError

    data object NotXlsx : ImportError

    data object BadXlsx : ImportError

    data object NotIcs : ImportError

    data object EmptyCsv : ImportError

    data object MissingCourseCsvHeader : ImportError

    data object EmptyHtml : ImportError

    data object NoCourses : ImportError

    data object WakeUpInvalidFormat : ImportError

    data object WakeUpInvalidPeriods : ImportError

    data object WakeUpInvalidSettings : ImportError

    data object WakeUpInvalidCourses : ImportError

    data object WakeUpInvalidSlots : ImportError

    data object WakeUpNoCourses : ImportError

    data object UnsupportedSchema : ImportError
}

/**
 * 结构化导入警告：携带面向用户的上下文（工作表名、行号、课程名、最大周次等），
 * 由 UI 层映射为本地化文案，不含内部调试字段。
 */
sealed interface ImportWarning {
    data class MissingSheet(
        val sheetName: String,
    ) : ImportWarning

    data class MissingSheetHeader(
        val sheetName: String,
    ) : ImportWarning

    data class WeeksExceedSemester(
        val maxWeek: Int,
    ) : ImportWarning

    data class InvalidEventStartTime(
        val summary: String = "",
    ) : ImportWarning

    data object SkippedUnnamedCourse : ImportWarning

    data class SkippedInvalidWeekday(
        val courseName: String,
    ) : ImportWarning

    data class SkippedInvalidPeriod(
        val courseName: String,
    ) : ImportWarning

    data class SkippedInvalidSchedule(
        val courseName: String,
    ) : ImportWarning

    data class SkippedEmptyWeeks(
        val courseName: String,
    ) : ImportWarning

    data class CsvMissingCourseName(
        val rowNumber: Int,
    ) : ImportWarning

    data class CsvInvalidWeekday(
        val rowNumber: Int,
        val courseName: String,
        val rawValue: String,
    ) : ImportWarning

    data class CsvInvalidPeriod(
        val rowNumber: Int,
        val courseName: String,
    ) : ImportWarning

    data class CsvInvalidWeeks(
        val rowNumber: Int,
        val courseName: String,
        val rawValue: String,
    ) : ImportWarning

    data class UnparsedWeekday(
        val courseName: String,
    ) : ImportWarning

    data class UnparsedPeriod(
        val courseName: String,
    ) : ImportWarning

    data class UnparsedWeeks(
        val courseName: String,
    ) : ImportWarning

    data object SkippedUnlinkedException : ImportWarning

    data object SkippedInvalidExceptionWeek : ImportWarning

    data object SkippedUnknownExceptionType : ImportWarning
}
