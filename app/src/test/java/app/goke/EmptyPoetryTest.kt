package app.goke

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.goke.ui.EmptyPoetry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class EmptyPoetryTest {
    private val app: Application get() = ApplicationProvider.getApplicationContext()

    @Test
    fun widthTierMappingFollowsDpThresholds() {
        assertEquals(EmptyPoetry.WidthTier.MICRO, EmptyPoetry.tierForWidthDp(72))
        assertEquals(EmptyPoetry.WidthTier.MICRO, EmptyPoetry.tierForWidthDp(200, ultraCompact = true))
        assertEquals(EmptyPoetry.WidthTier.SHORT, EmptyPoetry.tierForWidthDp(140))
        assertEquals(EmptyPoetry.WidthTier.SHORT, EmptyPoetry.tierForWidthDp(220, compact = true))
        assertEquals(EmptyPoetry.WidthTier.MEDIUM, EmptyPoetry.tierForWidthDp(210))
        assertEquals(EmptyPoetry.WidthTier.WIDE, EmptyPoetry.tierForWidthDp(280))
        assertEquals(EmptyPoetry.WidthTier.WIDE, EmptyPoetry.tierForWidthDp(0))
    }

    @Test
    fun everyKindExpandsMonotonicallyAcrossWidthTiers() {
        val date = LocalDate.of(2026, 12, 14)
        for (kind in EmptyPoetry.Kind.entries) {
            val micro = EmptyPoetry.pick(app, kind, EmptyPoetry.WidthTier.MICRO, date, multiline = false)
            val short = EmptyPoetry.pick(app, kind, EmptyPoetry.WidthTier.SHORT, date, multiline = false)
            val medium = EmptyPoetry.pick(app, kind, EmptyPoetry.WidthTier.MEDIUM, date, multiline = false)
            val wide = EmptyPoetry.pick(app, kind, EmptyPoetry.WidthTier.WIDE, date, multiline = false)

            assertTrue("$kind micro should be non-blank", micro.isNotBlank())
            assertTrue("$kind micro ($micro) <= short ($short)", micro.length <= short.length)
            assertTrue("$kind short ($short) <= medium ($medium)", short.length <= medium.length)
            assertTrue("$kind medium ($medium) <= wide ($wide)", medium.length <= wide.length)
            assertFalse("$kind single-line wide must not contain newline", wide.contains('\n'))
        }
    }

    @Test
    fun dailyRotationIsDeterministicAndCyclesAcrossDays() {
        val d1 = LocalDate.of(2026, 12, 14)
        val d2 = d1.plusDays(1)
        val p1a = EmptyPoetry.pick(app, EmptyPoetry.Kind.PARCEL, EmptyPoetry.WidthTier.MEDIUM, d1)
        val p1b = EmptyPoetry.pick(app, EmptyPoetry.Kind.PARCEL, EmptyPoetry.WidthTier.MEDIUM, d1)
        val p2 = EmptyPoetry.pick(app, EmptyPoetry.Kind.PARCEL, EmptyPoetry.WidthTier.MEDIUM, d2)

        assertEquals(p1a, p1b)
        assertTrue("Expected distinct poem on next day: $p1a vs $p2", p1a != p2)
    }
}
