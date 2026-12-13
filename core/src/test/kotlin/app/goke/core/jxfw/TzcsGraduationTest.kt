package app.goke.core.jxfw

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TzcsGraduationTest {
    @Test
    fun `no data returns NO_DATA with baseline thresholds`() {
        val est = TzcsGraduationEstimator.estimate(listOf(null, null, null, null))
        assertEquals(0, est.recordedCount)
        assertEquals(4, est.remainingCount)
        assertNull(est.lowerAvg)
        assertNull(est.finalScore)
        assertEquals(0.0, est.currentWeightedProgress)
        assertEquals(50.0, est.neededPerRemainingForGrad)
        assertEquals(60.0, est.neededPerRemainingForPass)
        assertNull(est.neededSeniorIfKeepPaceForGrad)
        assertEquals(TzcsGraduationStatus.NO_DATA, est.status)
    }

    @Test
    fun `freshman with solid score is comfortable`() {
        val est = TzcsGraduationEstimator.estimate(listOf(68.0, null, null, null))
        assertEquals(1, est.recordedCount)
        assertEquals(3, est.remainingCount)
        assertEquals(68.0, est.lowerAvg)
        assertEquals(11.3, est.currentWeightedProgress)
        // (50 - 68/6) / (5/6) = (300 - 68) / 5 = 46.4
        assertEquals(46.4, est.neededPerRemainingForGrad)
        // (60 - 68/6) / (5/6) = (360 - 68) / 5 = 58.4
        assertEquals(58.4, est.neededPerRemainingForPass)
        // Keep pace 68 -> senior needs 100 - 68 = 32.0
        assertEquals(32.0, est.neededSeniorIfKeepPaceForGrad)
        assertEquals(52.0, est.neededSeniorIfKeepPaceForPass)
        assertEquals(TzcsGraduationStatus.COMFORTABLE, est.status)
        assertFalse(est.isOnlySeniorRemaining)
    }

    @Test
    fun `sophomore with low scores enters moderate zone`() {
        val est = TzcsGraduationEstimator.estimate(listOf(35.0, 40.0, null, null))
        assertEquals(2, est.recordedCount)
        assertEquals(2, est.remainingCount)
        assertEquals(37.5, est.lowerAvg)
        // secured = 0.5 * (75/3) = 12.5, remWeight = 0.5*(1/3) + 0.5 = 2/3
        // neededGrad = (50 - 12.5) / (2/3) = 56.25 -> ceil1 56.3
        assertEquals(56.3, est.neededPerRemainingForGrad)
        assertEquals(TzcsGraduationStatus.COMFORTABLE, est.status)
        // If keep pace 37.5 -> senior needs 62.5
        assertEquals(62.5, est.neededSeniorIfKeepPaceForGrad)
    }

    @Test
    fun `junior with low lower average triggers high risk for senior year`() {
        val est = TzcsGraduationEstimator.estimate(listOf(18.0, 15.0, 12.0, null))
        assertEquals(3, est.recordedCount)
        assertEquals(1, est.remainingCount)
        assertTrue(est.isOnlySeniorRemaining)
        assertEquals(15.0, est.lowerAvg)
        assertEquals(7.5, est.currentWeightedProgress)
        // senior needs 100 - 15 = 85.0 for grad, 120 - 15 = 105.0 for pass
        assertEquals(85.0, est.neededPerRemainingForGrad)
        assertEquals(105.0, est.neededPerRemainingForPass)
        assertEquals(85.0, est.neededSeniorIfKeepPaceForGrad)
        assertEquals(TzcsGraduationStatus.HIGH_RISK, est.status)
    }

    @Test
    fun `junior with zero lower average triggers critical status`() {
        val est = TzcsGraduationEstimator.estimate(listOf(0.0, 0.0, 0.0, null))
        assertEquals(100.0, est.neededPerRemainingForGrad)
        assertEquals(TzcsGraduationStatus.HIGH_RISK, est.status)

        // Edge: only 1 lower year left with 0 senior already recorded -> critical (>100 needed)
        val estCritical = TzcsGraduationEstimator.estimate(listOf(0.0, 0.0, null, 40.0))
        // secured = 20, remWeight = 1/6, needed = (50 - 20) * 6 = 180
        assertEquals(180.0, estCritical.neededPerRemainingForGrad)
        assertEquals(TzcsGraduationStatus.CRITICAL, estCritical.status)
    }

    @Test
    fun `junior with 100+ average is already safe for graduation`() {
        val est = TzcsGraduationEstimator.estimate(listOf(102.0, 100.0, 101.0, null))
        assertEquals(101.0, est.lowerAvg)
        assertEquals(50.5, est.currentWeightedProgress)
        assertEquals(0.0, est.neededPerRemainingForGrad)
        assertEquals(19.0, est.neededPerRemainingForPass)
        assertEquals(TzcsGraduationStatus.SAFE_GRADUATED, est.status)
    }

    @Test
    fun `all four years completed computes exact weighted final score and status`() {
        // (70 + 80 + 90) / 3 * 0.5 + 84 * 0.5 = 40 + 42 = 82.0 -> FINAL_GOOD
        val good = TzcsGraduationEstimator.estimate(listOf(70.0, 80.0, 90.0, 84.0))
        assertEquals(82.0, good.finalScore)
        assertEquals(0, good.remainingCount)
        assertEquals(TzcsGraduationStatus.FINAL_GOOD, good.status)

        // (50 + 50 + 50) / 3 * 0.5 + 56 * 0.5 = 25 + 28 = 53.0 -> FINAL_GRAD_ONLY
        val gradOnly = TzcsGraduationEstimator.estimate(listOf(50.0, 50.0, 50.0, 56.0))
        assertEquals(53.0, gradOnly.finalScore)
        assertEquals(TzcsGraduationStatus.FINAL_GRAD_ONLY, gradOnly.status)

        // (40 + 40 + 40) / 3 * 0.5 + 48 * 0.5 = 20 + 24 = 44.0 -> FINAL_FAIL
        val fail = TzcsGraduationEstimator.estimate(listOf(40.0, 40.0, 40.0, 48.0))
        assertEquals(44.0, fail.finalScore)
        assertEquals(TzcsGraduationStatus.FINAL_FAIL, fail.status)

        // (92 + 94 + 90) / 3 * 0.5 + 96 * 0.5 = 46 + 48 = 94.0 -> FINAL_EXCELLENT
        val excellent = TzcsGraduationEstimator.estimate(listOf(92.0, 94.0, 90.0, 96.0))
        assertEquals(94.0, excellent.finalScore)
        assertEquals(TzcsGraduationStatus.FINAL_EXCELLENT, excellent.status)
    }

    @Test
    fun `scoresFromReports aligns by GDUT student id entry year and falls back chronologically`() {
        val reports =
            listOf(
                TzcsYearReport(year = 2024, studentNo = "3122001234", totalScore = "78.5"),
                TzcsYearReport(year = 2022, studentNo = "3122001234", totalScore = "72.0"),
            )
        // Entry year 2022 -> 2022 is index 0 (大一), 2024 is index 2 (大三)
        val aligned = TzcsGraduationEstimator.scoresFromReports(reports)
        assertEquals(listOf(72.0, null, 78.5, null), aligned)

        // Unknown student id format -> chronological slots 0, 1
        val fallback =
            TzcsGraduationEstimator.scoresFromReports(
                listOf(
                    TzcsYearReport(year = 2024, totalScore = "80.0"),
                    TzcsYearReport(year = 2023, totalScore = "74.0"),
                ),
            )
        assertEquals(listOf(74.0, 80.0, null, null), fallback)
    }
}
