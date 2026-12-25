package app.goke.core.importer

import app.goke.core.model.Semester
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.charset.Charset
import java.time.LocalDate

class EasHtmlTimetableImporterTest {
    private val sem =
        Semester(
            id = "sem-1",
            name = "2026-2027 第一学期",
            week1Monday = LocalDate.of(2026, 8, 31),
            totalWeeks = 20,
            updatedAt = 1L,
        )

    @Test
    fun `parses Zhengfang HTML timetable in GBK encoding without garbled Chinese`() {
        val html =
            """
            <!DOCTYPE html>
            <html>
            <head><meta http-equiv="Content-Type" content="text/html; charset=gbk"></head>
            <body>
            <table id="Table1">
              <tr>
                <td>节次</td><td>星期一</td><td>星期二</td><td>星期三</td><td>星期四</td><td>星期五</td><td>星期六</td><td>星期日</td>
              </tr>
              <tr>
                <td>第1节</td>
                <td rowspan="2">高等数学<br>周一第1,2节{第1-16周}<br>张伟<br>教1-201</td>
                <td>&nbsp;</td>
                <td rowspan="2">大学物理<br>周三第1,2节{第1-15周|单周}<br>李明<br>实验楼302</td>
                <td></td><td></td><td></td><td></td>
              </tr>
              <tr>
                <td>第2节</td>
                <td></td><td></td><td></td><td></td><td></td>
              </tr>
            </table>
            </body>
            </html>
            """.trimIndent()

        val gbkBytes = html.toByteArray(Charset.forName("GBK"))
        assertTrue(EasHtmlTimetableImporter.looksLikeHtmlBytes("zhengfang.html", gbkBytes))

        val result = EasHtmlTimetableImporter.import(gbkBytes, sem, now = 100L)
        assertTrue(result.ok)
        val courses = result.value!!.courses
        assertEquals(2, courses.size)

        val math = courses.first { it.name == "高等数学" }
        assertEquals(1, math.dayOfWeek)
        assertEquals(1, math.startPeriod)
        assertEquals(2, math.endPeriod)
        assertEquals("张伟", math.teacher)
        assertEquals("教1-201", math.room)
        assertEquals((1..16).toSet(), math.weeks)

        val physics = courses.first { it.name == "大学物理" }
        assertEquals(3, physics.dayOfWeek)
        assertEquals(1, physics.startPeriod)
        assertEquals(2, physics.endPeriod)
        assertEquals("李明", physics.teacher)
        assertEquals("实验楼302", physics.room)
        assertEquals(setOf(1, 3, 5, 7, 9, 11, 13, 15), physics.weeks)
    }

    @Test
    fun `parses Qiangzhi HTML timetable with kbcontent and ignores duplicate kbcontent1`() {
        val html =
            """
            <!DOCTYPE html>
            <html>
            <head><meta charset="utf-8"></head>
            <body>
            <table id="kbtable">
              <tr>
                <th></th><th>星期一</th><th>星期二</th><th>星期三</th><th>星期四</th><th>星期五</th><th>星期六</th><th>星期日</th>
              </tr>
              <tr>
                <th>第一大节</th>
                <td>
                  <div class="kbcontent1">操作系统<br>1-16(周)<br>教2-105</div>
                  <div class="kbcontent">操作系统<br><font title="老师">王芳</font><br><font title="周次(节次)">1-16(周)[01-02节]</font><br><font title="教室">教2-105</font>---------------------<br>计算机网络<br><font title="老师">陈刚</font><br><font title="周次(节次)">2-16双(周)[01-02节]</font><br><font title="教室">教3-208</font></div>
                </td>
                <td></td><td></td><td></td><td></td><td></td><td></td>
              </tr>
            </table>
            </body>
            </html>
            """.trimIndent()

        val result = EasHtmlTimetableImporter.import(html.toByteArray(Charsets.UTF_8), sem, now = 200L)
        assertTrue(result.ok)
        val courses = result.value!!.courses
        assertEquals(2, courses.size)

        val os = courses.first { it.name == "操作系统" }
        assertEquals(1, os.dayOfWeek)
        assertEquals(1, os.startPeriod)
        assertEquals(2, os.endPeriod)
        assertEquals("王芳", os.teacher)
        assertEquals("教2-105", os.room)
        assertEquals((1..16).toSet(), os.weeks)

        val net = courses.first { it.name == "计算机网络" }
        assertEquals("陈刚", net.teacher)
        assertEquals("教3-208", net.room)
        assertEquals(setOf(2, 4, 6, 8, 10, 12, 14, 16), net.weeks)
    }

