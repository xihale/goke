package app.goke.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Semester
import app.goke.core.model.Source
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.ui.screens.TimetableScreen
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w600dp-h860dp-xhdpi", application = SmokeTestApp::class)
class TimetableTopBarLayoutTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun weekAndDateFitWhenReturnButtonIsVisible() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val monday = LocalDate.now().with(DayOfWeek.MONDAY)
        val sem = Semester(id = "semester", name = "Test", week1Monday = monday.minusWeeks(16), totalWeeks = 20, isCurrent = true)
        runBlocking {
            app.repo.ready.first { it }
            app.repo.commit(ChangeSet("semester", "seed", Source.MANUAL, 1L, listOf(Change.Add(sem))))
        }
        val start = monday.plusWeeks(1)
        val end = start.plusDays(6)
        val nav = Nav(initialTab = Tab.TIMETABLE).apply { focusDate = start }
        val actions = Actions(app, app.scope, nav)
        val viewport = mutableStateOf(392 to 1f)
        rule.setContent {
            val (width, scale) = viewport.value
            GokeTheme(Settings(darkMode = if (width == 392) DarkMode.DARK else DarkMode.LIGHT)) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalDensity provides Density(LocalDensity.current.density, scale),
                ) {
                    Surface(Modifier.widthIn(max = width.dp)) { TimetableScreen() }
                }
            }
        }
        val week = app.getString(R.string.week_n, 18)
        val dates = app.getString(R.string.fmt_range_md, start.monthValue, start.dayOfMonth, end.monthValue, end.dayOfMonth)
        val back = app.getString(R.string.back_to_this_week)
        for (size in listOf(392 to 1f, 360 to 1f, 430 to 1f, 320 to 1.5f, 260 to 1f, 600 to 1.2f, 260 to 2f)) {
            rule.runOnIdle { viewport.value = size }
            rule.waitForIdle()
            val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
            val dir = File("build/shots").apply { mkdirs() }
            File(dir, "timetable_toolbar_${size.first}_${size.second}.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            for (text in listOf(week, dates)) {
                val layouts = mutableListOf<TextLayoutResult>()
                rule
                    .onNodeWithText(text, useUnmergedTree = true)
                    .assertIsDisplayed()
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                val line = layouts.single()
                assertFalse("$text ellipsized at $size", line.isLineEllipsized(0))
                assertEquals("$text truncated at $size", text.length, line.getLineEnd(0, visibleEnd = true))
            }
            if (size.second < 2f) {
                rule.onNode(hasText(back) or hasContentDescription(back)).assertIsDisplayed()
            }
        }
        rule.onNodeWithContentDescription(app.getString(R.string.more_options)).performClick()
        rule.onNodeWithText(app.getString(R.string.global_search_open)).assertIsDisplayed()
        rule.onNodeWithText(back).performClick()
        rule.onNodeWithText(app.getString(R.string.week_n, 17)).assertIsDisplayed()
    }
}
