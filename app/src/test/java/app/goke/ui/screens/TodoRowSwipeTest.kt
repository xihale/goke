package app.goke.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import app.goke.SmokeTestApp
import app.goke.core.model.Task
import app.goke.data.Settings
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class TodoRowSwipeTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun sampleTask(
        id: String = "task-1",
        title: String = "Review Physics Notes",
        done: Boolean = false,
    ) = Task(id = id, title = title, done = done, updatedAt = 1L)

    @Test
    fun swipeStartToEndAndEndToStartWithDefaultDirection() {
        val task = sampleTask()
        val toggled = mutableListOf<Pair<String, Boolean>>()
        val rescheduled = mutableListOf<String>()
        val haptics = mutableListOf<HapticFeedbackType>()

        rule.setContent {
            GokeTheme(Settings()) {
                CompositionLocalProvider(
                    LocalHapticFeedback provides
                        object : HapticFeedback {
                            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                                haptics += hapticFeedbackType
                            }
                        },
                ) {
                    TodoRow(
                        model = TodoRowModel(task = task),
                        swipeEnabled = true,
                        selectMode = false,
                        swapSwipe = false,
                        onToggle = { t, done -> toggled += t.id to done },
                        onClick = {},
                        onSwipeLeft = { t -> rescheduled += t.id },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(task.title).performTouchInput { swipeRight() }
        rule.waitForIdle()

        assertEquals(listOf(task.id to true), toggled)
        assertEquals(emptyList<String>(), rescheduled)
        assertEquals(emptyList<HapticFeedbackType>(), haptics)
        rule.onNodeWithText(task.title).assertIsDisplayed()

        rule.onNodeWithText(task.title).performTouchInput { swipeLeft() }
        rule.waitForIdle()

        assertEquals(listOf(task.id to true), toggled)
        assertEquals(listOf(task.id), rescheduled)
        assertEquals(listOf(HapticFeedbackType.Confirm), haptics)
        rule.onNodeWithText(task.title).assertIsDisplayed()
    }

    @Test
    fun swipeStartToEndAndEndToStartWithSwappedDirection() {
        val task = sampleTask(id = "task-2", title = "Submit Lab Report")
        val toggled = mutableListOf<Pair<String, Boolean>>()
        val rescheduled = mutableListOf<String>()
        val haptics = mutableListOf<HapticFeedbackType>()

        rule.setContent {
            GokeTheme(Settings()) {
                CompositionLocalProvider(
                    LocalHapticFeedback provides
                        object : HapticFeedback {
                            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                                haptics += hapticFeedbackType
                            }
                        },
                ) {
                    TodoRow(
                        model = TodoRowModel(task = task),
                        swipeEnabled = true,
                        selectMode = false,
                        swapSwipe = true,
                        onToggle = { t, done -> toggled += t.id to done },
                        onClick = {},
                        onSwipeLeft = { t -> rescheduled += t.id },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(task.title).performTouchInput { swipeRight() }
        rule.waitForIdle()

        assertEquals(emptyList<Pair<String, Boolean>>(), toggled)
        assertEquals(listOf(task.id), rescheduled)
        assertEquals(listOf(HapticFeedbackType.Confirm), haptics)
        rule.onNodeWithText(task.title).assertIsDisplayed()

        rule.onNodeWithText(task.title).performTouchInput { swipeLeft() }
        rule.waitForIdle()

        assertEquals(listOf(task.id to true), toggled)
        assertEquals(listOf(task.id), rescheduled)
        assertEquals(listOf(HapticFeedbackType.Confirm), haptics)
        rule.onNodeWithText(task.title).assertIsDisplayed()
    }
}