    @Test
    fun `parses URP list-format HTML timetable in UTF-8`() {
        val html =
            """
            <html>
            <head><meta charset="UTF-8"></head>
            <body>
            <table class="displayTag">
              <thead>
                <tr>
                  <th>课程名</th><th>教师</th><th>周次</th><th>星期</th><th>节次</th><th>节数</th><th>教学楼</th><th>教室</th>
                </tr>
              </thead>
              <tbody>
                <tr>
                  <td>编译原理</td><td>刘强</td><td>1-12周</td><td>4</td><td>3</td><td>2</td><td>工学一号馆</td><td>405</td>
                </tr>
                <tr>
                  <td>软件工程</td><td>赵敏</td><td>1-8,10-16周</td><td>星期五</td><td>5-6节</td><td>2</td><td>教4</td><td>201</td>
                </tr>
              </tbody>
            </table>
            </body>
            </html>
            """.trimIndent()

        val result = EasHtmlTimetableImporter.import(html.toByteArray(Charsets.UTF_8), sem, now = 300L)
        assertTrue(result.ok)
        val courses = result.value!!.courses
        assertEquals(2, courses.size)

        val compiler = courses.first { it.name == "编译原理" }
        assertEquals(4, compiler.dayOfWeek)
        assertEquals(3, compiler.startPeriod)
        assertEquals(4, compiler.endPeriod)
        assertEquals("刘强", compiler.teacher)
        assertEquals("工学一号馆 405", compiler.room)
        assertEquals((1..12).toSet(), compiler.weeks)

        val se = courses.first { it.name == "软件工程" }
        assertEquals(5, se.dayOfWeek)
        assertEquals(5, se.startPeriod)
        assertEquals(6, se.endPeriod)
        assertEquals("教4 201", se.room)
        assertEquals(((1..8) + (10..16)).toSet(), se.weeks)
    }

    @Test
    fun `parses GDUT JXFW saved HTML table and embedded JSON`() {
        val jxfwTableHtml =
            """
            <!DOCTYPE html>
            <html>
            <head><meta charset="utf-8"></head>
            <body>
            <table>
              <tr>
                <th>节次</th><th>周一</th><th>周二</th><th>周三</th><th>周四</th><th>周五</th><th>周六</th><th>周日</th>
              </tr>
              <tr>
                <td>01-02</td>
                <td></td>
                <td>数据结构与算法<br>教师：周教授<br>教室：教1-304<br>周次：1-16周</td>
                <td></td><td></td><td></td><td></td><td></td>
              </tr>
            </table>
            </body>
            </html>
            """.trimIndent()

        val tableRes = EasHtmlTimetableImporter.import(jxfwTableHtml.toByteArray(Charsets.UTF_8), sem, now = 400L)
        assertTrue(tableRes.ok)
        val ds = tableRes.value!!.courses.single()
        assertEquals("数据结构与算法", ds.name)
        assertEquals(2, ds.dayOfWeek)
        assertEquals(1, ds.startPeriod)
        assertEquals(2, ds.endPeriod)
        assertEquals("周教授", ds.teacher)
        assertEquals("教1-304", ds.room)
        assertEquals((1..16).toSet(), ds.weeks)

        val jxfwJsonHtml =
            """
            <!DOCTYPE html>
            <html>
            <head><meta charset="utf-8"></head>
            <body>
            <script>
              var kbxx = [{"kcmc":"机器学习","xq":"4","jcdm2":"03,04","zcs":"1,2,3,4,5,6,7,8","teaxms":"林老师","jxcdmc":"实验二号楼502"}];
            </script>
            </body>
            </html>
            """.trimIndent()

        val jsonRes = EasHtmlTimetableImporter.import(jxfwJsonHtml.toByteArray(Charsets.UTF_8), sem, now = 401L)
        assertTrue(jsonRes.ok)
        val ml = jsonRes.value!!.courses.single()
        assertEquals("机器学习", ml.name)
        assertEquals(4, ml.dayOfWeek)
        assertEquals(3, ml.startPeriod)
        assertEquals(4, ml.endPeriod)
        assertEquals("林老师", ml.teacher)
        assertEquals("实验二号楼502", ml.room)
        assertEquals((1..8).toSet(), ml.weeks)
    }

    @Test
    fun `GBK HTML without charset meta tag still decodes Chinese cleanly`() {
        val html =
            """
            <html><body>
            <table>
              <tr><td>节次</td><td>星期一</td><td>星期二</td><td>星期三</td><td>星期四</td><td>星期五</td></tr>
              <tr><td>1-2节</td><td>离散数学<br>1-16周<br>孙老师<br>教5-102</td><td></td><td></td><td></td><td></td></tr>
            </table>
            </body></html>
            """.trimIndent()

        val gbkBytes = html.toByteArray(Charset.forName("GBK"))
        val result = EasHtmlTimetableImporter.import(gbkBytes, sem, now = 500L)
        assertTrue(result.ok)
        val c = result.value!!.courses.single()
        assertEquals("离散数学", c.name)
        assertEquals("孙老师", c.teacher)
        assertEquals("教5-102", c.room)
    }
}
