package app.goke.ui

import app.goke.core.jxfw.ClassroomBuilding
import app.goke.core.jxfw.ClassroomRoom
import app.goke.ui.screens.BuildingCategory
import app.goke.ui.screens.ClassroomHotspot
import app.goke.ui.screens.ClassroomPickerLogic
import org.junit.Assert.assertEquals
import org.junit.Test

class ClassroomPickerLogicTest {
    @Test
    fun sortedCampusesFollowsStandardOrder() {
        val buildings =
            listOf(
                ClassroomBuilding(code = "38", name = "教学一号楼(揭)", campusCode = "108291461", campusName = "揭阳校区"),
                ClassroomBuilding(code = "29", name = "教学楼", campusCode = "2", campusName = "龙洞校区"),
                ClassroomBuilding(code = "18", name = "教学楼", campusCode = "3", campusName = "东风路校区"),
                ClassroomBuilding(code = "05", name = "教学三号楼(城)", campusCode = "1", campusName = "大学城校区"),
                ClassroomBuilding(code = "25", name = "教学楼", campusCode = "4", campusName = "番禺校区"),
            )
        assertEquals(
            listOf("大学城校区", "龙洞校区", "东风路校区", "番禺校区", "揭阳校区"),
            ClassroomPickerLogic.sortedCampuses(buildings),
        )
    }

    @Test
    fun sortBuildingsGroupsByCategoryAndSortsNumerically() {
        val buildings =
            listOf(
                ClassroomBuilding(code = "o1", name = "图书馆", campusCode = "1", campusName = "大学城校区"),
                ClassroomBuilding(code = "e2", name = "工学二号馆", campusCode = "1", campusName = "大学城校区"),
                ClassroomBuilding(code = "t10", name = "教学十号楼", campusCode = "1", campusName = "大学城校区"),
                ClassroomBuilding(code = "t2", name = "教学二号楼", campusCode = "1", campusName = "大学城校区"),
                ClassroomBuilding(code = "e1", name = "工学一号馆", campusCode = "1", campusName = "大学城校区"),
                ClassroomBuilding(code = "l1", name = "实验一号楼", campusCode = "1", campusName = "大学城校区"),
                ClassroomBuilding(code = "t1", name = "教学一号楼", campusCode = "1", campusName = "大学城校区"),
            )
        val sorted = ClassroomPickerLogic.sortBuildings(buildings)
        assertEquals(
            listOf("教学一号楼", "教学二号楼", "教学十号楼", "工学一号馆", "工学二号馆", "实验一号楼", "图书馆"),
            sorted.map { it.name },
        )
        assertEquals(BuildingCategory.TEACHING, ClassroomPickerLogic.classifyBuilding("教学三号楼(城)"))
        assertEquals(BuildingCategory.ENGINEERING, ClassroomPickerLogic.classifyBuilding("工学一号馆"))
        assertEquals(BuildingCategory.LAB, ClassroomPickerLogic.classifyBuilding("实验二号楼"))
        assertEquals(BuildingCategory.OTHER, ClassroomPickerLogic.classifyBuilding("综合楼"))
    }

    @Test
    fun sortRoomsUsesNaturalOrdering() {
        val rooms =
            listOf(
                ClassroomRoom(code = "r1001", name = "工1-1001"),
                ClassroomRoom(code = "r315", name = "工1-315"),
                ClassroomRoom(code = "r309", name = "工1-309"),
                ClassroomRoom(code = "r401", name = "工1-401"),
            )
        assertEquals(
            listOf("工1-309", "工1-315", "工1-401", "工1-1001"),
            ClassroomPickerLogic.sortRooms(rooms).map { it.name },
        )
    }

    @Test
    fun recordAndTopHotspotsRankByFrequencyThenRecency() {
        val b1 = ClassroomBuilding(code = "0001", name = "教学一号楼", campusCode = "1", campusName = "大学城校区")
        val b2 = ClassroomBuilding(code = "0002", name = "工学一号馆", campusCode = "1", campusName = "大学城校区")
        val b3 = ClassroomBuilding(code = "0003", name = "实验一号楼", campusCode = "1", campusName = "大学城校区")

        var list = emptyList<ClassroomHotspot>()
        list = ClassroomPickerLogic.recordHotspot(list, b1, nowMs = 100L)
        list = ClassroomPickerLogic.recordHotspot(list, b2, nowMs = 200L)
        list = ClassroomPickerLogic.recordHotspot(list, b1, nowMs = 300L)
        list = ClassroomPickerLogic.recordHotspot(list, b3, nowMs = 400L)
        list = ClassroomPickerLogic.recordHotspot(list, b2, nowMs = 500L)

        // b2: count=2, ts=500; b1: count=2, ts=300; b3: count=1, ts=400
        val top = ClassroomPickerLogic.topHotspots(list, validBuildingCodes = setOf("0001", "0002", "0003"), limit = 2)
        assertEquals(listOf("0002", "0001"), top.map { it.buildingCode })
        assertEquals(listOf(2, 2), top.map { it.count })

        // Filter out invalid building codes
        val filtered = ClassroomPickerLogic.topHotspots(list, validBuildingCodes = setOf("0001", "0003"), limit = 5)
        assertEquals(listOf("0001", "0003"), filtered.map { it.buildingCode })
    }
}
