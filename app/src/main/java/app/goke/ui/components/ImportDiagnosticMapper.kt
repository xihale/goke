package app.goke.ui.components

import android.content.Context
import android.content.res.Resources
import app.goke.R
import app.goke.core.importer.ImportError
import app.goke.core.importer.ImportWarning

/**
 * 将 `:core` 产出的结构化 [ImportError] 与 [ImportWarning] 映射为本地化用户文案，
 * 确保界面不暴露原始错误码、异常文本或内部调试标记。
 */
object ImportDiagnosticMapper {
    fun mapError(
        ctx: Context,
        error: ImportError,
    ): String = mapError(ctx.resources, error)

    fun mapError(
        resources: Resources,
        error: ImportError,
    ): String =
        when (error) {
            ImportError.XlsxTooLarge -> resources.getString(R.string.import_err_xlsx_too_large)
            ImportError.NotXlsx -> resources.getString(R.string.import_err_not_xlsx)
            ImportError.BadXlsx -> resources.getString(R.string.import_err_bad_xlsx)
            ImportError.NotIcs -> resources.getString(R.string.import_parse_ics_failed)
            ImportError.EmptyCsv -> resources.getString(R.string.import_err_empty_csv)
            ImportError.MissingCourseCsvHeader -> resources.getString(R.string.import_parse_csv_failed)
            ImportError.EmptyHtml -> resources.getString(R.string.import_parse_html_failed)
            ImportError.NoCourses -> resources.getString(R.string.import_err_no_courses)
            ImportError.WakeUpInvalidFormat -> resources.getString(R.string.import_parse_wakeup_failed)
            ImportError.WakeUpInvalidPeriods -> resources.getString(R.string.import_err_wakeup_periods)
            ImportError.WakeUpInvalidSettings -> resources.getString(R.string.import_err_wakeup_settings)
            ImportError.WakeUpInvalidCourses -> resources.getString(R.string.import_err_wakeup_courses)
            ImportError.WakeUpInvalidSlots -> resources.getString(R.string.import_err_wakeup_slots)
            ImportError.WakeUpNoCourses -> resources.getString(R.string.import_err_wakeup_no_courses)
            ImportError.UnsupportedSchema -> resources.getString(R.string.import_err_unsupported_schema)
        }

    fun mapErrors(
        ctx: Context,
        errors: List<ImportError>,
    ): List<String> = mapErrors(ctx.resources, errors)

    fun mapErrors(
        resources: Resources,
        errors: List<ImportError>,
    ): List<String> = errors.map { mapError(resources, it) }.distinct()

    fun mapWarning(
        ctx: Context,
        warning: ImportWarning,
        semesterTotalWeeks: Int? = null,
    ): String = mapWarning(ctx.resources, warning, semesterTotalWeeks)

