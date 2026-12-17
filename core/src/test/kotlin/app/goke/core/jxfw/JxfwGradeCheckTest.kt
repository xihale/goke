package app.goke.core.jxfw

import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class JxfwGradeCheckTest {
    private val sem =
        Semester(
            id = "sem-1",
            name = "2026-2027 第一学期",
            week1Monday = LocalDate.of(2026, 8, 31),
            totalWeeks = 18,
            updatedAt = 1L,
        )

    private fun examEvent(
        id: String,
        title: String,
        start: LocalDateTime,
        end: LocalDateTime,
    ): Event =
        Event(
            id = id,
            title = title,
            start = start,
            end = end,
            kind = EventKind.EXAM,
            updatedAt = 1L,
        )

    @Test
    fun nonExamCoursesWithGradesDoNotSuppressPendingExamCheck() {
        val now = LocalDateTime.of(2027, 1, 20, 10, 0)
        val snap =
            Snapshot(
                semesters = listOf(sem),
                events =
                    listOf(
                        examEvent(
                            id = "jxfw-exam/202601/1001",
                            title = "考试：数据结构",
                            start = LocalDateTime.of(2027, 1, 10, 9, 0),
                            end = LocalDateTime.of(2027, 1, 10, 11, 0),
                        ),
                    ),
            )
        // 已有 3 门无统一考试课程的成绩（总数 3 > 考试数 1），但「数据结构」仍未出分
        val grades =
            listOf(
                JxfwGrade(term = "202601", code = "C1", name = "体育(1)", credit = 1.0, score = "88", gpa = 3.8),
                JxfwGrade(term = "202601", code = "C2", name = "数据结构实验", credit = 1.5, score = "优秀", gpa = 4.5),
                JxfwGrade(term = "202601", code = "C3", name = "音乐鉴赏", credit = 1.5, score = "92", gpa = 4.2),
            )

        val pending = JxfwGradeCheck.pendingExamsForGradeCheck(snap, now, grades)
        assertEquals(1, pending.size)
        assertEquals("数据结构", pending[0].title)
    }

    @Test
    fun respectsSevenDayDelayAndNinetyDayCutoff() {
        val now = LocalDateTime.of(2027, 1, 20, 10, 0)
        val snap =
            Snapshot(
                semesters = listOf(sem),
                events =
                    listOf(
                        // 结束不足 7 天（6 天前）-> 不触发
                        examEvent(
                            id = "jxfw-exam/202601/2001",
                            title = "考试：操作系统",
                            start = LocalDateTime.of(2027, 1, 14, 9, 0),
                            end = LocalDateTime.of(2027, 1, 14, 11, 0),
                        ),
                        // 恰好满 7 天 -> 触发
                        examEvent(
                            id = "jxfw-exam/202601/2002",
                            title = "考试：计算机网络",
                            start = LocalDateTime.of(2027, 1, 13, 8, 0),
                            end = LocalDateTime.of(2027, 1, 13, 10, 0),
                        ),
                        // 超过 90 天止损 -> 不触发
                        examEvent(
                            id = "jxfw-exam/202601/2003",
                            title = "考试：过旧考试",
                            start = LocalDateTime.of(2026, 10, 1, 8, 0),
                            end = LocalDateTime.of(2026, 10, 1, 10, 0),
                        ),
                    ),
            )

        val pending = JxfwGradeCheck.pendingExamsForGradeCheck(snap, now, emptyList())
        assertEquals(listOf("计算机网络"), pending.map { it.title })
    }

    @Test
    fun deferredExamsAndAlreadyGradedExamsReturnEmpty() {
        val now = LocalDateTime.of(2027, 1, 25, 10, 0)
        val snap =
            Snapshot(
                semesters = listOf(sem),
                events =
                    listOf(
                        examEvent(
                            id = "jxfw-exam/202601/3001",
                            title = "考试：数据结构",
                            start = LocalDateTime.of(2027, 1, 10, 9, 0),
                            end = LocalDateTime.of(2027, 1, 10, 11, 0),
                        ),
                        examEvent(
                            id = "jxfw-exam/202601/3002",
                            title = "考试：复变函数",
                            start = LocalDateTime.of(2027, 1, 11, 9, 0),
                            end = LocalDateTime.of(2027, 1, 11, 11, 0),
                        ),
                    ),
            )
        val grades =
            listOf(
                JxfwGrade(term = "202601", code = "CS1", name = "数据结构", credit = 3.0, score = "91", gpa = 4.1),
                // 复变函数在成绩中标为缓考 -> ExamSchedule 自动归入 deferred 而非 finished
                JxfwGrade(term = "202601", code = "MA2", name = "复变函数", credit = 2.0, score = "0", gpa = 0.0, status = "缓考"),
            )

        val pending = JxfwGradeCheck.pendingExamsForGradeCheck(snap, now, grades)
        assertTrue(pending.isEmpty())
    }

    @Test
    fun unevaluatedBlankGradeStillCountsAsPending() {
        val now = LocalDateTime.of(2027, 1, 25, 10, 0)
        val snap =
            Snapshot(
                semesters = listOf(sem),
                events =
                    listOf(
                        examEvent(
                            id = "jxfw-exam/202601/4001",
                            title = "考试：西方哲学导论",
                            start = LocalDateTime.of(2027, 1, 10, 9, 0),
                            end = LocalDateTime.of(2027, 1, 10, 11, 0),
                        ),
                    ),
            )
        val grades =
            listOf(
                JxfwGrade(term = "202601", code = "TMP5799", name = "西方哲学导论", credit = 1.5, score = "", gpa = null, unevaluated = true),
            )

        val pending = JxfwGradeCheck.pendingExamsForGradeCheck(snap, now, grades)
        assertEquals(1, pending.size)
    }

    @Test
    fun diffNewlyReleasedGradesHandlesBaselineNewUnlockedAndNoChange() {
        val g1 = JxfwGrade(term = "202601", code = "A", name = "高等数学", credit = 4.0, score = "88", gpa = 3.8)
        val g2Hidden = JxfwGrade(term = "202601", code = "B", name = "西方哲学导论", credit = 1.5, score = "", gpa = null, unevaluated = true)
        val g2Unlocked = g2Hidden.copy(score = "91", gpa = 4.1, unevaluated = false)
        val g3New = JxfwGrade(term = "202601", code = "C", name = "数据结构", credit = 3.0, score = "94", gpa = 4.4)

        // 首次无基线 -> 不通知
        assertTrue(JxfwGradeCheck.diffNewlyReleasedGrades(emptyList(), listOf(g1, g3New), hadBaseline = false).isEmpty())

        // 无变化 -> 不通知
        assertTrue(JxfwGradeCheck.diffNewlyReleasedGrades(listOf(g1), listOf(g1), hadBaseline = true).isEmpty())

        // 新增出分 + 从未评教解锁 -> 均识别为新出分
        val diff =
            JxfwGradeCheck.diffNewlyReleasedGrades(
                before = listOf(g1, g2Hidden),
                after = listOf(g1, g2Unlocked, g3New),
                hadBaseline = true,
            )
        assertEquals(listOf(g2Unlocked, g3New), diff)
    }
}
