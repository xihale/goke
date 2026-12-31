package app.goke.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintProgressIndicator
import app.goke.ui.components.MintScreen
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalReduceMotion
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class MintScreenRefreshTest {
    @get:Rule val rule = createComposeRule()

    private val testSettings =
        Settings(
            darkMode = DarkMode.LIGHT,
            themeSource = ThemeSource.CUSTOM,
        )

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val tmpFile = File("/tmp/$name.png")
        tmpFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected non-empty screenshot $name", tmpFile.exists() && tmpFile.length() > 1_000L)
    }

    @Test
    fun mintScreenWithoutOnRefreshOmitsTopBarRefreshButton() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        rule.setContent {
            GokeTheme(settings = testSettings) {
                MintScreen(title = "Static", onBack = {}) {
                    Text("Body")
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithContentDescription(app.getString(R.string.refresh)).assertDoesNotExist()
    }

    @Test
    fun mintScreenTopBarRefreshTriggersAndDisablesWhileBusyOrDisabled() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val refreshCd = app.getString(R.string.refresh)
        var refreshCount = 0
        var isRefreshing by mutableStateOf(false)
        var refreshEnabled by mutableStateOf(true)

        rule.setContent {
            GokeTheme(settings = testSettings) {
                MintScreen(
                    title = "Grades",
                    onBack = {},
                    onRefresh = { refreshCount++ },
                    isRefreshing = isRefreshing,
                    refreshEnabled = refreshEnabled,
                ) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(5) { idx ->
                            MintCard(modifier = Modifier.fillMaxWidth()) {
                                Text("Course #${idx + 1}", modifier = Modifier.padding(4.dp))
                            }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()

        val refreshNode = rule.onNodeWithContentDescription(refreshCd)
        refreshNode.assertIsDisplayed()
        refreshNode.assertIsEnabled()
        refreshNode.assertTouchHeightIsEqualTo(48.dp)
        saveShot("mint_screen_refresh_idle")

        refreshNode.performClick()
        rule.waitForIdle()
        assertEquals(1, refreshCount)

        isRefreshing = true
        rule.waitForIdle()
        refreshNode.assertIsNotEnabled()
        saveShot("mint_screen_refresh_busy")

        refreshNode.performClick()
        rule.waitForIdle()
        assertEquals(1, refreshCount)

        isRefreshing = false
        refreshEnabled = false
        rule.waitForIdle()
        refreshNode.assertIsNotEnabled()
        refreshNode.performClick()
        rule.waitForIdle()
        assertEquals(1, refreshCount)
    }

    @Test
    fun mintScreenPullToRefreshTriggersWhenIdleAndBlocksWhenDisabledOrBusy() {
        var refreshCount = 0
        var isRefreshing by mutableStateOf(false)
        var refreshEnabled by mutableStateOf(true)

        rule.setContent {
            GokeTheme(settings = testSettings) {
                MintScreen(
                    title = "Notices",
                    onBack = {},
                    onRefresh = { refreshCount++ },
                    isRefreshing = isRefreshing,
                    refreshEnabled = refreshEnabled,
                ) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().testTag("refresh-list"),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(10) { idx ->
                            Text("Item $idx", modifier = Modifier.padding(vertical = 8.dp))
                        }
                    }
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithTag("refresh-list").performTouchInput {
            swipeDown(startY = 100f, endY = 900f)
        }
        rule.waitForIdle()
        assertEquals(1, refreshCount)

        refreshEnabled = false
        rule.waitForIdle()
        rule.onNodeWithTag("refresh-list").performTouchInput {
            swipeDown(startY = 100f, endY = 900f)
        }
        rule.waitForIdle()
        assertEquals(1, refreshCount)

        refreshEnabled = true
        isRefreshing = true
        rule.waitForIdle()
        rule.onNodeWithTag("refresh-list").performTouchInput {
            swipeDown(startY = 100f, endY = 900f)
        }
        rule.waitForIdle()
        assertEquals(1, refreshCount)
    }

    @Test
    fun mintProgressIndicatorPreservesSizeAndSemanticsUnderNormalAndReducedMotion() {
        var reduceMotion by mutableStateOf(false)
        val indeterminateMatcher =
            SemanticsMatcher.expectValue(
                SemanticsProperties.ProgressBarRangeInfo,
                ProgressBarRangeInfo.Indeterminate,
            )

        rule.setContent {
            GokeTheme(settings = testSettings) {
                CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
                    MintProgressIndicator(
                        modifier = Modifier.size(24.dp).testTag("mint-progress"),
                        strokeWidth = 2.dp,
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithTag("mint-progress").assertIsDisplayed()
        rule.onNodeWithTag("mint-progress").assertWidthIsEqualTo(24.dp)
        rule.onNodeWithTag("mint-progress").assertHeightIsEqualTo(24.dp)
        rule.onAllNodes(indeterminateMatcher).assertCountEquals(1)

        reduceMotion = true
        rule.waitForIdle()

        rule.onNodeWithTag("mint-progress").assertIsDisplayed()
        rule.onNodeWithTag("mint-progress").assertWidthIsEqualTo(24.dp)
        rule.onNodeWithTag("mint-progress").assertHeightIsEqualTo(24.dp)
        rule.onAllNodes(indeterminateMatcher).assertCountEquals(1)
    }

    @Test
    fun mintScreenReducedMotionRendersStaticRefreshChromeAndIndicator() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val refreshCd = app.getString(R.string.refresh)
        var isRefreshing by mutableStateOf(false)
        val indeterminateMatcher =
            SemanticsMatcher.expectValue(
                SemanticsProperties.ProgressBarRangeInfo,
                ProgressBarRangeInfo.Indeterminate,
            )

        rule.setContent {
            GokeTheme(settings = testSettings) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    MintScreen(
                        title = "Grades",
                        onBack = {},
                        onRefresh = {},
                        isRefreshing = isRefreshing,
                    ) {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(5) { idx ->
                                MintCard(modifier = Modifier.fillMaxWidth()) {
                                    Text("Course #${idx + 1}", modifier = Modifier.padding(4.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()

        val refreshNode = rule.onNodeWithContentDescription(refreshCd)
        refreshNode.assertIsDisplayed()
        refreshNode.assertIsEnabled()
        refreshNode.assertTouchHeightIsEqualTo(48.dp)
        rule.onAllNodes(indeterminateMatcher).assertCountEquals(0)

        isRefreshing = true
        rule.waitForIdle()
        refreshNode.assertIsNotEnabled()
        // Only MintRefreshAction renders the static MintProgressIndicator while refreshing (no duplicate floating spinner).
        rule.onAllNodes(indeterminateMatcher).assertCountEquals(1)
        saveShot("mint_screen_refresh_reduced_motion_busy")
    }

    @Test
    fun mintScreenPreservesChildStateAndScrollWhenRefreshEnabledToggles() {
        var refreshEnabled by mutableStateOf(true)
        var latestFirstVisibleItem = 0

        rule.setContent {
            GokeTheme(settings = testSettings) {
                MintScreen(
                    title = "Evaluation",
                    onBack = {},
                    onRefresh = {},
                    refreshEnabled = refreshEnabled,
                ) {
                    var localCount by remember { mutableIntStateOf(0) }
                    val listState = rememberLazyListState()
                    val scope = rememberCoroutineScope()
                    latestFirstVisibleItem = listState.firstVisibleItemIndex

                    Column(modifier = Modifier.fillMaxSize()) {
                        Button(
                            onClick = { localCount++ },
                            modifier = Modifier.testTag("inc-btn"),
                        ) {
                            Text("Count: $localCount")
                        }
                        Button(
                            onClick = { scope.launch { listState.scrollToItem(8) } },
                            modifier = Modifier.testTag("scroll-btn"),
                        ) {
                            Text("Scroll")
                        }
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(30) { idx ->
                                Text("Row $idx", modifier = Modifier.padding(16.dp))
                            }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithTag("inc-btn").performClick()
        rule.onNodeWithTag("inc-btn").performClick()
        rule.onNodeWithTag("scroll-btn").performClick()
        rule.waitForIdle()

        rule.onNodeWithText("Count: 2").assertIsDisplayed()
        assertEquals(8, latestFirstVisibleItem)

        refreshEnabled = false
        rule.waitForIdle()
        rule.onNodeWithText("Count: 2").assertIsDisplayed()
        assertEquals(8, latestFirstVisibleItem)

        refreshEnabled = true
        rule.waitForIdle()
        rule.onNodeWithText("Count: 2").assertIsDisplayed()
        assertEquals(8, latestFirstVisibleItem)
    }
}