    fun mapWarning(
        resources: Resources,
        warning: ImportWarning,
        semesterTotalWeeks: Int? = null,
    ): String =
        when (warning) {
            is ImportWarning.MissingSheet -> {
                val sheet = warning.sheetName.trim()
                if (sheet.isEmpty()) {
                    resources.getString(R.string.import_warn_missing_sheet_unnamed)
                } else {
                    resources.getString(R.string.import_warn_missing_sheet, sheet)
                }
            }

            is ImportWarning.MissingSheetHeader -> {
                val sheet = warning.sheetName.trim()
                if (sheet.isEmpty()) {
                    resources.getString(R.string.import_warn_missing_sheet_header_unnamed)
                } else {
                    resources.getString(R.string.import_warn_missing_sheet_header, sheet)
                }
            }

            is ImportWarning.WeeksExceedSemester -> {
                if (semesterTotalWeeks != null && semesterTotalWeeks > 0) {
                    resources.getString(R.string.import_weeks_exceed, warning.maxWeek, semesterTotalWeeks)
                } else {
                    resources.getString(R.string.import_warn_weeks_exceed_generic, warning.maxWeek)
                }
            }

            is ImportWarning.InvalidEventStartTime -> {
                val summary = warning.summary.trim()
                if (summary.isEmpty()) {
                    resources.getString(R.string.import_warn_invalid_event_start_unnamed)
                } else {
                    resources.getString(R.string.import_warn_invalid_event_start, summary)
                }
            }

            ImportWarning.SkippedUnnamedCourse -> {
                resources.getString(R.string.import_warn_skipped_unnamed_course)
            }

            is ImportWarning.SkippedInvalidWeekday -> {
                resources.getString(R.string.import_warn_skipped_invalid_weekday, warning.courseName)
            }

            is ImportWarning.SkippedInvalidPeriod -> {
                resources.getString(R.string.import_warn_skipped_invalid_period, warning.courseName)
            }

            is ImportWarning.SkippedInvalidSchedule -> {
                resources.getString(R.string.import_warn_skipped_invalid_schedule, warning.courseName)
            }

            is ImportWarning.SkippedEmptyWeeks -> {
                resources.getString(R.string.import_warn_skipped_empty_weeks, warning.courseName)
            }

            is ImportWarning.CsvMissingCourseName -> {
                resources.getString(R.string.import_warn_csv_missing_name, warning.rowNumber)
            }

            is ImportWarning.CsvInvalidWeekday -> {
                val raw = warning.rawValue.trim()
                if (raw.isEmpty()) {
                    resources.getString(R.string.import_warn_csv_invalid_weekday_blank, warning.rowNumber, warning.courseName)
                } else {
                    resources.getString(R.string.import_warn_csv_invalid_weekday, warning.rowNumber, warning.courseName, raw)
                }
            }

            is ImportWarning.CsvInvalidPeriod -> {
                resources.getString(R.string.import_warn_csv_invalid_period, warning.rowNumber, warning.courseName)
            }

            is ImportWarning.CsvInvalidWeeks -> {
                val raw = warning.rawValue.trim()
                if (raw.isEmpty()) {
                    resources.getString(R.string.import_warn_csv_invalid_weeks_blank, warning.rowNumber, warning.courseName)
                } else {
                    resources.getString(R.string.import_warn_csv_invalid_weeks, warning.rowNumber, warning.courseName, raw)
                }
            }

            is ImportWarning.UnparsedWeekday -> {
                resources.getString(R.string.import_warn_unparsed_weekday, warning.courseName)
            }

            is ImportWarning.UnparsedPeriod -> {
                resources.getString(R.string.import_warn_unparsed_period, warning.courseName)
            }

            is ImportWarning.UnparsedWeeks -> {
                resources.getString(R.string.import_warn_unparsed_weeks, warning.courseName)
            }

            ImportWarning.SkippedUnlinkedException -> {
                resources.getString(R.string.import_warn_skipped_unlinked_exception)
            }

            ImportWarning.SkippedInvalidExceptionWeek -> {
                resources.getString(R.string.import_warn_skipped_invalid_exception_week)
            }

            ImportWarning.SkippedUnknownExceptionType -> {
                resources.getString(R.string.import_warn_skipped_unknown_exception_type)
            }
        }

    fun mapWarnings(
        ctx: Context,
        warnings: List<ImportWarning>,
        excludeWeeksExceed: Boolean = false,
        semesterTotalWeeks: Int? = null,
    ): List<String> = mapWarnings(ctx.resources, warnings, excludeWeeksExceed, semesterTotalWeeks)

    fun mapWarnings(
        resources: Resources,
        warnings: List<ImportWarning>,
        excludeWeeksExceed: Boolean = false,
        semesterTotalWeeks: Int? = null,
    ): List<String> =
        warnings
            .asSequence()
            .filterNot { excludeWeeksExceed && it is ImportWarning.WeeksExceedSemester }
            .map { mapWarning(resources, it, semesterTotalWeeks) }
            .toList()
}
