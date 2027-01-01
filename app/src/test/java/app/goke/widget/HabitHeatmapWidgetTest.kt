package app.goke.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.util.SizeF
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.habit.HabitLogic
import app.goke.core.model.Habit
import app.goke.core.model.HabitCheckInMode
import app.goke.core.model.Snapshot
import app.goke.data.Settings
import app.goke.data.ThemeSource
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HabitHeatmapWidgetTest {
    private val app: SmokeTestApp get() = ApplicationProvider.getApplicationContext()
    private val ctx: Context get() = app

    @Before
    fun setUp() {
        resetTestHooks()
        clearFileProviderCache()
        cleanWidgetCacheDir()
    }

    @After
    fun tearDown() {
        resetTestHooks()
        clearFileProviderCache()
        cleanWidgetCacheDir()
    }

    private fun clearFileProviderCache() {
        runCatching {
            val field = FileProvider::class.java.getDeclaredField("sCache")
            field.isAccessible = true
            (field.get(null) as? MutableMap<*, *>)?.clear()
        }
    }

    private fun resetTestHooks() {
        HabitHeatmapWidgetProvider.onResolveLauncherPackagesForTest = null
        HabitHeatmapWidgetProvider.onRenderedBitmapForTest = null
        HabitHeatmapWidgetProvider.onBitmapRenderForTest = null
        WidgetKit.onAsyncBroadcastFinishedForTest = null
        WidgetKit.invalidateActiveWidgetsCache()
    }

    private fun cleanWidgetCacheDir() {
        File(ctx.cacheDir, WidgetBitmapCache.CACHE_SUBDIR).deleteRecursively()
    }

    private fun sampleSnapshot(today: LocalDate): Snapshot {
        val habit =
            Habit(
                id = "hab-hm-1",
                name = "每日阅读",
                checkInMode = HabitCheckInMode.COMPLETE_ALL,
                colorIndex = 2,
                updatedAt = 1000L,
            )
        val checkIn = checkNotNull(HabitLogic.nextQuickCheckIn(habit, null, today, 2000L))
        return Snapshot(habits = listOf(habit), habitCheckIns = listOf(checkIn))
    }

    @Test
    fun computeBitmapSizeAndRenderCapDensityAndPixelsAtHighDensities() {
        val sizes =
            listOf(
                140 to 120,
                320 to 160,
                460 to 264,
                600 to 400,
            )
        for ((wDp, hDp) in sizes) {
            val at2x = HabitHeatmapRenderer.computeBitmapSize(wDp, hDp, 2.0f)
            for (density in floatArrayOf(3.5f, 4.0f)) {
                val (w, h) = HabitHeatmapRenderer.computeBitmapSize(wDp, hDp, density)
                assertEquals("Density $density should be capped at 2.0f for ${wDp}x$hDp", at2x, w to h)
                assertTrue("Pixel count ${w * h} exceeds cap for ${wDp}x$hDp @ $density", w * h <= HabitHeatmapRenderer.MAX_BITMAP_PIXELS)
                assertTrue("Bitmap dimensions must be positive", w > 0 && h > 0)
            }
        }

        val today = LocalDate.of(2026, 4, 20)
        val snap = sampleSnapshot(today)
        val metrics = ctx.resources.displayMetrics
        val originalDensity = metrics.density
        try {
            for (density in floatArrayOf(3.5f, 4.0f)) {
                metrics.density = density
                val rendered =
                    HabitHeatmapRenderer.render(
                        ctx = ctx,
                        snap = snap,
                        settings = Settings(),
                        date = today,
                        size = WidgetKit.SizeClass(widthDp = 460, heightDp = 264),
                    )
                try {
                    val pixels = rendered.bitmap.width * rendered.bitmap.height
                    assertTrue("Rendered pixels $pixels exceed cap at ${density}x", pixels <= HabitHeatmapRenderer.MAX_BITMAP_PIXELS)
                    assertTrue("ARGB_8888 allocation must stay within 1 MB", rendered.bitmap.allocationByteCount <= 1_000_000)
                } finally {
                    rendered.bitmap.recycle()
                }
            }
        } finally {
            metrics.density = originalDensity
        }
    }

    @Test
    fun renderProducesTransparentArgb8888Bitmap() {
        val today = LocalDate.of(2026, 4, 20)
        val snap = sampleSnapshot(today)
        val rendered =
            HabitHeatmapRenderer.render(
                ctx = ctx,
                snap = snap,
                settings = Settings(),
                date = today,
                size = WidgetKit.SizeClass(widthDp = 320, heightDp = 160),
            )
        try {
            val bmp = rendered.bitmap
            assertEquals(Bitmap.Config.ARGB_8888, bmp.config)

            var hasTransparentPixel = false
            var hasDrawnPixel = false
            for (y in 0 until bmp.height step 4) {
                for (x in 0 until bmp.width step 4) {
                    val alpha = Color.alpha(bmp.getPixel(x, y))
                    if (alpha == 0) hasTransparentPixel = true
                    if (alpha > 0) hasDrawnPixel = true
                    if (hasTransparentPixel && hasDrawnPixel) break
                }
                if (hasTransparentPixel && hasDrawnPixel) break
            }
            assertTrue("Canvas background should remain transparent over widget_bg", hasTransparentPixel)
            assertTrue("Heatmap should draw visible cells", hasDrawnPixel)
        } finally {
            rendered.bitmap.recycle()
        }
    }

    @Test
    fun buildDeliversViaFileProviderUriAndRecyclesBitmapImmediately() {
        val today = LocalDate.of(2026, 4, 20)
        val snap = sampleSnapshot(today)
        var capturedBitmap: Bitmap? = null
        HabitHeatmapWidgetProvider.onRenderedBitmapForTest = { capturedBitmap = it }

        val rv =
            HabitHeatmapWidgetProvider.build(
                ctx = ctx,
                snap = snap,
                st = Settings(),
                date = today,
                size = WidgetKit.SizeClass(widthDp = 320, heightDp = 160),
                widgetId = 42,
            )

        val bitmap = requireNotNull(capturedBitmap) { "Expected renderer bitmap to be captured" }
        assertTrue("Rendered bitmap must be recycled immediately after URI write", bitmap.isRecycled)

        val cacheDir = File(ctx.cacheDir, WidgetBitmapCache.CACHE_SUBDIR)
        val cachedFiles = cacheDir.listFiles()?.filter { it.name.startsWith("habit_heatmap_42_") }.orEmpty()
        assertEquals("Expected one cached PNG for widget 42", 1, cachedFiles.size)
        assertTrue("Cached PNG must be non-empty", cachedFiles.single().length() > 0L)

        val inflated = rv.apply(ctx, FrameLayout(ctx))
        val imageView = inflated.findViewById<ImageView>(R.id.widget_heatmap_image)
        assertNotNull(imageView)
    }

    @Test
    fun buildFallsBackToInlineBitmapWhenCacheWriteFails() {
        val today = LocalDate.of(2026, 4, 20)
        val snap = sampleSnapshot(today)
        var capturedBitmap: Bitmap? = null
        HabitHeatmapWidgetProvider.onRenderedBitmapForTest = { capturedBitmap = it }

        // Block cacheDir/widgets by creating a regular file at the directory path
        val blockingFile = File(ctx.cacheDir, WidgetBitmapCache.CACHE_SUBDIR)
        blockingFile.deleteRecursively()
        assertTrue(blockingFile.createNewFile())

        try {
            val rv =
                HabitHeatmapWidgetProvider.build(
                    ctx = ctx,
                    snap = snap,
                    st = Settings(),
                    date = today,
                    size = WidgetKit.SizeClass(widthDp = 320, heightDp = 160),
                    widgetId = 99,
                )
            val bitmap = requireNotNull(capturedBitmap)
            assertFalse("Fallback inline bitmap must not be recycled", bitmap.isRecycled)
            assertTrue(bitmap.width * bitmap.height <= HabitHeatmapRenderer.MAX_BITMAP_PIXELS)

            val inflated = rv.apply(ctx, FrameLayout(ctx))
            val drawable = inflated.findViewById<ImageView>(R.id.widget_heatmap_image).drawable
            assertTrue("Expected BitmapDrawable fallback", drawable is BitmapDrawable)
            assertNotNull((drawable as BitmapDrawable).bitmap)
        } finally {
            blockingFile.delete()
        }
    }

    @Test
    fun onDeletedAndOnDisabledCleanUpHabitHeatmapFilesWithoutTouchingWeeklyFiles() {
        val today = LocalDate.of(2026, 4, 20)
        val snap = sampleSnapshot(today)
        val size = WidgetKit.SizeClass(widthDp = 320, heightDp = 160)

        HabitHeatmapWidgetProvider.build(ctx, snap, Settings(), date = today, size = size, widgetId = 10)
        HabitHeatmapWidgetProvider.build(ctx, snap, Settings(), date = today, size = size, widgetId = 20)

        val cacheDir = File(ctx.cacheDir, WidgetBitmapCache.CACHE_SUBDIR)
        val weeklyFile = File(cacheDir, "weekly_10_320x160_1_1.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }

        val provider = HabitHeatmapWidgetProvider()
        provider.onDeleted(ctx, intArrayOf(10))
        val afterDelete = cacheDir.listFiles()?.map { it.name }.orEmpty()
        assertTrue("Deleted widget 10 files must be removed", afterDelete.none { it.startsWith("habit_heatmap_10_") })
        assertTrue("Other heatmap widget 20 files must remain", afterDelete.any { it.startsWith("habit_heatmap_20_") })
        assertTrue("Weekly widget files must not be touched", weeklyFile.exists())

        provider.onDisabled(ctx)
        val afterDisable = cacheDir.listFiles()?.map { it.name }.orEmpty()
        assertTrue("All habit_heatmap_ files must be removed on disable", afterDisable.none { it.startsWith("habit_heatmap_") })
        assertTrue("Weekly widget files must still remain after heatmap disable", weeklyFile.exists())
    }

    @Test
    fun staleFilePruningRespectsTenSecondGraceWindow() {
        val cacheDir = File(ctx.cacheDir, WidgetBitmapCache.CACHE_SUBDIR).apply { mkdirs() }
        val nowMs = 1_700_000_050_000L
        val staleFile =
            File(cacheDir, "habit_heatmap_77_320x160_old.png").apply {
                writeBytes(byteArrayOf(1))
                setLastModified(nowMs - WidgetBitmapCache.STALE_FILE_GRACE_MS - 5_000L)
            }
        val recentFile =
            File(cacheDir, "habit_heatmap_77_320x160_recent.png").apply {
                writeBytes(byteArrayOf(2))
                setLastModified(nowMs - 3_000L)
            }
        val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        try {
            val uri =
                WidgetBitmapCache.saveBitmapUri(
                    ctx = ctx,
                    filePrefix = HabitHeatmapWidgetProvider.FILE_PREFIX,
                    widgetId = 77,
                    size = WidgetKit.SizeClass(widthDp = 320, heightDp = 160),
                    bitmap = bmp,
                    launcherPkgs = emptySet(),
                    nowMs = nowMs,
                )
            assertNotNull(uri)
            assertFalse("Files older than 10s must be pruned", staleFile.exists())
            assertTrue("Files within 10s grace window must be kept", recentFile.exists())
        } finally {
            bmp.recycle()
        }
    }

    @Test
    fun refreshAllQueriesLauncherPackagesOnceAcrossResponsiveSizeBuckets() {
        val today = LocalDate.now()
        val snap = sampleSnapshot(today)
        runBlocking {
            app.repo.load()
            app.repo.replaceAll(snap)
        }

        val mgr = AppWidgetManager.getInstance(app)
        val shadowMgr = Shadows.shadowOf(mgr)
        val latch = CountDownLatch(1)
        WidgetKit.onAsyncBroadcastFinishedForTest = { latch.countDown() }
        val widgetId = shadowMgr.createWidget(HabitHeatmapWidgetProvider::class.java, R.layout.widget_habit_heatmap)
        assertTrue("Initial widget broadcast did not finish in time", latch.await(5, TimeUnit.SECONDS))
        WidgetKit.onAsyncBroadcastFinishedForTest = null

        val optionsLatch = CountDownLatch(1)
        WidgetKit.onAsyncBroadcastFinishedForTest = { optionsLatch.countDown() }
        val multiBucketOpts =
            Bundle().apply {
                putParcelableArrayList(
                    AppWidgetManager.OPTION_APPWIDGET_SIZES,
                    arrayListOf(SizeF(140f, 120f), SizeF(240f, 160f), SizeF(360f, 220f)),
                )
            }
        mgr.updateAppWidgetOptions(widgetId, multiBucketOpts)
        assertTrue("Options update broadcast did not finish in time", optionsLatch.await(5, TimeUnit.SECONDS))
        WidgetKit.onAsyncBroadcastFinishedForTest = null

        cleanWidgetCacheDir()
        var launcherQueries = 0
        HabitHeatmapWidgetProvider.onResolveLauncherPackagesForTest = { launcherQueries++ }

        HabitHeatmapWidgetProvider.refreshAll(app, snap, Settings(), rescheduleTick = false)

        assertEquals("Launcher packages must be queried once per refresh pass", 1, launcherQueries)
        val cacheDir = File(ctx.cacheDir, WidgetBitmapCache.CACHE_SUBDIR)
        val written = cacheDir.listFiles()?.filter { it.name.startsWith("habit_heatmap_${widgetId}_") }.orEmpty()
        assertEquals("Expected one cached PNG per responsive size bucket", 3, written.size)
    }

    @Test
    fun buildReusesCachedWebpPreservingAlphaAndRerendersWhenMissingOrEmpty() {
        val today = LocalDate.of(2026, 4, 20)
        val snap = sampleSnapshot(today)
        val settings = Settings()
        val size = WidgetKit.SizeClass(widthDp = 320, heightDp = 160)
        val widgetId = 51
        val events = mutableListOf<Boolean>()
        var bitmapRenderCalls = 0
        val launcherPkgs = setOf("com.example.launcher")

        HabitHeatmapWidgetProvider.onBitmapRenderForTest = { id, cacheHit ->
            if (id == widgetId) events += cacheHit
        }
        HabitHeatmapWidgetProvider.onRenderedBitmapForTest = { bitmapRenderCalls++ }

        val rv1 =
            HabitHeatmapWidgetProvider.build(
                ctx = ctx,
                snap = snap,
                st = settings,
                date = today,
                size = size,
                widgetId = widgetId,
                launcherPkgs = launcherPkgs,
            )
        assertEquals(listOf(false), events)
        assertEquals(1, bitmapRenderCalls)

        val plan = HabitHeatmapRenderer.prepare(ctx, snap, settings, date = today, size = size)
        val expectedName = HabitHeatmapWidgetProvider.widgetCacheFileName(widgetId, size, plan.visualStateHash)
        assertTrue("Expected .webp cache filename", expectedName.endsWith(".webp"))
        val cacheFile = File(File(ctx.cacheDir, WidgetBitmapCache.CACHE_SUBDIR), expectedName)
        assertTrue("Expected cached .webp file to exist", cacheFile.isFile)
        assertTrue("Expected cached .webp file to be non-empty", cacheFile.length() > 12L)

        val header = cacheFile.inputStream().use { it.readNBytes(12) }
        assertEquals("RIFF", String(header, 0, 4, Charsets.US_ASCII))
        assertEquals("WEBP", String(header, 8, 4, Charsets.US_ASCII))

        val decoded = BitmapFactory.decodeFile(cacheFile.absolutePath)
        assertNotNull("Expected cached .webp file to decode cleanly", decoded)
        try {
            var hasTransparentPixel = false
            var hasDrawnPixel = false
            for (y in 0 until decoded!!.height step 4) {
                for (x in 0 until decoded.width step 4) {
                    val alpha = Color.alpha(decoded.getPixel(x, y))
                    if (alpha == 0) hasTransparentPixel = true
                    if (alpha > 0) hasDrawnPixel = true
                    if (hasTransparentPixel && hasDrawnPixel) break
                }
                if (hasTransparentPixel && hasDrawnPixel) break
            }
            assertTrue("Decoded WebP must preserve transparent background alpha == 0", hasTransparentPixel)
            assertTrue("Decoded WebP must preserve drawn cell alpha > 0", hasDrawnPixel)
        } finally {
            decoded?.recycle()
        }

        // Unchanged visual state (even with unrelated setting toggled) hits cache and skips bitmap rendering
        val rv2 =
            HabitHeatmapWidgetProvider.build(
                ctx = ctx,
                snap = snap,
                st = settings.copy(autoBackup = !settings.autoBackup),
                date = today,
                size = size,
                widgetId = widgetId,
                launcherPkgs = launcherPkgs,
            )
        assertEquals(listOf(false, true), events)
        assertEquals("Cache hit must skip HabitHeatmapRenderer.render()", 1, bitmapRenderCalls)
        val view1 = rv1.apply(ctx, FrameLayout(ctx))
        val view2 = rv2.apply(ctx, FrameLayout(ctx))
        assertEquals(
            view1.findViewById<TextView>(R.id.widget_summary).text.toString(),
            view2.findViewById<TextView>(R.id.widget_summary).text.toString(),
        )

        // Externally deleted cache file falls back to a fresh render
        assertTrue(cacheFile.delete())
        HabitHeatmapWidgetProvider.build(ctx, snap, settings, date = today, size = size, widgetId = widgetId, launcherPkgs = launcherPkgs)
        assertEquals(listOf(false, true, false), events)
        assertEquals(2, bitmapRenderCalls)
        assertTrue(cacheFile.isFile && cacheFile.length() > 0L)

        // Truncated (0-byte) cache file falls back to a fresh render
        cacheFile.writeBytes(ByteArray(0))
        assertEquals(0L, cacheFile.length())
        HabitHeatmapWidgetProvider.build(ctx, snap, settings, date = today, size = size, widgetId = widgetId, launcherPkgs = launcherPkgs)
        assertEquals(listOf(false, true, false, false), events)
        assertEquals(3, bitmapRenderCalls)
        assertTrue(cacheFile.isFile && cacheFile.length() > 0L)
    }

    @Test
    fun stateOrThemeChangesInvalidateHashAndTriggerNewWebpRender() {
        val today = LocalDate.of(2026, 4, 20)
        val baseSnap = sampleSnapshot(today)
        val baseSettings =
            Settings(
                themeScopeWidgets = true,
                themeSource = ThemeSource.CUSTOM,
                seedColor = 0xFF2B6CB0.toInt(),
            )
        val size = WidgetKit.SizeClass(widthDp = 320, heightDp = 160)
        val widgetId = 52
        val events = mutableListOf<Boolean>()
        HabitHeatmapWidgetProvider.onBitmapRenderForTest = { id, cacheHit ->
            if (id == widgetId) events += cacheHit
        }

        val basePlan = HabitHeatmapRenderer.prepare(ctx, baseSnap, baseSettings, date = today, size = size)
        assertEquals(
            "Unrelated settings must not change visualStateHash",
            basePlan.visualStateHash,
            HabitHeatmapRenderer
                .prepare(ctx, baseSnap, baseSettings.copy(autoBackup = !baseSettings.autoBackup), date = today, size = size)
                .visualStateHash,
        )

        HabitHeatmapWidgetProvider.build(ctx, baseSnap, baseSettings, date = today, size = size, widgetId = widgetId)
        assertEquals(listOf(false), events)

        // Habit check-in change invalidates hash and renders a new .webp file
        val habit = baseSnap.habits.single()
        val extraCheckIn = checkNotNull(HabitLogic.nextQuickCheckIn(habit, null, today.minusDays(1), 3000L))
        val updatedSnap = baseSnap.copy(habitCheckIns = baseSnap.habitCheckIns + extraCheckIn)
        val updatedPlan = HabitHeatmapRenderer.prepare(ctx, updatedSnap, baseSettings, date = today, size = size)
        assertNotEquals("Habit check-in change must invalidate visualStateHash", basePlan.visualStateHash, updatedPlan.visualStateHash)

        HabitHeatmapWidgetProvider.build(ctx, updatedSnap, baseSettings, date = today, size = size, widgetId = widgetId)
        assertEquals(listOf(false, false), events)
        val cacheDir = File(ctx.cacheDir, WidgetBitmapCache.CACHE_SUBDIR)
        val updatedFile = File(cacheDir, HabitHeatmapWidgetProvider.widgetCacheFileName(widgetId, size, updatedPlan.visualStateHash))
        assertTrue("Expected new .webp file for updated habit state", updatedFile.isFile && updatedFile.length() > 0L)

        // Theme color change invalidates hash and renders a new .webp file
        val themedSettings = baseSettings.copy(seedColor = 0xFF2F855A.toInt())
        val themedPlan = HabitHeatmapRenderer.prepare(ctx, updatedSnap, themedSettings, date = today, size = size)
        assertNotEquals("Theme accent change must invalidate visualStateHash", updatedPlan.visualStateHash, themedPlan.visualStateHash)

        HabitHeatmapWidgetProvider.build(ctx, updatedSnap, themedSettings, date = today, size = size, widgetId = widgetId)
        assertEquals(listOf(false, false, false), events)
        val themedFile = File(cacheDir, HabitHeatmapWidgetProvider.widgetCacheFileName(widgetId, size, themedPlan.visualStateHash))
        assertTrue("Expected new .webp file for updated theme", themedFile.isFile && themedFile.length() > 0L)

        // Size and date changes also invalidate hash
        val compactSize = WidgetKit.SizeClass(widthDp = 180, heightDp = 120, compactWidth = true)
        assertNotEquals(
            "Size change must invalidate visualStateHash",
            basePlan.visualStateHash,
            HabitHeatmapRenderer.prepare(ctx, baseSnap, baseSettings, date = today, size = compactSize).visualStateHash,
        )
        assertNotEquals(
            "Date change must invalidate visualStateHash",
            basePlan.visualStateHash,
            HabitHeatmapRenderer.prepare(ctx, baseSnap, baseSettings, date = today.plusDays(1), size = size).visualStateHash,
        )
    }
}
