package app.goke.ui.campus

import app.goke.core.change.apply
import app.goke.core.erke.ErkeActivity
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.repair.RepairCategoryGroup
import app.goke.core.repair.RepairConstants
import app.goke.core.repair.RepairFaultType
import app.goke.core.repair.RepairQuickDraftPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class ErkeAndRepairHelpersTest {
    @Test
    fun erkeScheduleEventIsDeterministicAndDeduplicates() {
        val activity =
            ErkeActivity(
                id = 42L,
                name = "创新创业讲座",
                host = "团委",
                groupName = "创新创业",
                periods = 2.0,
                address = "工学一号馆",
                startedAtText = "2026-05-10 14:00",
                endedAtText = "2026-05-10 16:00",
            )
        val event = buildErkeScheduleEvent(activity, nowMs = 1_000L, zone = ZoneId.of("Asia/Shanghai"))
        assertEquals("erke-activity/42", event.id)
        assertEquals(Source.IMPORT, event.source)
        assertFalse(event.allDay)

        val snap0 = Snapshot()
        val cs1 = buildErkeScheduleChangeSet(snap0, activity, "add", nowMs = 1_000L)
        assertNotNull(cs1)
        val snap1 = snap0.apply(cs1!!, at = 1_000L)
        assertEquals(1, snap1.events.size)

        // 再次点击不再重复生成变更
        val cs2 = buildErkeScheduleChangeSet(snap1, activity, "add", nowMs = 2_000L)
        assertNull(cs2)
    }

    @Test
    fun erkeLongActivityCollapsesToAllDay() {
        val longActivity =
            ErkeActivity(
                id = 99L,
                name = "线上征文活动",
                startedAtText = "2026-05-10 09:00",
                endedAtText = "2026-05-15 18:00",
            )
        val event = buildErkeScheduleEvent(longActivity, nowMs = 1_000L, zone = ZoneId.of("Asia/Shanghai"))
        assertTrue(event.allDay)
    }

    @Test
    fun repairPrefsUpsertAndRecentFaults() {
        val p1 =
            upsertRepairPrefsOnSubmit(
                current = RepairQuickDraftPrefs(),
                schoolId = "p002",
                schoolName = "大学城校区生活区",
                buildingId = "b2004",
                buildingName = "东四栋",
                address = "302室",
                faultId = RepairConstants.AC_FAULT_TYPE_ID,
                acBrand = "格力",
                nowMs = 100L,
            )
        assertEquals(1, p1.presets.size)
        assertEquals("格力", p1.presets.first().defaultAcBrand)
        assertEquals(listOf(RepairConstants.AC_FAULT_TYPE_ID), p1.recentFaultIds)

        // 同一地点提交其他故障时保留已记住的空调品牌
        val p2 =
            upsertRepairPrefsOnSubmit(
                current = p1,
                schoolId = "p002",
                schoolName = "大学城校区生活区",
                buildingId = "b2004",
                buildingName = "东四栋",
                address = "302室",
                faultId = "lbs101",
                acBrand = "",
                nowMs = 200L,
            )
        assertEquals(1, p2.presets.size)
        assertEquals("格力", p2.presets.first().defaultAcBrand)
        assertEquals(listOf("lbs101", RepairConstants.AC_FAULT_TYPE_ID), p2.recentFaultIds)
    }

    @Test
    fun repairQuickFaultSelectionPrioritizesRecentAndAc() {
        val cats =
            listOf(
                RepairCategoryGroup(
                    largeName = "电器",
                    items =
                        listOf(
                            RepairFaultType(RepairConstants.AC_FAULT_TYPE_ID, "学生宿舍空调", "电器"),
                            RepairFaultType("f2", "光管", "电器"),
                            RepairFaultType("f3", "开关跳闸", "电器"),
                        ),
                ),
                RepairCategoryGroup(
                    largeName = "水电",
                    items =
                        listOf(
                            RepairFaultType("f4", "水龙头", "水电"),
                            RepairFaultType("f5", "门锁", "水电"),
                            RepairFaultType("f6", "厕所冲水", "水电"),
                            RepairFaultType("f7", "其他", "水电"),
                        ),
                ),
            )
        val picked =
            pickQuickFaultTypes(
                categories = cats,
                recentFaultIds = listOf("f7"),
                hintKeywords = listOf("空调", "水龙头", "跳闸", "光管", "锁", "厕所"),
                limit = 6,
            )
        assertEquals(6, picked.size)
        assertEquals("f7", picked.first().id)
        assertTrue(picked.any { it.id == RepairConstants.AC_FAULT_TYPE_ID })
        assertEquals("美的", sniffAcBrandFromContent("美的: 不制冷"))
    }
}
