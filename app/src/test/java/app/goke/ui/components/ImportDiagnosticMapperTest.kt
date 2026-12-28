package app.goke.ui.components

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.importer.ImportError
import app.goke.core.importer.ImportWarning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class ImportDiagnosticMapperTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    private val forbiddenTokens =
        listOf(
            "xlsx_too_large",
            "not_xlsx",
            "bad_xlsx",
            "no_courses",
            "not_ics",
            "empty_csv",
            "missing_course_csv_header",
            "empty_html",
            "wakeup_",
            "unsupported_schema",
            "weeks_exceed",
            "missing_sheet",
            "no_header",
            "DTSTART",
            "id=",
            "day=",
            "courseIndex=",
            "week=",
            "Exception",
        )

    private fun assertCleanLocalizedCopy(text: String) {
        assertTrue("Expected non-blank localized copy, got '$text'", text.isNotBlank())
        for (token in forbiddenTokens) {
            assertFalse("Copy '$text' must not expose internal token '$token'", text.contains(token))
        }
    }

    @Test
    fun mapsEveryImportErrorToCleanLocalizedCopy() {
        val allErrors =
            listOf(
                ImportError.XlsxTooLarge,
                ImportError.NotXlsx,
                ImportError.BadXlsx,
                ImportError.NotIcs,
                ImportError.EmptyCsv,
                ImportError.MissingCourseCsvHeader,
                ImportError.EmptyHtml,
                ImportError.NoCourses,
                ImportError.WakeUpInvalidFormat,
                ImportError.WakeUpInvalidPeriods,
                ImportError.WakeUpInvalidSettings,
                ImportError.WakeUpInvalidCourses,
                ImportError.WakeUpInvalidSlots,
                ImportError.WakeUpNoCourses,
                ImportError.UnsupportedSchema,
            )

        for (error in allErrors) {
            val mapped = ImportDiagnosticMapper.mapError(ctx, error)
            assertCleanLocalizedCopy(mapped)
        }

        assertEquals(ctx.getString(R.string.import_err_xlsx_too_large), ImportDiagnosticMapper.mapError(ctx, ImportError.XlsxTooLarge))
        assertEquals(ctx.getString(R.string.import_err_not_xlsx), ImportDiagnosticMapper.mapError(ctx, ImportError.NotXlsx))
        assertEquals(ctx.getString(R.string.import_err_bad_xlsx), ImportDiagnosticMapper.mapError(ctx, ImportError.BadXlsx))
        assertEquals(ctx.getString(R.string.import_err_no_courses), ImportDiagnosticMapper.mapError(ctx, ImportError.NoCourses))
        assertEquals(
            listOf(ctx.getString(R.string.import_err_no_courses)),
            ImportDiagnosticMapper.mapErrors(ctx, listOf(ImportError.NoCourses, ImportError.NoCourses)),
        )
    }

    @Test
    fun mapsEveryImportWarningToCleanLocalizedCopy() {
        val allWarnings =
            listOf(
                ImportWarning.MissingSheet("第1周"),
                ImportWarning.MissingSheet(""),
                ImportWarning.MissingSheetHeader("封面"),
                ImportWarning.MissingSheetHeader("   "),
                ImportWarning.WeeksExceedSemester(24),
                ImportWarning.InvalidEventStartTime("高等数学"),
                ImportWarning.InvalidEventStartTime(""),
                ImportWarning.SkippedUnnamedCourse,
                ImportWarning.SkippedInvalidWeekday("线性代数"),
                ImportWarning.SkippedInvalidPeriod("大学物理"),
                ImportWarning.SkippedInvalidSchedule("数据结构"),
                ImportWarning.SkippedEmptyWeeks("操作系统"),
                ImportWarning.CsvMissingCourseName(2),
                ImportWarning.CsvInvalidWeekday(3, "概率论", "星期八"),
                ImportWarning.CsvInvalidWeekday(3, "概率论", ""),
                ImportWarning.CsvInvalidPeriod(4, "英语"),
                ImportWarning.CsvInvalidWeeks(5, "毛概", "无效周数"),
                ImportWarning.CsvInvalidWeeks(5, "毛概", ""),
                ImportWarning.UnparsedWeekday("离散数学"),
                ImportWarning.UnparsedPeriod("编译原理"),
                ImportWarning.UnparsedWeeks("计算机网络"),
                ImportWarning.SkippedUnlinkedException,
                ImportWarning.SkippedInvalidExceptionWeek,
                ImportWarning.SkippedUnknownExceptionType,
            )

        for (warning in allWarnings) {
            val mapped = ImportDiagnosticMapper.mapWarning(ctx, warning)
            assertCleanLocalizedCopy(mapped)
        }

        val withSemesterWeeks = ImportDiagnosticMapper.mapWarning(ctx, ImportWarning.WeeksExceedSemester(24), semesterTotalWeeks = 18)
        assertEquals(ctx.getString(R.string.import_weeks_exceed, 24, 18), withSemesterWeeks)
    }

    @Test
    fun excludeWeeksExceedDeduplicatesWeekOverflowWarning() {
        val warnings =
            listOf(
                ImportWarning.MissingSheetHeader("封面"),
                ImportWarning.WeeksExceedSemester(24),
                ImportWarning.SkippedEmptyWeeks("高等数学"),
            )

        val deduped = ImportDiagnosticMapper.mapWarnings(ctx, warnings, excludeWeeksExceed = true)
        assertEquals(2, deduped.size)
        assertTrue(deduped.any { it.contains("封面") })
        assertTrue(deduped.any { it.contains("高等数学") })

        val kept = ImportDiagnosticMapper.mapWarnings(ctx, warnings, excludeWeeksExceed = false, semesterTotalWeeks = 20)
        assertEquals(3, kept.size)
        assertTrue(kept.any { it == ctx.getString(R.string.import_weeks_exceed, 24, 20) })
    }
}
