package app.goke.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.goke.SmokeTestApp
import app.goke.core.model.Snapshot
import app.goke.core.model.TaskList
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemePaletteStyle
import app.goke.data.ThemeSource
import app.goke.ui.screens.BulkBar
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class UnifiedPrimitivesShotsTest {
    @get:Rule val rule = createComposeRule()

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/shots").apply { mkdirs() }
        val file = File(dir, "$name.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected non-empty screenshot $name", file.exists() && file.length() > 10_000L)
    }

    @Test
    fun mintSearchBarSupportsInputClearSubmitAnd48dpTargets() {
        var submitted = 0
        var cleared = 0
        rule.setContent {
            GokeTheme(settings = Settings(darkMode = DarkMode.LIGHT, themeSource = ThemeSource.DYNAMIC)) {
                var query by remember { mutableStateOf("") }
                Surface {
                    MintSearchBar(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = "Search courses",
                        contentDescription = "Course search",
                        clearContentDescription = "Clear search",
                        onClear = {
                            cleared++
                            query = ""
                        },
                        onSearch = { submitted++ },
                        submitContentDescription = "Submit search",
                        inputTestTag = "settings_search_input",
                        clearTestTag = "settings_search_clear",
                    )
                }
            }
        }

        rule.onNodeWithTag("settings_search_input").assertIsDisplayed().performTextInput("Algorithms")
        rule.waitForIdle()

        rule
            .onNodeWithTag("settings_search_clear")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        rule
            .onNodeWithContentDescription("Submit search")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, submitted)

        rule.onNodeWithTag("settings_search_clear").performClick()
        assertEquals(1, cleared)
    }

    @Test
    fun mintSearchBarDisablesSubmitButtonAndBlocksImeSearchWhenSubmitDisabled() {
        var submitted = 0
        val submitEnabled = mutableStateOf(false)
        rule.setContent {
            GokeTheme(settings = Settings(darkMode = DarkMode.LIGHT, themeSource = ThemeSource.DYNAMIC)) {
                var query by remember { mutableStateOf("Robotics") }
                Surface {
                    MintSearchBar(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = "Search activities",
                        clearContentDescription = "Clear search",
                        onSearch = { submitted++ },
                        submitContentDescription = "Submit search",
                        submitEnabled = submitEnabled.value,
                        inputTestTag = "erke_search_input",
                    )
                }
            }
        }

        rule
            .onNodeWithContentDescription("Submit search")
            .assertIsDisplayed()
            .assertIsNotEnabled()
            .performClick()
        rule.onNodeWithTag("erke_search_input").performImeAction()
        rule.waitForIdle()
        assertEquals(0, submitted)

        submitEnabled.value = true
        rule.waitForIdle()

        rule
            .onNodeWithContentDescription("Submit search")
            .assertIsEnabled()
            .performClick()
        rule.onNodeWithTag("erke_search_input").performImeAction()
        rule.waitForIdle()
        assertEquals(2, submitted)
    }

    @Test
    fun tonalFieldInlineModeSubmitsOnImeDoneAndTrailingButton() {
        val added = mutableListOf<String>()
        rule.setContent {
            GokeTheme(settings = Settings(darkMode = DarkMode.LIGHT, themeSource = ThemeSource.DYNAMIC)) {
                var text by remember { mutableStateOf("") }

                fun submit() {
                    if (text.isNotBlank()) {
                        added += text
                        text = ""
                    }
                }
                Surface {
                    TonalField(
                        label = "Subtask",
                        value = text,
                        onChange = { text = it },
                        placeholder = "Add subtask",
                        singleLine = true,
                        imeAction = ImeAction.Done,
                        onImeAction = { submit() },
                        containerColor = Color.Transparent,
                        trailingContent = {
                            IconButton(
                                onClick = { submit() },
                                enabled = text.isNotBlank(),
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(Icons.Rounded.Add, "Add")
                            }
                        },
                    )
                }
            }
        }

        rule.onNodeWithContentDescription("Subtask").performTextInput("Read chapter 3")
        rule.onNodeWithContentDescription("Subtask").performImeAction()
        rule.waitForIdle()
        assertEquals(listOf("Read chapter 3"), added)
    }

    @Test
    fun bulkBarHoldDragMenuAllowsNullableSelectedAndSelectsOption() {
        var pickedList: String? = "unset"
        var pickedPriority = -1
        val snap =
            Snapshot(
                lists = listOf(TaskList("l1", "Study", sort = 0), TaskList("l2", "Life", sort = 1)),
            )
        rule.setContent {
            GokeTheme(settings = Settings(darkMode = DarkMode.LIGHT, themeSource = ThemeSource.DYNAMIC)) {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.fillMaxSize().padding(16.dp),
                        verticalArrangement = Arrangement.Bottom,
                    ) {
                        BulkBar(
                            snap = snap,
                            onReschedule = {},
                            onList = { pickedList = it },
                            onPriority = { pickedPriority = it },
                            onDone = {},
                            onDelete = {},
                        )
                    }
                }
            }
        }

        rule.onNodeWithText("清单").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Study").assertIsDisplayed().performClick()
        rule.waitForIdle()
        assertEquals("l1", pickedList)

        rule.onNodeWithText("优先级").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("高").assertIsDisplayed().performClick()
        rule.waitForIdle()
        assertEquals(3, pickedPriority)
    }

    @Test
    fun holdDragMenuExposesButtonSemanticsAndHandlesOnClickAction() {
        var menuOpen = false
        var tapped = 0
        rule.setContent {
            GokeTheme(settings = Settings(darkMode = DarkMode.LIGHT, themeSource = ThemeSource.DYNAMIC)) {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.fillMaxSize().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        HoldDragMenu(
                            options = listOf(HoldDragOption("a", "Option A"), HoldDragOption("b", "Option B")),
                            selected = "a",
                            onSelect = {},
                            onOpenChange = { menuOpen = it },
                        ) {
                            Box(
                                Modifier
                                    .size(48.dp)
                                    .semantics { contentDescription = "Menu trigger" },
                            )
                        }
                        HoldDragMenu(
                            options = listOf(HoldDragOption("x", "Option X")),
                            selected = null,
                            onSelect = {},
                            onTap = { tapped++ },
                        ) {
                            Box(
                                Modifier
                                    .size(48.dp)
                                    .semantics { contentDescription = "Tap trigger" },
                            )
                        }
                    }
                }
            }
        }

        val menuNode = rule.onNodeWithContentDescription("Menu trigger")
        menuNode
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick))
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        assertTrue("Expected HoldDragMenu to open on accessibility click", menuOpen)
        rule.onNodeWithText("Option A").assertIsDisplayed()

        menuNode.performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        assertEquals(false, menuOpen)

        val tapNode = rule.onNodeWithContentDescription("Tap trigger")
        tapNode
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick))
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        assertEquals(1, tapped)
    }

    @Test
    fun renderLightDarkAndMonetUnifiedPrimitivesScreenshots() {
        val configs =
            listOf(
                "unified_primitives_light" to Settings(darkMode = DarkMode.LIGHT, themeSource = ThemeSource.DYNAMIC),
                "unified_primitives_dark" to Settings(darkMode = DarkMode.DARK, themeSource = ThemeSource.DYNAMIC),
                "unified_primitives_monet" to
                    Settings(
                        darkMode = DarkMode.LIGHT,
                        themeSource = ThemeSource.CUSTOM,
                        seedColor = 0xFF6750A4.toInt(),
                        paletteStyle = ThemePaletteStyle.EXPRESSIVE,
                    ),
            )
        val activeIdx = mutableIntStateOf(0)
        rule.setContent {
            val (_, settings) = configs[activeIdx.intValue]
            GokeTheme(settings = settings) {
                UnifiedPrimitivesGallery()
            }
        }
        configs.forEachIndexed { idx, (shotName, _) ->
            activeIdx.intValue = idx
            rule.waitForIdle()
            saveShot(shotName)
        }
    }
}

