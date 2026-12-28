package app.goke.ui.components

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.model.Course
import app.goke.core.model.DayScheduleOverride
import app.goke.core.model.DayScheduleOverrideMode
import app.goke.core.model.GdutPeriods
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class DayOverrideSheetTest {
    @get:Rule val rule = createComposeRule()

    private val ctx: Context
        get() = ApplicationProvider.getApplicationContext()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
        )

    private val week1Monday: LocalDate = LocalDate.of(2026, 9, 7)
    private val wedWeek1: LocalDate = LocalDate.of(2026, 9, 9) // Wednesday
    private val thuWeek1: LocalDate = LocalDate.of(2026, 9, 10) // Thursday
    private val satWeek1: LocalDate = LocalDate.of(2026, 9, 12) // Saturday (wedWeek1 + 3 days)

    private fun baseCourse(
        id: String,
        name: String,
        dayOfWeek: Int,
        startPeriod: Int = 1,
        endPeriod: Int = 2,
    ) = Course(
        id = id,
        semesterId = "sem-1",
        name = name,
        dayOfWeek = dayOfWeek,
        startPeriod = startPeriod,
        endPeriod = endPeriod,
        weeks = setOf(1),
        room = "教1-201",
    )

    @Test
    fun validationErrorRendersMintErrorBannerAndDisablesApplyButton() {
        val existingOverride =
            DayScheduleOverride(
                id = "ov-existing",
                mode = DayScheduleOverrideMode.CANCEL,
                sourceDate = wedWeek1,
                label = "国庆放假",
            )
        val sem =
            Semester(
                id = "sem-1",
                name = "2026秋",
                week1Monday = week1Monday,
                totalWeeks = 18,
                periods = GdutPeriods.default,
                dayOverrides = listOf(existingOverride),
            )
        val snap =
            Snapshot(
                semesters = listOf(sem),
                courses = listOf(baseCourse("c-wed", "高等数学", dayOfWeek = 3)),
            )

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                DayOverrideSheet(
                    visible = true,
                    semester = sem,
                    snapshot = snap,
                    initialDate = wedWeek1,
                    onApply = {},
                    onRevert = {},
                    onDismiss = {},
                )
            }
        }
        rule.waitForIdle()

        val duplicateErrText = ctx.getString(R.string.day_override_err_duplicate_source)
        rule.onNodeWithText(duplicateErrText).assertIsDisplayed()
        saveShot("day_override_sheet_error_light.png")

        val applyButton = rule.onNodeWithText(ctx.getString(R.string.day_override_apply_move))
        applyButton.performScrollTo()
        applyButton.assertIsDisplayed()
        applyButton.assertIsNotEnabled()
        applyButton.assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun siblingConflictCardActiveOverridesAndTouchTargetsRenderProperly() {
        val activeOverride =
            DayScheduleOverride(
                id = "ov-thu",
                mode = DayScheduleOverrideMode.CANCEL,
                sourceDate = thuWeek1,
                label = "校运会停课",
                includeExamsAndShifts = true,
            )
        val sem =
            Semester(
                id = "sem-1",
                name = "2026秋",
                week1Monday = week1Monday,
                totalWeeks = 18,
                periods = GdutPeriods.default,
                dayOverrides = listOf(activeOverride),
            )
        val wedCourse = baseCourse("c-wed", "高等数学", dayOfWeek = 3, startPeriod = 1, endPeriod = 2)
        val satCourse = baseCourse("c-sat", "大学物理", dayOfWeek = 6, startPeriod = 1, endPeriod = 2)
        val snap =
            Snapshot(
                semesters = listOf(sem),
                courses = listOf(wedCourse, satCourse),
            )

        var reverted: DayScheduleOverride? = null

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                DayOverrideSheet(
                    visible = true,
                    semester = sem,
                    snapshot = snap,
                    initialDate = wedWeek1,
                    onApply = {},
                    onRevert = { reverted = it },
                    onDismiss = {},
                )
            }
        }
        rule.waitForIdle()

        val previewCard = rule.onNodeWithTag("day_override_preview_card")
        previewCard.performScrollTo()
        previewCard.assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.day_override_preview_title)).assertIsDisplayed()
        rule.onNodeWithText("高等数学").assertIsDisplayed()

        val conflictCard = rule.onNodeWithTag("day_override_conflict_card")
        conflictCard.performScrollTo()
        conflictCard.assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.day_override_conflict_title, 1)).assertIsDisplayed()
        rule
            .onNodeWithText(ctx.getString(R.string.day_override_conflict_item, "高等数学", "大学物理"))
            .assertIsDisplayed()
        saveShot("day_override_sheet_conflict_light.png")

        // Verify ConflictCard is rendered as a sibling below the preview MintCard, not nested inside it.
        val previewBounds = previewCard.getUnclippedBoundsInRoot()
        val conflictBounds = conflictCard.getUnclippedBoundsInRoot()
        assertTrue(
            "Expected ConflictCard (top=${conflictBounds.top}) to sit below preview MintCard (bottom=${previewBounds.bottom})",
            conflictBounds.top >= previewBounds.bottom,
        )

        val applyButton = rule.onNodeWithText(ctx.getString(R.string.day_override_apply_move))
        applyButton.performScrollTo()
        applyButton.assertIsDisplayed()
        applyButton.assertIsEnabled()
        applyButton.assertHeightIsAtLeast(48.dp)

        val activeHeader = rule.onNodeWithText(ctx.getString(R.string.day_override_active_title, 1))
        activeHeader.performScrollTo()
        activeHeader.assertIsDisplayed()

        val revertButton = rule.onNodeWithText(ctx.getString(R.string.day_override_revert_action))
        revertButton.performScrollTo()
        revertButton.assertIsDisplayed()
        revertButton.assertHeightIsAtLeast(48.dp)
        saveShot("day_override_sheet_active_light.png")
        revertButton.performClick()
        rule.waitForIdle()

        assertEquals(activeOverride, reverted)
    }

    @Test
    fun weekendTargetShowsAutoExpandNoticeOnlyWhenWeekendsHiddenAndMoveMode() {
        val sem =
            Semester(
                id = "sem-1",
                name = "2026秋",
                week1Monday = week1Monday,
                totalWeeks = 18,
                periods = GdutPeriods.default,
            )
        val snap =
            Snapshot(
                semesters = listOf(sem),
                courses = listOf(baseCourse("c-wed", "高等数学", dayOfWeek = 3)),
            )

        // wedWeek1 + 3 days = satWeek1 (Saturday), so default targetDate falls on a weekend.
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                DayOverrideSheet(
                    visible = true,
                    semester = sem,
                    snapshot = snap,
                    initialDate = wedWeek1,
                    weekendsHidden = true,
                    onApply = {},
                    onRevert = {},
                    onDismiss = {},
                )
            }
        }
        rule.waitForIdle()

        val noticeNode = rule.onNodeWithTag("day_override_weekend_notice")
        noticeNode.performScrollTo()
        noticeNode.assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.day_override_weekend_auto_expand_notice)).assertIsDisplayed()
        saveShot("day_override_sheet_weekend_notice_light.png")

        // Switching to CANCEL mode hides the weekend auto-expand notice.
        val cancelTab = rule.onNodeWithText(ctx.getString(R.string.day_override_mode_cancel))
        cancelTab.performScrollTo()
        cancelTab.performClick()
        rule.waitForIdle()

        assertTrue(
            rule
                .onAllNodes(
                    androidx.compose.ui.test
                        .hasTestTag("day_override_weekend_notice"),
                ).fetchSemanticsNodes()
                .isEmpty(),
        )
    }

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/shots").apply { mkdirs() }
        val file = File(dir, name)
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.exists() && file.length() > 5_000L)
    }
}
