package app.goke.widget

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.RectF
import android.os.Bundle
import android.os.Looper
import android.util.SizeF
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.goke.DeepLinks
import app.goke.GokeApp
import app.goke.MainActivity
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.campus.HotWaterAdapter
import app.goke.core.model.Snapshot
import app.goke.gokeApp
import app.goke.hotwater.HotWaterApiResult
import app.goke.hotwater.HotWaterConfig
import app.goke.hotwater.HotWaterErrorCode
import app.goke.hotwater.HotWaterOpResult
import app.goke.hotwater.HotWaterOrderPage
import app.goke.hotwater.HotWaterPhase
import app.goke.hotwater.HotWaterShowerRecord
import app.goke.hotwater.HotWaterState
import app.goke.ui.screens.errorStringRes
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import kotlin.math.abs
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class HotWaterWidgetTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() {
        WidgetActionReceiver.hotWaterNowProvider = { LocalDateTime.now() }
        WidgetOverlayActivity.hotWaterNowProvider = { LocalDateTime.now() }
    }

    private fun optionsOf(
        w: Int,
        h: Int,
    ): Bundle =
        Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, w)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, h)
        }

    private fun inflate(
        state: HotWaterState,
        w: Int,
        h: Int,
    ): Pair<View, android.widget.RemoteViews> {
        val rv = HotWaterWidgetProvider.build(ctx, state, optionsOf(w, h))
        val root = rv.apply(ctx, FrameLayout(ctx))
        return root to rv
    }

    private fun boundIdleState() =
        HotWaterState(
            isBound = true,
            config = HotWaterConfig(houseName = "紫荆2号楼", dormitoryNo = "408"),
            phase = HotWaterPhase.IDLE,
            canUseAmount = 1234,
            lastCheckAt = 1_700_000_000_000L,
        )

    @Test
    fun circleCompact1x1ShowsOnlyActionAndHidesRoomAndMeta() {
        val (root, rv) = inflate(boundIdleState(), 70, 70)
        assertEquals(R.layout.widget_hotwater_circle, rv.layoutId)
        assertEquals(ctx.getString(R.string.widget_hotwater_btn_open), root.findViewById<TextView>(R.id.hw_action_label).text.toString())
        assertEquals(View.GONE, root.findViewById<View>(R.id.hw_room).visibility)
        assertEquals(View.GONE, root.findViewById<View>(R.id.hw_meta).visibility)
        assertNotNull(Shadows.shadowOf(root.findViewById<View>(R.id.widget_root)).onClickListener)
    }

    @Test
    fun circleLarge2x2ShowsRoomAndBalanceMeta() {
        val (root, rv) = inflate(boundIdleState(), 160, 160)
        assertEquals(R.layout.widget_hotwater_circle, rv.layoutId)
        assertEquals(ctx.getString(R.string.widget_hotwater_btn_open), root.findViewById<TextView>(R.id.hw_action_label).text.toString())
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.hw_room).visibility)
        assertEquals("紫荆2号楼 408", root.findViewById<TextView>(R.id.hw_room).text.toString())
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.hw_meta).visibility)
        assertTrue(
            root
                .findViewById<TextView>(R.id.hw_meta)
                .text
                .toString()
                .contains("12.34"),
        )
    }

    @Test
    fun rectCompact2x1HidesRoomAndMeta() {
        val (root, rv) = inflate(boundIdleState().copy(phase = HotWaterPhase.VALVE_OPEN), 150, 64)
        assertEquals(R.layout.widget_hotwater, rv.layoutId)
        assertEquals(ctx.getString(R.string.widget_hotwater_btn_close), root.findViewById<TextView>(R.id.hw_action_label).text.toString())
        assertEquals(View.GONE, root.findViewById<View>(R.id.hw_room).visibility)
        assertEquals(View.GONE, root.findViewById<View>(R.id.hw_meta).visibility)
        assertNotNull(Shadows.shadowOf(root.findViewById<View>(R.id.widget_root)).onClickListener)
    }

    @Test
    fun rectLarge3x1ShowsRoomAndBalance() {
        val (root, rv) = inflate(boundIdleState(), 240, 72)
        assertEquals(R.layout.widget_hotwater, rv.layoutId)
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.hw_room).visibility)
        assertEquals("紫荆2号楼 408", root.findViewById<TextView>(R.id.hw_room).text.toString())
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.hw_meta).visibility)
        assertTrue(
            root
                .findViewById<TextView>(R.id.hw_meta)
                .text
                .toString()
                .contains("12.34"),
        )
    }

    @Test
    fun unboundAndErrorStatesRenderExpectedLabelsAndClickTarget() {
        val (unboundRoot, _) = inflate(HotWaterState(isBound = false), 240, 72)
        assertEquals(ctx.getString(R.string.widget_hotwater_btn_bind), unboundRoot.findViewById<TextView>(R.id.hw_action_label).text.toString())
        assertEquals(ctx.getString(R.string.widget_hotwater_unbound_sub), unboundRoot.findViewById<TextView>(R.id.hw_meta).text.toString())
        assertNotNull(Shadows.shadowOf(unboundRoot.findViewById<View>(R.id.widget_root)).onClickListener)

        val errState =
            boundIdleState().copy(
                phase = HotWaterPhase.ERROR,
                errorCode = HotWaterErrorCode.DEVICE_NOT_FOUND,
            )
        val (errRoot, _) = inflate(errState, 240, 72)
        assertEquals(ctx.getString(R.string.widget_hotwater_btn_retry), errRoot.findViewById<TextView>(R.id.hw_action_label).text.toString())
        assertEquals(ctx.getString(HotWaterErrorCode.DEVICE_NOT_FOUND.errorStringRes()), errRoot.findViewById<TextView>(R.id.hw_meta).text.toString())
        assertNotNull(Shadows.shadowOf(errRoot.findViewById<View>(R.id.widget_root)).onClickListener)
    }

    @Test
    fun errorCodeRecoveryClassificationMatchesExpectedGroups() {
        val appRecoveryCodes =
            setOf(
                HotWaterErrorCode.BLUETOOTH_DISABLED,
                HotWaterErrorCode.INSUFFICIENT_BALANCE,
                HotWaterErrorCode.AUTH_FAILED,
                HotWaterErrorCode.DEVICE_DISABLED,
                HotWaterErrorCode.NO_METER_INFO,
                HotWaterErrorCode.NO_BLE_PERMISSION,
                HotWaterErrorCode.NOT_BOUND,
                HotWaterErrorCode.UNSUPPORTED,
                HotWaterErrorCode.NONE,
            )
        val transientCodes =
            setOf(
                HotWaterErrorCode.DEVICE_NOT_FOUND,
                HotWaterErrorCode.NETWORK_ERROR,
                HotWaterErrorCode.BLE_ERROR,
                HotWaterErrorCode.BUSY,
            )
        assertEquals(HotWaterErrorCode.entries.toSet(), appRecoveryCodes + transientCodes)
        for (code in appRecoveryCodes) {
            assertTrue("Expected $code to require app recovery", code.requiresAppRecovery())
        }
        for (code in transientCodes) {
            assertFalse("Expected $code to be transient retry", code.requiresAppRecovery())
        }
    }

    @Test
    fun compactAndLargeErrorStatesRenderClearLabelsAndScaleCompactCircleDetails() {
        val recoveryState =
            boundIdleState().copy(
                phase = HotWaterPhase.ERROR,
                errorCode = HotWaterErrorCode.INSUFFICIENT_BALANCE,
            )
        val transientState =
            boundIdleState().copy(
                phase = HotWaterPhase.ERROR,
                errorCode = HotWaterErrorCode.BLE_ERROR,
            )
        val detailsLabel = ctx.getString(R.string.widget_hotwater_btn_details)
        val retryLabel = ctx.getString(R.string.widget_hotwater_btn_retry)

        val sizes =
            listOf(
                64 to 64,
                70 to 70,
                160 to 160,
                150 to 64,
                240 to 72,
                72 to 120,
                72 to 192,
            )
        for ((w, h) in sizes) {
            val (recoveryRoot, _) = inflate(recoveryState, w, h)
            assertEquals(
                "Expected details label for ${w}x$h",
                detailsLabel,
                recoveryRoot.findViewById<TextView>(R.id.hw_action_label).text.toString(),
            )
            val (transientRoot, _) = inflate(transientState, w, h)
            assertEquals(
                "Expected retry label for ${w}x$h",
                retryLabel,
                transientRoot.findViewById<TextView>(R.id.hw_action_label).text.toString(),
            )
        }

        val (tinyIdle, _) = inflate(boundIdleState(), 64, 64)
        val (tinyRecovery, _) = inflate(recoveryState, 64, 64)
        assertTrue(
            tinyRecovery.findViewById<TextView>(R.id.hw_action_label).textSize <
                tinyIdle.findViewById<TextView>(R.id.hw_action_label).textSize,
        )

        val (compactIdle, _) = inflate(boundIdleState(), 70, 70)
        val (compactRecovery, _) = inflate(recoveryState, 70, 70)
        assertTrue(
            compactRecovery.findViewById<TextView>(R.id.hw_action_label).textSize <
                compactIdle.findViewById<TextView>(R.id.hw_action_label).textSize,
        )
    }

    @Test
    fun errorWidgetRootRoutesRecoveryToAppAndTransientToToggle() {
        val app = ctx.gokeApp
        val shadowApp = Shadows.shadowOf(app)
        shadowApp.grantPermissions(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
        )

        val recoveryState =
            boundIdleState().copy(
                phase = HotWaterPhase.ERROR,
                errorCode = HotWaterErrorCode.BLUETOOTH_DISABLED,
            )
        val (recoveryRoot, _) = inflate(recoveryState, 70, 70)
        shadowApp.clearBroadcastIntents()
        shadowApp.clearNextStartedActivities()
        recoveryRoot.findViewById<View>(R.id.widget_root).performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val launched = shadowApp.nextStartedActivity
        assertNotNull("Expected app-recovery error click to open MainActivity", launched)
        assertEquals(MainActivity::class.java.name, launched?.component?.className)
        assertEquals(DeepLinks.hotWaterUri(), launched?.data)
        assertNull(shadowApp.broadcastIntents.firstOrNull { it.action == HotWaterWidgetProvider.ACTION_TOGGLE })

        val transientState =
            boundIdleState().copy(
                phase = HotWaterPhase.ERROR,
                errorCode = HotWaterErrorCode.NETWORK_ERROR,
            )
        val original = app.hotWater
        val transientFake = HydratingHotWaterAdapter(hydratedState = transientState, gate = CompletableDeferred(Unit))
        setHotWater(app, transientFake)
        WidgetActionReceiver.hotWaterNowProvider = { LocalDateTime.of(2026, 12, 27, 13, 0) }
        try {
            val (transientRoot, _) = inflate(transientState, 70, 70)
            shadowApp.clearBroadcastIntents()
            shadowApp.clearNextStartedActivities()
            transientRoot.findViewById<View>(R.id.widget_root).performClick()
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertNull(shadowApp.nextStartedActivity)
            val toggleIntent = shadowApp.broadcastIntents.firstOrNull { it.action == HotWaterWidgetProvider.ACTION_TOGGLE }
            assertNotNull("Expected transient error click to broadcast ACTION_TOGGLE", toggleIntent)
            assertEquals(WidgetActionReceiver::class.java.name, toggleIntent?.component?.className)
            assertEquals(1, transientFake.toggleValveCalls)
        } finally {
            setHotWater(app, original)
        }
    }

    @Test
    fun expandedLayoutsExposeAppOpenTapTargetsWhileBound() {
        val shadowApp = Shadows.shadowOf(ctx.gokeApp)

        fun assertOpensHotWater(view: View) {
            shadowApp.clearBroadcastIntents()
            shadowApp.clearNextStartedActivities()
            view.performClick()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val launched = shadowApp.nextStartedActivity
            assertNotNull("Expected info tap to launch MainActivity", launched)
            assertEquals(MainActivity::class.java.name, launched?.component?.className)
            assertEquals(DeepLinks.hotWaterUri(), launched?.data)
            assertNull(shadowApp.broadcastIntents.firstOrNull { it.action == HotWaterWidgetProvider.ACTION_TOGGLE })
        }

        val (horizRoot, _) = inflate(boundIdleState(), 240, 72)
        assertOpensHotWater(horizRoot.findViewById(R.id.hw_info_group))
        shadowApp.clearBroadcastIntents()
        shadowApp.clearNextStartedActivities()
        horizRoot.findViewById<View>(R.id.widget_root).performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertNotNull(shadowApp.broadcastIntents.firstOrNull { it.action == HotWaterWidgetProvider.ACTION_TOGGLE })

        val (circleRoot, _) = inflate(boundIdleState(), 160, 160)
        assertOpensHotWater(circleRoot.findViewById(R.id.hw_room))
        assertOpensHotWater(circleRoot.findViewById(R.id.hw_meta))

        val (verticalRoot, _) = inflate(boundIdleState(), 72, 192)
        assertOpensHotWater(verticalRoot.findViewById(R.id.hw_room))
        assertOpensHotWater(verticalRoot.findViewById(R.id.hw_meta))

        val transientHorizState =
            boundIdleState().copy(
                phase = HotWaterPhase.ERROR,
                errorCode = HotWaterErrorCode.DEVICE_NOT_FOUND,
            )
        val (transientHorizRoot, _) = inflate(transientHorizState, 240, 72)
        assertOpensHotWater(transientHorizRoot.findViewById(R.id.hw_info_group))
    }

    @Test
    fun onReceiveRoutesStaleAppRecoveryErrorToAppAndRetriesTransientError() {
        val app = ctx.gokeApp
        val shadowApp = Shadows.shadowOf(app)
        shadowApp.grantPermissions(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
        )

        val original = app.hotWater
        WidgetActionReceiver.hotWaterNowProvider = { LocalDateTime.of(2026, 12, 27, 13, 0) }
        try {
            val recoveryGate = CompletableDeferred(Unit)
            val recoveryFake =
                HydratingHotWaterAdapter(
                    hydratedState =
                        boundIdleState().copy(
                            phase = HotWaterPhase.ERROR,
                            errorCode = HotWaterErrorCode.INSUFFICIENT_BALANCE,
                        ),
                    gate = recoveryGate,
                )
            setHotWater(app, recoveryFake)
            shadowApp.clearNextStartedActivities()

            WidgetActionReceiver().onReceive(
                ctx,
                Intent(ctx, WidgetActionReceiver::class.java).setAction(HotWaterWidgetProvider.ACTION_TOGGLE),
            )
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val launched = shadowApp.nextStartedActivity
            assertNotNull("Expected stale ACTION_TOGGLE on app-recovery error to open MainActivity", launched)
            assertEquals(MainActivity::class.java.name, launched?.component?.className)
            assertEquals(DeepLinks.hotWaterUri(), launched?.data)
            assertEquals(0, recoveryFake.toggleValveCalls)

            val transientGate = CompletableDeferred(Unit)
            val transientFake =
                HydratingHotWaterAdapter(
                    hydratedState =
                        boundIdleState().copy(
                            phase = HotWaterPhase.ERROR,
                            errorCode = HotWaterErrorCode.DEVICE_NOT_FOUND,
                        ),
                    gate = transientGate,
                )
            setHotWater(app, transientFake)
            shadowApp.clearNextStartedActivities()

            WidgetActionReceiver().onReceive(
                ctx,
                Intent(ctx, WidgetActionReceiver::class.java).setAction(HotWaterWidgetProvider.ACTION_TOGGLE),
            )
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertNull(shadowApp.nextStartedActivity)
            assertEquals(1, transientFake.toggleValveCalls)
        } finally {
            setHotWater(app, original)
        }
    }

    @Test
    fun circleRendersTrueOneToOneGeometryInNonSquareNxNSlots() {
        val slots =
            listOf(
                72 to 92, // HyperOS 1x1
                160 to 205, // 2x2
                250 to 310, // 3x3
                96 to 74, // landscape 1x1
            )
        val density = ctx.resources.displayMetrics.density
        for ((wDp, hDp) in slots) {
            val (root, rv) = inflate(boundIdleState(), wDp, hDp)
            assertEquals("Expected circle layout for ${wDp}x$hDp", R.layout.widget_hotwater_circle, rv.layoutId)
            val pxW = (wDp * density).roundToInt()
            val pxH = (hDp * density).roundToInt()
            root.measure(
                View.MeasureSpec.makeMeasureSpec(pxW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(pxH, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, pxW, pxH)

            val bg = root.findViewById<ImageView>(R.id.hw_circle_bg)
            assertEquals(ImageView.ScaleType.FIT_CENTER, bg.scaleType)
            val drawable = bg.drawable
            assertNotNull(drawable)
            assertTrue(drawable.intrinsicWidth > 0)
            assertEquals(drawable.intrinsicWidth, drawable.intrinsicHeight)

            val src = RectF(0f, 0f, drawable.intrinsicWidth.toFloat(), drawable.intrinsicHeight.toFloat())
            val mapped = RectF()
            bg.imageMatrix.mapRect(mapped, src)
            assertTrue(
                "Expected 1:1 circle bounds for ${wDp}x$hDp, got ${mapped.width()}x${mapped.height()}",
                abs(mapped.width() - mapped.height()) <= 0.5f,
            )

            val contentW = (bg.width - bg.paddingLeft - bg.paddingRight).toFloat()
            val contentH = (bg.height - bg.paddingTop - bg.paddingBottom).toFloat()
            val expectedDiameter = minOf(contentW, contentH)
            assertTrue(
                "Expected diameter ~$expectedDiameter for ${wDp}x$hDp, got ${mapped.width()}",
                abs(mapped.width() - expectedDiameter) <= 1f,
            )
            val viewCenterX = bg.paddingLeft + contentW / 2f
            val viewCenterY = bg.paddingTop + contentH / 2f
            assertTrue(abs(mapped.centerX() - viewCenterX) <= 1f)
            assertTrue(abs(mapped.centerY() - viewCenterY) <= 1f)
        }
    }

    @Test
    fun tallCellNxNDetectionAndOrientationAwareMaxHeight() {
        val portrait1x1 =
            Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 64)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 58)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 88)
            }
        val rv1x1 = HotWaterWidgetProvider.build(ctx, boundIdleState(), portrait1x1)
        assertEquals(R.layout.widget_hotwater_circle, rv1x1.layoutId)

        val portrait2x2 =
            Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 150)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 140)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 205)
            }
        val rv2x2 = HotWaterWidgetProvider.build(ctx, boundIdleState(), portrait2x2)
        assertEquals(R.layout.widget_hotwater_circle, rv2x2.layoutId)

        val (_, rv2x1) = inflate(boundIdleState(), 160, 92)
        assertEquals(R.layout.widget_hotwater, rv2x1.layoutId)

        val (root1x2, rv1x2) = inflate(boundIdleState(), 72, 192)
        assertEquals(R.layout.widget_hotwater_vertical, rv1x2.layoutId)
        assertEquals(View.VISIBLE, root1x2.findViewById<View>(R.id.hw_room).visibility)
        assertEquals(View.VISIBLE, root1x2.findViewById<View>(R.id.hw_meta).visibility)
    }

    @Test
    fun vertical2x3AndWide4x2ScaleProperly() {
        val (root1x2, _) = inflate(boundIdleState(), 72, 192)
        val (root2x3, rv2x3) = inflate(boundIdleState(), 150, 290)
        assertEquals(R.layout.widget_hotwater_vertical, rv2x3.layoutId)
        assertEquals(View.VISIBLE, root2x3.findViewById<View>(R.id.hw_room).visibility)
        assertEquals(View.VISIBLE, root2x3.findViewById<View>(R.id.hw_meta).visibility)
        assertTrue(
            root2x3.findViewById<TextView>(R.id.hw_action_label).textSize >
                root1x2.findViewById<TextView>(R.id.hw_action_label).textSize,
        )

        val (root3x1, _) = inflate(boundIdleState(), 240, 72)
        val (root4x2, rv4x2) = inflate(boundIdleState(), 320, 180)
        assertEquals(R.layout.widget_hotwater, rv4x2.layoutId)
        assertEquals(View.VISIBLE, root4x2.findViewById<View>(R.id.hw_info_group).visibility)
        assertTrue(
            root4x2.findViewById<TextView>(R.id.hw_action_label).textSize >
                root3x1.findViewById<TextView>(R.id.hw_action_label).textSize,
        )
    }

    @Test
    fun circle3x3ScalesTypographyAndContentPaddingAbove2x2() {
        val (root2x2, _) = inflate(boundIdleState(), 160, 160)
        val (root3x3, rv3x3) = inflate(boundIdleState(), 250, 310)
        assertEquals(R.layout.widget_hotwater_circle, rv3x3.layoutId)

        val label2x2 = root2x2.findViewById<TextView>(R.id.hw_action_label)
        val label3x3 = root3x3.findViewById<TextView>(R.id.hw_action_label)
        assertTrue(label3x3.textSize > label2x2.textSize)

        val content2x2 = root2x2.findViewById<View>(R.id.hw_content)
        val content3x3 = root3x3.findViewById<View>(R.id.hw_content)
        assertTrue(content3x3.paddingLeft > content2x2.paddingLeft)
    }

    @Test
    fun optionAppWidgetSizesSupportsSingleAndMultipleSizes() {
        val singleOptions =
            Bundle().apply {
                putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(SizeF(72f, 92f)))
            }
        val singleRv = HotWaterWidgetProvider.build(ctx, boundIdleState(), singleOptions)
        assertEquals(R.layout.widget_hotwater_circle, singleRv.layoutId)

        val multiOptions =
            Bundle().apply {
                putParcelableArrayList(
                    AppWidgetManager.OPTION_APPWIDGET_SIZES,
                    arrayListOf(SizeF(72f, 92f), SizeF(240f, 72f)),
                )
            }
        val multiRv = HotWaterWidgetProvider.build(ctx, boundIdleState(), multiOptions)
        val root = multiRv.apply(ctx, FrameLayout(ctx))
        assertEquals(
            ctx.getString(R.string.widget_hotwater_btn_open),
            root.findViewById<TextView>(R.id.hw_action_label).text.toString(),
        )
    }

    private fun setHotWater(
        app: GokeApp,
        adapter: HotWaterAdapter,
    ) {
        GokeApp::class.java
            .getDeclaredField("hotWater")
            .apply { isAccessible = true }
            .set(app, adapter)
    }

    @Test
    fun onUpdateAwaitsHydrationAndRoutesBoundWidgetToToggle() {
        val app = ctx.gokeApp
        val mgr = AppWidgetManager.getInstance(ctx)
        val shadowMgr = Shadows.shadowOf(mgr)
        val widgetId = shadowMgr.createWidget(HotWaterWidgetProvider::class.java, R.layout.widget_hotwater)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        mgr.updateAppWidgetOptions(widgetId, optionsOf(240, 72))
        val initialView = shadowMgr.getViewFor(widgetId)

        val original = app.hotWater
        val gate = CompletableDeferred<Unit>()
        val fake = HydratingHotWaterAdapter(hydratedState = boundIdleState(), gate = gate)
        setHotWater(app, fake)
        try {
            val provider = HotWaterWidgetProvider()
            provider.onUpdate(ctx, mgr, intArrayOf(widgetId))
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertEquals(1, fake.ensureHydratedCalls)
            assertEquals(initialView, shadowMgr.getViewFor(widgetId))

            gate.complete(Unit)
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val updated = shadowMgr.getViewFor(widgetId)
            assertEquals(
                ctx.getString(R.string.widget_hotwater_btn_open),
                updated.findViewById<TextView>(R.id.hw_action_label).text.toString(),
            )
            assertEquals("紫荆2号楼 408", updated.findViewById<TextView>(R.id.hw_room).text.toString())

            val shadowApp = Shadows.shadowOf(app)
            shadowApp.clearBroadcastIntents()
            updated.findViewById<View>(R.id.widget_root).performClick()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val toggleIntent = shadowApp.broadcastIntents.firstOrNull { it.action == HotWaterWidgetProvider.ACTION_TOGGLE }
            assertNotNull("Expected bound widget click to broadcast ACTION_TOGGLE", toggleIntent)
            assertEquals(WidgetActionReceiver::class.java.name, toggleIntent?.component?.className)
        } finally {
            setHotWater(app, original)
        }
    }

    @Test
    fun onAppWidgetOptionsChangedAwaitsHydrationAndRoutesBoundWidgetToToggle() {
        val app = ctx.gokeApp
        val mgr = AppWidgetManager.getInstance(ctx)
        val shadowMgr = Shadows.shadowOf(mgr)
        val widgetId = shadowMgr.createWidget(HotWaterWidgetProvider::class.java, R.layout.widget_hotwater)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val initialView = shadowMgr.getViewFor(widgetId)

        val original = app.hotWater
        val gate = CompletableDeferred<Unit>()
        val fake = HydratingHotWaterAdapter(hydratedState = boundIdleState(), gate = gate)
        setHotWater(app, fake)
        try {
            val provider = HotWaterWidgetProvider()
            provider.onAppWidgetOptionsChanged(ctx, mgr, widgetId, optionsOf(160, 160))
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertEquals(1, fake.ensureHydratedCalls)
            assertEquals(initialView, shadowMgr.getViewFor(widgetId))

            gate.complete(Unit)
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val updated = shadowMgr.getViewFor(widgetId)
            assertEquals(
                ctx.getString(R.string.widget_hotwater_btn_open),
                updated.findViewById<TextView>(R.id.hw_action_label).text.toString(),
            )
            assertEquals("紫荆2号楼 408", updated.findViewById<TextView>(R.id.hw_room).text.toString())

            val shadowApp = Shadows.shadowOf(app)
            shadowApp.clearBroadcastIntents()
            updated.findViewById<View>(R.id.widget_root).performClick()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val toggleIntent = shadowApp.broadcastIntents.firstOrNull { it.action == HotWaterWidgetProvider.ACTION_TOGGLE }
            assertNotNull("Expected resized bound widget click to broadcast ACTION_TOGGLE", toggleIntent)
            assertEquals(WidgetActionReceiver::class.java.name, toggleIntent?.component?.className)
        } finally {
            setHotWater(app, original)
        }
    }

    @Test
    fun widgetActionReceiverIsNonExportedAndExportedProviderIgnoresToggleAction() {
        val pm = ctx.packageManager
        val actionReceiverInfo = pm.getReceiverInfo(ComponentName(ctx, WidgetActionReceiver::class.java), 0)
        assertFalse("WidgetActionReceiver must not be exported", actionReceiverInfo.exported)
        val providerInfo = pm.getReceiverInfo(ComponentName(ctx, HotWaterWidgetProvider::class.java), 0)
        assertTrue("HotWaterWidgetProvider must remain exported for AppWidgetHost", providerInfo.exported)

        val app = ctx.gokeApp
        val shadowApp = Shadows.shadowOf(app)
        shadowApp.grantPermissions(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
        )
        val original = app.hotWater
        val fake = HydratingHotWaterAdapter(hydratedState = boundIdleState(), gate = CompletableDeferred(Unit))
        setHotWater(app, fake)
        try {
            shadowApp.clearNextStartedActivities()
            HotWaterWidgetProvider().onReceive(
                ctx,
                Intent(ctx, HotWaterWidgetProvider::class.java).setAction(HotWaterWidgetProvider.ACTION_TOGGLE),
            )
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertEquals(0, fake.ensureHydratedCalls)
            assertEquals(0, fake.toggleValveCalls)
            assertNull(shadowApp.nextStartedActivity)
        } finally {
            setHotWater(app, original)
        }
    }

    @Test
    fun largeIdleWidgetAppendsNextSupplyOrEndingSoonHint() {
        val state = boundIdleState()
        val offRv =
            HotWaterWidgetProvider.build(
                ctx,
                state,
                optionsOf(240, 72),
                now = java.time.LocalDateTime.of(2026, 12, 27, 15, 0),
            )
        val offMeta =
            offRv
                .apply(ctx, FrameLayout(ctx))
                .findViewById<TextView>(R.id.hw_meta)
                .text
                .toString()
        assertTrue(offMeta.contains("12.34"))
        assertTrue(offMeta.contains("17:30 供水"))

        val endingRv =
            HotWaterWidgetProvider.build(
                ctx,
                state,
                optionsOf(240, 72),
                now = java.time.LocalDateTime.of(2026, 12, 27, 13, 50),
            )
        val endingMeta =
            endingRv
                .apply(ctx, FrameLayout(ctx))
                .findViewById<TextView>(R.id.hw_meta)
                .text
                .toString()
        assertTrue(endingMeta.contains("12.34"))
        assertTrue(endingMeta.contains("即将停水"))
    }

    @Test
    fun offHoursClosedTapLaunchesOverlayWhileInHoursAndValveOpenToggleDirectly() {
        val app = ctx.gokeApp
        val shadowApp = Shadows.shadowOf(app)
        shadowApp.grantPermissions(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
        )

        val original = app.hotWater
        try {
            // 1. Off-hours + bound closed -> launches WidgetOverlayActivity in hotwater_off_hours mode, 0 toggleValve calls
            val offHoursFake = HydratingHotWaterAdapter(hydratedState = boundIdleState(), gate = CompletableDeferred(Unit))
            setHotWater(app, offHoursFake)
            WidgetActionReceiver.hotWaterNowProvider = { LocalDateTime.of(2026, 12, 27, 15, 0) }
            shadowApp.clearNextStartedActivities()

            WidgetActionReceiver().onReceive(
                ctx,
                Intent(ctx, WidgetActionReceiver::class.java).setAction(HotWaterWidgetProvider.ACTION_TOGGLE),
            )
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val overlayLaunch = shadowApp.nextStartedActivity
            assertNotNull("Expected off-hours closed tap to launch WidgetOverlayActivity", overlayLaunch)
            assertEquals(WidgetOverlayActivity::class.java.name, overlayLaunch?.component?.className)
            assertEquals(
                OverlayTarget.HotWaterOffHoursConfirm,
                WidgetOverlayActivity.parseTarget(overlayLaunch),
            )
            assertEquals(0, offHoursFake.toggleValveCalls)

            // 2. In-hours + bound closed -> calls toggleValve() directly without launching overlay
            val inHoursFake = HydratingHotWaterAdapter(hydratedState = boundIdleState(), gate = CompletableDeferred(Unit))
            setHotWater(app, inHoursFake)
            WidgetActionReceiver.hotWaterNowProvider = { LocalDateTime.of(2026, 12, 27, 13, 0) }
            shadowApp.clearNextStartedActivities()

            WidgetActionReceiver().onReceive(
                ctx,
                Intent(ctx, WidgetActionReceiver::class.java).setAction(HotWaterWidgetProvider.ACTION_TOGGLE),
            )
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertNull(shadowApp.nextStartedActivity)
            assertEquals(1, inHoursFake.toggleValveCalls)

            // 3. Off-hours + VALVE_OPEN -> closes immediately without launching overlay
            val openState = boundIdleState().copy(phase = HotWaterPhase.VALVE_OPEN)
            val openFake = HydratingHotWaterAdapter(hydratedState = openState, gate = CompletableDeferred(Unit))
            setHotWater(app, openFake)
            WidgetActionReceiver.hotWaterNowProvider = { LocalDateTime.of(2026, 12, 27, 15, 0) }
            shadowApp.clearNextStartedActivities()

            WidgetActionReceiver().onReceive(
                ctx,
                Intent(ctx, WidgetActionReceiver::class.java).setAction(HotWaterWidgetProvider.ACTION_TOGGLE),
            )
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertNull(shadowApp.nextStartedActivity)
            assertEquals(1, openFake.toggleValveCalls)
        } finally {
            setHotWater(app, original)
        }
    }

    @Test
    fun offHoursOverlayConfirmCallsToggleValveAndDismisses() {
        val app = ctx.gokeApp
        val original = app.hotWater
        val fake =
            HydratingHotWaterAdapter(
                hydratedState = boundIdleState(),
                gate = CompletableDeferred(Unit),
                toggleResult = HotWaterOpResult(ok = true, phase = HotWaterPhase.VALVE_OPEN),
            )
        setHotWater(app, fake)
        WidgetOverlayActivity.hotWaterNowProvider = { LocalDateTime.of(2026, 12, 27, 15, 0) }
        var dismissed = false
        try {
            composeRule.setContent {
                GokeTheme(app.settings.value, transparentBackground = true) {
                    WidgetOverlayRoot(
                        app = app,
                        ready = false,
                        snap = Snapshot(),
                        target = OverlayTarget.HotWaterOffHoursConfirm,
                        onChangeTarget = {},
                        onOpenInApp = {},
                        onDismiss = { dismissed = true },
                    )
                }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithText(ctx.getString(R.string.hotwater_off_hours_title)).assertIsDisplayed()
            composeRule
                .onNodeWithText(
                    ctx.getString(R.string.hotwater_off_hours_body, "17:30", "17:30–24:00"),
                ).assertIsDisplayed()

            composeRule.onNodeWithText(ctx.getString(R.string.hotwater_off_hours_force_open)).performClick()
            composeRule.waitForIdle()
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertEquals(1, fake.toggleValveCalls)
            assertTrue("Expected overlay to dismiss after confirming", dismissed)
        } finally {
            setHotWater(app, original)
        }
    }

    @Test
    fun offHoursOverlayCancelDismissesWithoutCallingToggleValve() {
        val app = ctx.gokeApp
        val original = app.hotWater
        val fake = HydratingHotWaterAdapter(hydratedState = boundIdleState(), gate = CompletableDeferred(Unit))
        setHotWater(app, fake)
        WidgetOverlayActivity.hotWaterNowProvider = { LocalDateTime.of(2026, 12, 27, 15, 0) }
        var dismissed = false
        try {
            composeRule.setContent {
                GokeTheme(app.settings.value, transparentBackground = true) {
                    WidgetOverlayRoot(
                        app = app,
                        ready = false,
                        snap = Snapshot(),
                        target = OverlayTarget.HotWaterOffHoursConfirm,
                        onChangeTarget = {},
                        onOpenInApp = {},
                        onDismiss = { dismissed = true },
                    )
                }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithText(ctx.getString(R.string.cancel)).performClick()
            composeRule.waitForIdle()
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertEquals(0, fake.toggleValveCalls)
            assertTrue("Expected overlay to dismiss after canceling", dismissed)
        } finally {
            setHotWater(app, original)
        }
    }

    private class HydratingHotWaterAdapter(
        private val hydratedState: HotWaterState,
        private val gate: CompletableDeferred<Unit>,
        private val toggleResult: HotWaterOpResult? = null,
    ) : HotWaterAdapter {
        private val _state = MutableStateFlow(HotWaterState())
        override val isSupported: Boolean = true
        override val state: StateFlow<HotWaterState> = _state
        var ensureHydratedCalls: Int = 0
            private set
        var toggleValveCalls: Int = 0
            private set

        override fun hydrate() = Unit

        override suspend fun ensureHydrated() {
            ensureHydratedCalls++
            gate.await()
            _state.value = hydratedState
        }

        override suspend fun sendSmsCode(phone: String): HotWaterOpResult = HotWaterOpResult(ok = false, phase = _state.value.phase)

        override suspend fun loginWithPassword(
            phone: String,
            password: String,
        ): HotWaterOpResult = HotWaterOpResult(ok = false, phase = _state.value.phase)

        override suspend fun loginWithSms(
            phone: String,
            code: String,
        ): HotWaterOpResult = HotWaterOpResult(ok = false, phase = _state.value.phase)

        override suspend fun bindWithUserId(
            userId: String,
            uuid: String,
        ): HotWaterOpResult = HotWaterOpResult(ok = false, phase = _state.value.phase)

        override fun unbind() = Unit

        override fun updateArrearsConfig(
            enabled: Boolean,
            thresholdYuan: Int,
        ) = Unit

        override fun updateShowerNotifyEnabled(enabled: Boolean) = Unit

        override fun cachedShowerRecords(): List<HotWaterShowerRecord> = emptyList()

        override suspend fun refreshStatusAndCheckArrears(probeBle: Boolean): HotWaterOpResult = HotWaterOpResult(ok = false, phase = _state.value.phase)

        override suspend fun fetchOrders(
            all: Boolean,
            pageIndex: Int,
        ): HotWaterApiResult<HotWaterOrderPage> = HotWaterApiResult.Ok(HotWaterOrderPage(emptyList()))

        override suspend fun toggleValve(): HotWaterOpResult {
            toggleValveCalls++
            return toggleResult ?: HotWaterOpResult(ok = false, phase = _state.value.phase)
        }
    }
}
