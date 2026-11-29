package app.goke.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.goke.SmokeTestApp
import app.goke.core.model.Course
import app.goke.core.model.EventKind
import app.goke.core.model.GdutPeriods
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.data.Settings
import app.goke.ui.components.ProvideMintModalScope
import app.goke.ui.screens.ExamsContent
import app.goke.ui.theme.GokeTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class ExamsScreenTest {
    @get:Rule val rule = createComposeRule()

    private val sem =
        Semester(
            id = "sem1",
            name = "2026 秋",
            week1Monday = LocalDate.of(2026, 8, 31),
            totalWeeks = 20,
            periods = GdutPeriods.default,
            isCurrent = true,
        )

    private val sampleSnap =
        Snapshot(
            semesters = listOf(sem),
            courses =
                listOf(
                    // Past exam: 2026-08-31 14:00-16:00
                    Course(
                        id = "ex-past",
                        semesterId = sem.id,
                        name = "考试：高等数学",
                        room = "教3-201",
                        dayOfWeek = 1,
                        startPeriod = 5,
                        endPeriod = 6,
                        weeks = setOf(1),
                        note = "座位号 8",
                        kind = EventKind.EXAM,
                        startTime = LocalTime.of(14, 0),
                        endTime = LocalTime.of(16, 0),
                    ),
                    // Upcoming exam: 2026-09-14 09:00-11:00 (4 days after 2026-09-10)
                    Course(
                        id = "ex-next",
                        semesterId = sem.id,
                        name = "考试：数据结构",
                        room = "教5-103",
                        dayOfWeek = 1,
                        startPeriod = 1,
                        endPeriod = 2,
                        weeks = setOf(3),
                        note = "座位号 15",
                        kind = EventKind.EXAM,
                        startTime = LocalTime.of(9, 0),
                        endTime = LocalTime.of(11, 0),
                    ),
                ),
        )

    @Test
    fun finishedCollapsedByDefaultAndManualDeferralMovesExamToDeferredSection() {
        var manualDeferred by mutableStateOf(emptySet<String>())
        val now = LocalDateTime.of(2026, 9, 10, 10, 0)

        rule.setContent {
            GokeTheme(settings = Settings()) {
                ProvideMintModalScope {
                    ExamsContent(
                        snap = sampleSnap,
                        now = now,
                        loggedIn = true,
                        busy = false,
                        grades = emptyList(),
                        manualDeferredKeys = manualDeferred,
                        dismissedAutoDeferredKeys = emptySet(),
                        onBack = {},
                        onSync = {},
                        onOpenJxfw = {},
                        onToggleDeferred = { entry ->
                            manualDeferred =
                                if (entry.isDeferred) {
                                    manualDeferred - entry.key
                                } else {
                                    manualDeferred + entry.key
                                }
                        },
                        onEditExam = {},
                    )
                }
            }
        }

        // Upcoming visible, finished collapsed by default
        rule.onNodeWithText("距下场考试").assertIsDisplayed()
        rule.onNodeWithText("4 天").assertIsDisplayed()
        rule.onNodeWithText("数据结构").assertIsDisplayed()
        rule.onNodeWithText("已考完").assertIsDisplayed()
        rule.onNodeWithText("高等数学").assertDoesNotExist()

        // Expand finished section -> 高等数学 becomes visible
        rule.onNodeWithText("已考完").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("高等数学").assertIsDisplayed()

        // Tap 高等数学 -> mark deferred -> moves to 缓考 · 1
        rule.onNodeWithText("高等数学").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("标记缓考").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("缓考 · 1").assertIsDisplayed()
        rule.onNodeWithText("高等数学").assertIsDisplayed()
    }
}