@Composable
private fun UnifiedPrimitivesGallery() {
    var query by remember { mutableStateOf("Algorithms") }
    var shareCode by remember { mutableStateOf("GOKE-2026") }
    var subtask by remember { mutableStateOf("") }
    var selectedTab by remember { mutableStateOf("2026-1") }
    var selectedInterval by remember { mutableStateOf("Daily") }
    val snap = remember { Snapshot(lists = listOf(TaskList("l1", "Study", sort = 0))) }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            MintSearchBar(
                value = query,
                onValueChange = { query = it },
                placeholder = "Search courses",
                clearContentDescription = "Clear",
                onSearch = {},
                submitContentDescription = "Search",
            )
            InlineTabStrip(
                options = listOf("all" to "All", "2026-1" to "2026 Spring", "2025-2" to "2025 Fall"),
                selected = selectedTab,
                onSelect = { selectedTab = it },
                contentPadding = PaddingValues(0.dp),
            )
            MintCard {
                TonalField(
                    label = "Share code",
                    value = shareCode,
                    onChange = { shareCode = it },
                    placeholder = "Paste share code",
                    imeAction = ImeAction.Done,
                    onImeAction = {},
                )
                TonalField(
                    label = "",
                    value = subtask,
                    onChange = { subtask = it },
                    placeholder = "Add subtask",
                    imeAction = ImeAction.Done,
                    onImeAction = {},
                    containerColor = Color.Transparent,
                    textStyle = MaterialTheme.typography.bodyMedium,
                    trailingContent = {
                        IconButton(onClick = {}, enabled = false, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Rounded.Add, "Add")
                        }
                    },
                )
            }
            MintCard {
                FlatOptionGroup(
                    options = listOf("Off" to "Off", "Daily" to "Daily", "Weekly" to "Weekly"),
                    selected = selectedInterval,
                    onSelect = { selectedInterval = it },
                )
            }
            BulkBar(
                snap = snap,
                onReschedule = {},
                onList = {},
                onPriority = {},
                onDone = {},
                onDelete = {},
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
