package app.goke.core.jxfw

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class TzcsCalculatorTest {
    @Test
    fun `empty input returns zero score and null rating`() {
        val result = TzcsCalculator.calculate(TzcsCalcInput())
        assertNull(result.bmi)
        assertEquals(0, result.completedCount)
        assertEquals(0.0, result.standardScore)
        assertEquals(0, result.bonusScore)
        assertEquals(0.0, result.totalScore)
        assertNull(result.rating)
        assertEquals(7, result.items.size)
    }

    @Test
    fun `bmi scoring matches male and female thresholds`() {
        assertEquals(80, TzcsCalculator.scoreBmi(17.8, TzcsGender.MALE))
        assertEquals(100, TzcsCalculator.scoreBmi(17.9, TzcsGender.MALE))
        assertEquals(100, TzcsCalculator.scoreBmi(23.9, TzcsGender.MALE))
        assertEquals(80, TzcsCalculator.scoreBmi(24.0, TzcsGender.MALE))
        assertEquals(80, TzcsCalculator.scoreBmi(27.9, TzcsGender.MALE))
        assertEquals(60, TzcsCalculator.scoreBmi(28.0, TzcsGender.MALE))

        assertEquals(80, TzcsCalculator.scoreBmi(17.1, TzcsGender.FEMALE))
        assertEquals(100, TzcsCalculator.scoreBmi(17.2, TzcsGender.FEMALE))
        assertEquals(100, TzcsCalculator.scoreBmi(23.9, TzcsGender.FEMALE))
        assertEquals(80, TzcsCalculator.scoreBmi(24.0, TzcsGender.FEMALE))
        assertEquals(60, TzcsCalculator.scoreBmi(28.0, TzcsGender.FEMALE))
    }

    @Test
    fun `male freshman perfect standard score equals 100 with zero bonus`() {
        val input =
            TzcsCalcInput(
                gender = TzcsGender.MALE,
                gradeLevel = TzcsGradeLevel.FRESHMAN,
                heightCm = 175.0,
                weightKg = 65.0, // BMI 21.2 -> 100
                vitalCapacityMl = 5040.0, // 100
                sprint50mSec = 6.7, // 100
                sitAndReachCm = 24.9, // 100
                standingLongJumpCm = 273.0, // 100
                strengthCount = 19, // 100, bonus 0
                enduranceSec = 197, // 3'17" -> 100, bonus 0
            )
        val result = TzcsCalculator.calculate(input)
        assertEquals(21.2, result.bmi)
        assertEquals(7, result.completedCount)
        assertEquals(100.0, result.standardScore)
        assertEquals(0, result.bonusScore)
        assertEquals(100.0, result.totalScore)
        assertEquals(TzcsRating.EXCELLENT, result.rating)
    }

    @Test
    fun `male junior upper-class thresholds are stricter than freshman`() {
        val input =
            TzcsCalcInput(
                gender = TzcsGender.MALE,
                gradeLevel = TzcsGradeLevel.JUNIOR,
                heightCm = 175.0,
                weightKg = 65.0, // 100
                vitalCapacityMl = 5040.0, // upper 100 is 5140 -> 95
                sprint50mSec = 6.7, // upper 100 is 6.6 -> 95
                sitAndReachCm = 24.9, // upper 100 is 25.1 -> 95
                standingLongJumpCm = 273.0, // upper 100 is 275 -> 95
                strengthCount = 19, // upper 100 is 20 -> 95
                enduranceSec = 197, // upper 100 is 195 -> 95
            )
        val result = TzcsCalculator.calculate(input)
        // 100*0.15 + 95*0.85 = 15 + 80.75 = 95.75 -> rounded 95.8
        assertEquals(95.8, result.standardScore)
        assertEquals(0, result.bonusScore)
        assertEquals(TzcsRating.EXCELLENT, result.rating)
    }

    @Test
    fun `male maximum bonus adds 20 points for total 120`() {
        val input =
            TzcsCalcInput(
                gender = TzcsGender.MALE,
                gradeLevel = TzcsGradeLevel.SOPHOMORE,
                heightCm = 175.0,
                weightKg = 65.0,
                vitalCapacityMl = 5500.0,
                sprint50mSec = 6.2,
                sitAndReachCm = 26.0,
                standingLongJumpCm = 280.0,
                strengthCount = 32, // 19 + 13 -> +10 max
                enduranceSec = 160, // 197 - 37 -> +10 max
            )
        val result = TzcsCalculator.calculate(input)
        assertEquals(100.0, result.standardScore)
        assertEquals(20, result.bonusScore)
        assertEquals(120.0, result.totalScore)
        assertEquals(TzcsRating.EXCELLENT, result.rating)
    }

    @Test
    fun `female senior partial bonus and pass grade`() {
        val input =
            TzcsCalcInput(
                gender = TzcsGender.FEMALE,
                gradeLevel = TzcsGradeLevel.SENIOR,
                heightCm = 165.0,
                weightKg = 55.0, // BMI 20.2 -> 100
                vitalCapacityMl = 2550.0, // upper 70
                sprint50mSec = 9.2, // upper 70
                sitAndReachCm = 13.0, // upper 70
                standingLongJumpCm = 167.0, // upper 70
                strengthCount = 61, // upper 100 is 57, +4 -> bonus +2
                enduranceSec = 186, // upper 100 is 196, -10s -> bonus +2
            )
        val result = TzcsCalculator.calculate(input)
        // 100*0.15 + 70*0.15 + 70*0.20 + 70*0.10 + 70*0.10 + 100*0.10 + 100*0.20 = 15 + 10.5 + 14 + 7 + 7 + 10 + 20 = 83.5
        assertEquals(83.5, result.standardScore)
        assertEquals(4, result.bonusScore)
        assertEquals(87.5, result.totalScore)
        assertEquals(TzcsRating.GOOD, result.rating)
    }

    @Test
    fun `failing metrics produce FAIL rating`() {
        val input =
            TzcsCalcInput(
                gender = TzcsGender.MALE,
                gradeLevel = TzcsGradeLevel.FRESHMAN,
                heightCm = 170.0,
                weightKg = 90.0, // BMI 31.1 -> 60
                vitalCapacityMl = 2200.0, // 0
                sprint50mSec = 10.5, // 0
                sitAndReachCm = -2.0, // 0
                standingLongJumpCm = 170.0, // 0
                strengthCount = 0, // 0
                enduranceSec = 400, // 0
            )
        val result = TzcsCalculator.calculate(input)
        assertEquals(9.0, result.standardScore)
        assertEquals(9.0, result.totalScore)
        assertEquals(TzcsRating.FAIL, result.rating)
    }

    @Test
    fun `endurance time parser supports multiple formats`() {
        assertEquals(225, TzcsCalculator.parseEnduranceSeconds("3'45\""))
        assertEquals(225, TzcsCalculator.parseEnduranceSeconds("3'45"))
        assertEquals(225, TzcsCalculator.parseEnduranceSeconds("3:45"))
        assertEquals(225, TzcsCalculator.parseEnduranceSeconds("3分45秒"))
        assertEquals(225, TzcsCalculator.parseEnduranceSeconds("3.45"))
        assertEquals(225, TzcsCalculator.parseEnduranceSeconds("225"))
        assertEquals("3'45\"", TzcsCalculator.formatEnduranceSeconds(225))
        assertEquals("4'05\"", TzcsCalculator.formatEnduranceSeconds(245))
        assertNull(TzcsCalculator.parseEnduranceSeconds("3'65"))
        assertNull(TzcsCalculator.parseEnduranceSeconds("abc"))
    }

    @Test
    fun `prefillFromReport extracts raw values and detects gender`() {
        val report =
            TzcsYearReport(
                year = 2025,
                items =
                    listOf(
                        TzcsItem(name = "身高", rawValue = "176.5cm"),
                        TzcsItem(name = "体重", rawValue = "68.0kg"),
                        TzcsItem(name = "肺活量", rawValue = "4500"),
                        TzcsItem(name = "50米跑", rawValue = "7.2"),
                        TzcsItem(name = "坐位体前屈", rawValue = "14.5"),
                        TzcsItem(name = "立定跳远", rawValue = "2.42"),
                        TzcsItem(name = "引体向上", rawValue = "14"),
                        TzcsItem(name = "1000米跑", rawValue = "3'50\""),
                    ),
            )
        val prefilled = TzcsCalculator.prefillFromReport(report, fallbackGender = TzcsGender.FEMALE)
        assertEquals(TzcsGender.MALE, prefilled.gender)
        assertEquals(176.5, prefilled.heightCm)
        assertEquals(68.0, prefilled.weightKg)
        assertEquals(4500.0, prefilled.vitalCapacityMl)
        assertEquals(7.2, prefilled.sprint50mSec)
        assertEquals(14.5, prefilled.sitAndReachCm)
        assertEquals(242.0, prefilled.standingLongJumpCm)
        assertEquals(14, prefilled.strengthCount)
        assertEquals(230, prefilled.enduranceSec)
    }
}
