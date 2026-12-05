package app.goke.core.jxfw

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class JxfwPlanTest {
    private fun grade(
        term: String = "202501",
        code: String = "A1",
        name: String = "课程",
        credit: Double = 1.0,
        score: String = "90",
        gpa: Double? = 4.0,
        category: String = "专业基础课",
    ) = JxfwGrade(
        term = term,
        code = code,
        name = name,
        credit = credit,
        score = score,
        gpa = gpa,
        category = category,
    )

    @Test
    fun planCourseCounts() {
        val grades = listOf(grade(code = "A1"), grade(code = "B2", name = "另一门"))
        assertEquals(
            setOf(grades[0].filterKey, grades[1].filterKey),
            JxfwParse.countedGradeKeys(listOf("A1", "B2"), grades),
        )
        // 课程编号前后空白不影响命中
        assertEquals(setOf(grades[0].filterKey), JxfwParse.countedGradeKeys(listOf(" A1 "), grades))
    }

    @Test
    fun electiveOutsidePlanCounts() {
        // 公共选修课跨专业通用，即使不在培养方案内也计入
        val elective = grade(code = "X9", name = "大学美育(1)", category = "公共选修课")
        assertEquals(setOf(elective.filterKey), JxfwParse.countedGradeKeys(emptyList(), listOf(elective)))
    }

    @Test
    fun nonPlanNonElectiveIsExcluded() {
        // 旧口径（学籍异动 + 课程性质）会误判的就是这类：既不在当前培养方案内、也不是公共选修课
        val grades =
            listOf(
                grade(code = "A1", name = "专业导论"),
                grade(code = "Z1", name = "无机化学(1)", category = "专业基础课"),
                grade(code = "Z2", name = "无机化学实验(1)", category = "实验实习实训"),
                grade(code = "Z3", name = "人工智能基础", category = "公共基础课"),
                grade(code = "Z4", name = "类别缺失课"),
            )
        assertEquals(setOf(grades[0].filterKey), JxfwParse.countedGradeKeys(listOf("A1"), grades))
    }

    @Test
    fun zeroOrMissingGpaIsExcluded() {
        val passed = grade(code = "A1", name = "通过")
        val failed = grade(code = "A2", name = "未通过", score = "0", gpa = 0.0)
        val pending = grade(code = "A3", name = "未出分", score = "", gpa = null)
        val grades = listOf(passed, failed, pending)
        assertEquals(setOf(passed.filterKey), JxfwParse.countedGradeKeys(listOf("A1", "A2", "A3"), grades))
    }

    @Test
    fun repeatedCourseTakesHighestGpa() {
        val older = grade(term = "202401", code = "A1", name = "高等数学(1)", credit = 4.0, gpa = 4.0)
        val newer = grade(term = "202501", code = "A1", name = "高等数学(1)", credit = 5.0, gpa = 4.9)
        assertEquals(
            setOf(newer.filterKey),
            JxfwParse.countedGradeKeys(listOf("A1"), listOf(older, newer)),
        )
        // 绩点并列时取学期代码较大（较新）的一条
        val tied = grade(term = "202502", code = "A1", name = "高等数学(1)", credit = 5.0, gpa = 4.0)
        assertEquals(
            setOf(tied.filterKey),
            JxfwParse.countedGradeKeys(listOf("A1"), listOf(older, tied)),
        )
    }

    @Test
    fun blankCodeGroupsByName() {
        val older = grade(term = "202401", code = "", name = "同名课", category = "公共选修课", gpa = 3.0)
        val newer = grade(term = "202501", code = "", name = "同名课", category = "公共选修课", gpa = 4.2)
        val other = grade(term = "202501", code = "", name = "另一门课", category = "公共选修课", gpa = 3.1)
        assertEquals(
            setOf(newer.filterKey, other.filterKey),
            JxfwParse.countedGradeKeys(emptyList(), listOf(older, newer, other)),
        )
    }

    @Test
    fun countedKeysKeepOriginalOrder() {
        val first = grade(code = "A1", name = "一")
        val skipped = grade(code = "Z1", name = "不在方案")
        val second = grade(code = "A2", name = "二")
        assertEquals(
            listOf(first.filterKey, second.filterKey),
            JxfwParse.countedGradeKeys(listOf("A1", "A2"), listOf(first, skipped, second)).toList(),
        )
    }

    @Test
    fun shouldFetchPlanIsSilentAndYearly() {
        val today = LocalDate.of(2026, 10, 1)
        // 当前方案代码拿不到 → 无法判定，保持缓存
        assertFalse(
            JxfwParse.shouldFetchPlan(
                cachedPlanId = "P1",
                currentPlanId = "",
                lastFetchedAt = LocalDate.of(2025, 6, 20),
                lastAttemptAt = LocalDate.of(2025, 6, 20),
                today = today,
            ),
        )
        // 失败后 7 天冷却内不重试
        assertFalse(
            JxfwParse.shouldFetchPlan(
                cachedPlanId = "P1",
                currentPlanId = "P1",
                lastFetchedAt = null,
                lastAttemptAt = LocalDate.of(2026, 9, 28),
                today = today,
            ),
        )
        // 方案代码变了（转专业 / 大类分专业）→ 立刻重拉
        assertTrue(
            JxfwParse.shouldFetchPlan(
                cachedPlanId = "P1",
                currentPlanId = "P2",
                lastFetchedAt = LocalDate.of(2026, 9, 20),
                lastAttemptAt = LocalDate.of(2026, 9, 20),
                today = today,
            ),
        )
        // 从未成功抓过 → 补抓
        assertTrue(
            JxfwParse.shouldFetchPlan(
                cachedPlanId = "P1",
                currentPlanId = "P1",
                lastFetchedAt = null,
                lastAttemptAt = null,
                today = today,
            ),
        )
        // 9 月 15 日前不拉
        assertFalse(
            JxfwParse.shouldFetchPlan(
                cachedPlanId = "P1",
                currentPlanId = "P1",
                lastFetchedAt = LocalDate.of(2025, 6, 20),
                lastAttemptAt = LocalDate.of(2025, 6, 20),
                today = LocalDate.of(2026, 9, 14),
            ),
        )
        // 过 9 月 15 日且上次成功早于当年 9 月 1 日 → 一年一次
        assertTrue(
            JxfwParse.shouldFetchPlan(
                cachedPlanId = "P1",
                currentPlanId = "P1",
                lastFetchedAt = LocalDate.of(2025, 6, 20),
                lastAttemptAt = LocalDate.of(2025, 6, 20),
                today = today,
            ),
        )
        // 当年 9 月 1 日之后已抓过 → 不重复拉
        assertFalse(
            JxfwParse.shouldFetchPlan(
                cachedPlanId = "P1",
                currentPlanId = "P1",
                lastFetchedAt = LocalDate.of(2026, 9, 2),
                lastAttemptAt = LocalDate.of(2026, 9, 2),
                today = today,
            ),
        )
    }

    private fun round4(value: Double): Double = Math.round(value * 10_000.0) / 10_000.0

    @Test
    fun officialTranscriptRegression() {
        // 真实账号实测数据：39 行成绩 + 当前专业培养方案 85 门（硬编码，不读文件）。
        val planCodes =
            listOf(
                "TMP0923",
                "TMP4895",
                "TMP5019",
                "TMP0920",
                "TMP12223",
                "TMP12902",
                "TMP2787",
                "TMP5194",
                "TMP0597",
                "TMP2756",
                "TMP2761",
                "TMP5241",
                "TMP11524",
                "TMP0897",
                "TMP4226",
                "TMP4911",
                "TMP6087",
                "TMP7185",
                "TMP9625",
                "TMP11934",
                "TMP11754",
                "TMP1757",
                "TMP3540",
                "TMP0459",
                "TMP4738",
                "TMP8385",
                "TMP11522",
                "TMP11162",
                "TMP7010",
                "TMP0441",
                "TMP0801",
                "TMP0928",
                "TMP11544",
                "TMP3230",
                "TMP6804",
                "TMP7484",
                "TMP0919",
                "TMP12222",
                "TMP1859",
                "TMP5239",
                "TMP4892",
                "TMP4897",
                "TMP5022",
                "TMP5240",
                "TMP1643",
                "TMP12712",
                "TMP12912",
                "TMP2789",
                "TMP0596",
                "TMP0598",
                "TMP2758",
                "TMP4072",
                "TMP0147",
                "TMP2771",
                "TMP2754",
                "TMP4909",
                "TMP4912",
                "TMP7184",
                "TMP8741",
                "TMP11922",
                "TMP11959",
                "TMP4904",
                "TMP0458",
                "TMP0460",
                "TMP9807",
                "TMP2750",
                "TMP11244",
                "TMP0444",
                "TMP6989",
                "TMP0915",
                "TMP11240",
                "TMP1673",
                "TMP3234",
                "TMP5238",
                "TMP6146",
                "TMP6943",
                "TMP8438",
                "TMP0910",
                "TMP0929",
                "TMP11503",
                "TMP11545",
                "TMP1674",
                "TMP3411",
                "TMP5978",
                "TMP11420",
            )
        val grades =
            listOf(
                JxfwGrade(term = "202401", code = "TMP6943", name = "专业导论", credit = 1.0, score = "89", gpa = 3.9, category = "专业基础课"),
                JxfwGrade(term = "202401", code = "TMP3234", name = "军训", credit = 2.0, score = "良好", gpa = 3.5, category = "实验实习实训"),
                JxfwGrade(term = "202401", code = "TMP5642", name = "无机化学(1)", credit = 2.0, score = "91", gpa = 4.1, category = "专业基础课"),
                JxfwGrade(term = "202401", code = "TMP5645", name = "无机化学实验(1)", credit = 0.5, score = "91", gpa = 4.1, category = "实验实习实训"),
                JxfwGrade(term = "202401", code = "TMP11578", name = "人工智能基础：科学与工程", credit = 2.0, score = "97", gpa = 4.7, category = "公共基础课"),
                JxfwGrade(term = "202401", code = "TMP5238", name = "体育(1)", credit = 1.0, score = "94", gpa = 4.4, category = "公共基础课"),
                JxfwGrade(term = "202401", code = "TMP1673", name = "高等数学(1)", credit = 4.0, score = "90", gpa = 4.0, category = "公共基础课"),
                JxfwGrade(term = "202401", code = "TMP11503", name = "思想道德与法治", credit = 3.0, score = "80", gpa = 3.0, category = "公共基础课"),
                JxfwGrade(term = "202401", code = "TMP3230", name = "军事理论", credit = 2.0, score = "80", gpa = 3.0, category = "公共基础课"),
                JxfwGrade(term = "202401", code = "TMP0928", name = "大学英语(1)", credit = 3.0, score = "97", gpa = 4.7, category = "公共基础课"),
                JxfwGrade(term = "202401", code = "TMP11544", name = "国家安全教育", credit = 1.0, score = "80", gpa = 3.0, category = "公共基础课"),
                JxfwGrade(term = "202401", code = "TMP0915", name = "大学生职业规划与创业教育", credit = 1.0, score = "87", gpa = 3.7, category = "公共基础课"),
                JxfwGrade(term = "202402", code = "TMP0919", name = "大学物理(1)", credit = 2.5, score = "90", gpa = 4.0, category = "公共基础课"),
                JxfwGrade(term = "202402", code = "TMP1674", name = "高等数学(2)", credit = 4.0, score = "93", gpa = 4.3, category = "公共基础课"),
                JxfwGrade(term = "202402", code = "TMP5239", name = "体育(2)", credit = 1.0, score = "82", gpa = 3.2, category = "公共基础课"),
                JxfwGrade(term = "202402", code = "TMP5646", name = "无机化学实验(2)", credit = 0.5, score = "90", gpa = 4.0, category = "实验实习实训"),
                JxfwGrade(term = "202402", code = "TMP0929", name = "大学英语(2)", credit = 3.0, score = "85", gpa = 3.5, category = "公共基础课"),
                JxfwGrade(term = "202402", code = "TMP6546", name = "有机化学实验(1)", credit = 0.5, score = "91", gpa = 4.1, category = "实验实习实训"),
                JxfwGrade(term = "202402", code = "TMP6804", name = "中国近现代史纲要", credit = 3.0, score = "95", gpa = 4.5, category = "公共基础课"),
                JxfwGrade(term = "202402", code = "TMP11545", name = "\"四史\"大视野", credit = 1.0, score = "96", gpa = 4.6, category = "公共选修课"),
                JxfwGrade(term = "202402", code = "TMP6543", name = "有机化学(1)", credit = 2.5, score = "88", gpa = 3.8, category = "专业基础课"),
                JxfwGrade(term = "202402", code = "TMP0073", name = "C语言程序设计", credit = 1.5, score = "60", gpa = 1.0, category = "公共选修课"),
                JxfwGrade(term = "202402", code = "TMP5643", name = "无机化学(2)", credit = 2.0, score = "85", gpa = 3.5, category = "专业基础课"),
                JxfwGrade(term = "202402", code = "TMP9945", name = "爱情心理学", credit = 1.5, score = "94", gpa = 4.4, category = "公共选修课"),
                JxfwGrade(term = "202402", code = "TMP11935", name = "数学建模创新与创业实践", credit = 1.5, score = "0", gpa = 0.0, category = "公共选修课"),
                JxfwGrade(term = "202402", code = "TMP12222", name = "大学美育(1)", credit = 1.5, score = "97", gpa = 4.7, category = "公共选修课"),
                JxfwGrade(term = "202501", code = "TMP11936", name = "数学建模双创提升实践", credit = 1.5, score = "0", gpa = 0.0, category = "公共选修课"),
                JxfwGrade(term = "202501", code = "TMP11935", name = "数学建模创新与创业实践", credit = 1.5, score = "0", gpa = 0.0, category = "公共选修课"),
                JxfwGrade(term = "202501", code = "TMP7484", name = "程序设计课程设计", credit = 1.0, score = "优秀", gpa = 4.5, category = "设计(论文)"),
                JxfwGrade(term = "202501", code = "TMP0801", name = "程序设计", credit = 3.0, score = "96", gpa = 4.6, category = "专业基础课"),
                JxfwGrade(term = "202501", code = "TMP8438", name = "程序设计实验", credit = 1.0, score = "优秀", gpa = 4.5, category = "实验实习实训"),
                JxfwGrade(term = "202501", code = "TMP1673", name = "高等数学(1)", credit = 5.0, score = "99", gpa = 4.9, category = "公共基础课"),
                JxfwGrade(term = "202501", code = "TMP6943", name = "专业导论", credit = 1.0, score = "88", gpa = 3.8, category = "专业基础课"),
                JxfwGrade(term = "202502", code = "TMP1859", name = "工程训练", credit = 1.5, score = "84", gpa = 3.4, category = "实验实习实训"),
                JxfwGrade(term = "202502", code = "TMP11420", name = "Python数值分析", credit = 2.0, score = "97", gpa = 4.7, category = "专业基础课"),
                JxfwGrade(term = "202502", code = "TMP3411", name = "离散数学", credit = 3.0, score = "93", gpa = 4.3, category = "专业基础课"),
                JxfwGrade(term = "202502", code = "TMP1674", name = "高等数学(2)", credit = 5.5, score = "94", gpa = 4.4, category = "公共基础课"),
                JxfwGrade(term = "202502", code = "TMP5978", name = "线性代数", credit = 2.5, score = "96", gpa = 4.6, category = "公共基础课"),
                JxfwGrade(term = "202601", code = "TMP11316", name = "晶体世界与生活", credit = 1.5, score = "99", gpa = 4.9, category = "公共选修课"),
            )
        assertEquals(39, grades.size)

        val keys = JxfwParse.countedGradeKeys(planCodes, grades)
        val counted = grades.filter { it.filterKey in keys }

        // 与门户官方成绩单逐行一致：26 门 / 55.0 学分 / 加权均绩 4.1055
        assertEquals(26, counted.size)
        assertEquals(55.0, counted.sumOf { it.credit ?: 0.0 })
        val credits = counted.sumOf { it.credit ?: 0.0 }
        val points = counted.sumOf { (it.credit ?: 0.0) * (it.gpa ?: 0.0) }
        assertEquals(4.1055, round4(points / credits))

        // 旧口径误判的 3 门（转专业前的专业基础课）必须被排除
        assertFalse(counted.any { it.name == "无机化学(1)" })
        assertFalse(counted.any { it.name == "有机化学(1)" })
        assertFalse(counted.any { it.name == "无机化学(2)" })
        // 同一编号跨学期重修只留绩点最高的一条
        assertEquals(1, counted.count { it.code == "TMP1673" })
        assertEquals(1, counted.count { it.code == "TMP1674" })
        assertEquals(1, counted.count { it.code == "TMP6943" })
        // 方案外但属公共选修课、且绩点 > 0 的行仍计入
        assertTrue(counted.any { it.code == "TMP11316" })
        assertTrue(counted.any { it.code == "TMP9945" })
        // 0 分的公共选修课不计入
        assertFalse(counted.any { it.code == "TMP11935" })
        assertFalse(counted.any { it.code == "TMP11936" })
    }

    @Test
    fun preTransferKeysAreOutsidePlanNonElective() {
        val inPlan = grade(code = "A1", name = "专业导论")
        val outOfPlan = grade(code = "Z1", name = "无机化学(1)", category = "专业基础课")
        val outOfPlanPublic = grade(code = "Z3", name = "人工智能基础", category = "公共基础课")
        val elective = grade(code = "X9", name = "大学美育(1)", category = "公共选修课")
        val failedInPlan = grade(code = "A2", name = "高等数学", gpa = 0.0, score = "0")
        val grades = listOf(inPlan, outOfPlan, outOfPlanPublic, elective, failedInPlan)

        // 方案外且非公共选修课 → 转专业前；方案内（含未通过）与公共选修课都不算
        assertEquals(
            setOf(outOfPlan.filterKey, outOfPlanPublic.filterKey),
            JxfwParse.preTransferGradeKeys(listOf("A1", "A2"), grades),
        )
        // 课程编号前后空白不影响命中
        assertEquals(
            setOf(outOfPlan.filterKey, outOfPlanPublic.filterKey),
            JxfwParse.preTransferGradeKeys(listOf(" A1 ", "A2"), grades),
        )
    }

    @Test
    fun preTransferKeysEmptyWithoutPlan() {
        val grades = listOf(grade(code = "Z1", name = "无机化学(1)"))
        assertTrue(JxfwParse.preTransferGradeKeys(emptyList(), grades).isEmpty())
    }
}
