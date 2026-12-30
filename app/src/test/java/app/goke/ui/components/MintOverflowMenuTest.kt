package app.goke.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import app.goke.SmokeTestApp
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.data.TimetableCardStyle
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalOpaqueColorScheme
import app.goke.ui.theme.LocalReduceMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class MintOverflowMenuTest {
    @get:Rule val rule = createComposeRule()

    private val wallpaperLiquidGlassSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
            timetableCardStyle = TimetableCardStyle(wallpaperUpdatedAt = 1L),
            wallpaperAllScreens = true,
            otherCardOpacity = Settings.MIN_OTHER_CARD_OPACITY,
            liquidGlass = true,
        )

    @Test
    fun overflowMenuUsesOpaqueSurfaceUnderGlobalWallpaperAndLiquidGlass() {
        var expanded by mutableStateOf(true)
        var clickedItem by mutableStateOf<String?>(null)
        var translucentSurfaceContainer: Color? = null
        var opaqueSurfaceContainer: Color? = null
        var popupFocusable: Boolean? = null

        rule.setContent {
            GokeTheme(settings = wallpaperLiquidGlassSettings, allowGlobalWallpaper = true) {
                translucentSurfaceContainer = MaterialTheme.colorScheme.surfaceContainer
                opaqueSurfaceContainer = LocalOpaqueColorScheme.current?.surfaceContainer
                popupFocusable = rememberNoFocusPopup().focusable

                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .background(Color(0xFF1E88E5))
                            .padding(24.dp),
                    contentAlignment = Alignment.TopEnd,
                ) {
                    Box {
                        IconButton(onClick = { expanded = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "More")
                        }
                        MintOverflowMenu(
                            expanded = expanded,
                            onDismissRequest = { expanded = false },
                            modifier = Modifier.testTag("overflow_menu"),
                        ) {
                            DropdownMenuItem(
                                text = { Text("Action One") },
                                onClick = {
                                    clickedItem = "one"
                                    expanded = false
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Action Two") },
                                onClick = {
                                    clickedItem = "two"
                                    expanded = false
                                },
                            )
                        }
                    }
                }
            }
        }
        rule.waitForIdle()

        val translucent = assertNotNull(translucentSurfaceContainer).let { translucentSurfaceContainer!! }
        val opaque = assertNotNull(opaqueSurfaceContainer).let { opaqueSurfaceContainer!! }

        // Confirm theme surfaceContainer is translucent (~0.24f) while LocalOpaqueColorScheme is opaque (1.0f)
        assertTrue("Expected translucent surfaceContainer under global wallpaper", translucent.alpha < 0.30f)
        assertEquals(1f, opaque.alpha, 0.001f)
        assertEquals(false, popupFocusable)

        rule.onNodeWithText("Action One").assertIsDisplayed()
        rule.onNodeWithText("Action Two").assertIsDisplayed()

        // Capture the rendered popup and verify its container pixels are opaque and match LocalOpaqueColorScheme.surfaceContainer
        val popupBmp = rule.onNode(isPopup()).captureToImage().asAndroidBitmap()
        val shotFile = File("/tmp/mint_overflow_menu_wallpaper.png")
        shotFile.outputStream().use { popupBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

        val samplePixel = popupBmp.getPixel(popupBmp.width - 20, popupBmp.height / 2)
        val expectedArgb = opaque.toArgb()
        val sampleAlpha = android.graphics.Color.alpha(samplePixel)
        assertEquals("Popup menu background should be fully opaque", 255, sampleAlpha)
        assertTrue(
            "Expected popup background RGB close to opaque surfaceContainer",
            abs(android.graphics.Color.red(samplePixel) - android.graphics.Color.red(expectedArgb)) <= 8 &&
                abs(android.graphics.Color.green(samplePixel) - android.graphics.Color.green(expectedArgb)) <= 8 &&
                abs(android.graphics.Color.blue(samplePixel) - android.graphics.Color.blue(expectedArgb)) <= 8,
        )

        // Clicking an item executes the callback and dismisses the menu
        rule.onNodeWithText("Action One").performClick()
        rule.waitForIdle()
        assertEquals("one", clickedItem)
        assertFalse(expanded)
    }

    @Test
    fun overflowMenuInsideLiquidGlassSheetOverlayStaysOpaque() {
        var expanded by mutableStateOf(true)
        var opaqueSurfaceContainer: Color? = null

        rule.setContent {
            GokeTheme(settings = wallpaperLiquidGlassSettings, allowGlobalWallpaper = true) {
                val backdrop = rememberLiquidGlassBackdrop()
                opaqueSurfaceContainer = LocalOpaqueColorScheme.current?.surfaceContainer
                CompositionLocalProvider(LocalLiquidGlassBackdrop provides backdrop) {
                    MintSheetOverlay(
                        visible = true,
                        onDismissRequest = {},
                    ) {
                        Box(
                            modifier = Modifier.padding(24.dp),
                            contentAlignment = Alignment.TopEnd,
                        ) {
                            MintOverflowMenu(
                                expanded = expanded,
                                onDismissRequest = { expanded = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Sheet Action") },
                                    onClick = { expanded = false },
                                )
                            }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText("Sheet Action").assertIsDisplayed()
        val popupBmp = rule.onNode(isPopup()).captureToImage().asAndroidBitmap()
        val samplePixel = popupBmp.getPixel(popupBmp.width - 20, popupBmp.height / 2)
        val expectedArgb = opaqueSurfaceContainer!!.toArgb()
        assertEquals("Popup menu inside liquid glass sheet should be fully opaque", 255, android.graphics.Color.alpha(samplePixel))
        assertTrue(
            "Expected popup background inside liquid glass sheet close to opaque surfaceContainer",
            abs(android.graphics.Color.red(samplePixel) - android.graphics.Color.red(expectedArgb)) <= 8 &&
                abs(android.graphics.Color.green(samplePixel) - android.graphics.Color.green(expectedArgb)) <= 8 &&
                abs(android.graphics.Color.blue(samplePixel) - android.graphics.Color.blue(expectedArgb)) <= 8,
        )
    }

    @Test
    fun overflowMenuOpensAtFullOpacityAndClosesImmediatelyUnderReduceMotion() {
        var expanded by mutableStateOf(true)
        var opaqueSurfaceContainer: Color? = null
        rule.mainClock.autoAdvance = false

        rule.setContent {
            GokeTheme(settings = wallpaperLiquidGlassSettings, allowGlobalWallpaper = true) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    opaqueSurfaceContainer = LocalOpaqueColorScheme.current?.surfaceContainer
                    Box(
                        modifier = Modifier.fillMaxSize().background(Color(0xFF1E88E5)).padding(24.dp),
                        contentAlignment = Alignment.TopEnd,
                    ) {
                        Box {
                            MintOverflowMenu(
                                expanded = expanded,
                                onDismissRequest = { expanded = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Instant Action") },
                                    onClick = { expanded = false },
                                )
                                DropdownMenuItem(
                                    text = { Text("Second Action") },
                                    onClick = { expanded = false },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Frame 1: popup must already be visible and fully opaque without any tween delay.
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        rule.onNodeWithText("Instant Action").assertIsDisplayed()
        val popupBmp = rule.onNode(isPopup()).captureToImage().asAndroidBitmap()
        val samplePixel = popupBmp.getPixel(popupBmp.width - 20, popupBmp.height / 2)
        val expectedArgb = opaqueSurfaceContainer!!.toArgb()
        assertEquals("Expected MintOverflowMenu fully opaque on frame 1 under reduced motion", 255, android.graphics.Color.alpha(samplePixel))
        assertTrue(
            "Expected popup background close to opaque surfaceContainer on frame 1 " +
                "(sample=${Integer.toHexString(samplePixel)}, expected=${Integer.toHexString(expectedArgb)})",
            abs(android.graphics.Color.red(samplePixel) - android.graphics.Color.red(expectedArgb)) <= 8 &&
                abs(android.graphics.Color.green(samplePixel) - android.graphics.Color.green(expectedArgb)) <= 8 &&
                abs(android.graphics.Color.blue(samplePixel) - android.graphics.Color.blue(expectedArgb)) <= 8,
        )

        // Closing under reduced motion unmounts immediately without waiting for any exit tween.
        expanded = false
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        rule.onNodeWithText("Instant Action").assertDoesNotExist()
    }
}
