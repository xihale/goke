package app.goke.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.SmokeTestApp
import app.goke.core.jxfw.ClassroomBuilding
import app.goke.core.jxfw.ClassroomOccupancy
import app.goke.core.jxfw.ClassroomRoom
import app.goke.core.jxfw.OccupancyType
import app.goke.core.model.GdutPeriods
import app.goke.data.Settings
import app.goke.ui.screens.ClassroomFinderView
import app.goke.ui.screens.ClassroomGridHelper
import app.goke.ui.screens.TodoEditScreen
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class ClassroomGridHelperTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun boxSelectionMapsPeriodsToUnifiedDatetimesAndExtraDates() {
        val weekStart = LocalDate.of(2026, 9, 7)
        val sel =
            ClassroomGridHelper.resolveClassroomBoxSelection(
                periods = GdutPeriods.default,
                weekStart = weekStart,
                days = 2..4,
                firstPeriod = 1,
                lastPeriod = 2,
                roomName = "教3-101",
            )!!
        assertEquals("2026-09-08", sel.date)
        assertEquals("2026-09-08T08:30", sel.start)
        assertEquals("2026-09-08T10:05", sel.end)
        assertEquals("2026-09-09,2026-09-10", sel.extraDates)
        assertEquals("教3-101", sel.location)
        assertFalse(sel.overlapsOccupancy)
        assertFalse(sel.overlapsPersonal)

        val afternoon =
            ClassroomGridHelper.resolveClassroomBoxSelection(
                periods = GdutPeriods.default,
                weekStart = weekStart,
                days = 1..1,
                firstPeriod = 5,
                lastPeriod = 5,
                roomName = "实验楼-202",
            )!!
        assertEquals("2026-09-07T13:50", afternoon.start)
        assertEquals("2026-09-07T14:35", afternoon.end)
        assertNull(afternoon.extraDates)
    }

    @Test
    fun defaultCampusNamePrefersHemcAndFallsBackToFirstNonBlank() {
        val buildings =
            listOf(
                ClassroomBuilding(code = "0029", name = "教学楼", campusCode = "2", campusName = "龙洞校区"),
                ClassroomBuilding(code = "0005", name = "教学三号楼(城)", campusCode = "1", campusName = "大学城校区"),
            )
        assertEquals("大学城校区", ClassroomGridHelper.defaultCampusName(buildings))
        assertEquals("龙洞校区", ClassroomGridHelper.defaultCampusName(buildings.take(1)))
    }

    @Test
    fun boxSelectionDetectsOccupancyAndPersonalOverlap() {
        val weekStart = LocalDate.of(2026, 9, 7)
        val occ =
            ClassroomOccupancy(
                id = "occ-1",
                roomCode = "R1",
                periods = listOf(3, 4),
                type = OccupancyType.BORROWED,
            )
        val sel =
            ClassroomGridHelper.resolveClassroomBoxSelection(
                periods = GdutPeriods.default,
                weekStart = weekStart,
                days = 2..2,
                firstPeriod = 2,
                lastPeriod = 3,
                roomName = "教1-101",
                roomOccupanciesByDay = mapOf(2 to listOf(occ)),
                personalBusyByDay = mapOf(2 to setOf(2)),
            )!!
        assertTrue(sel.overlapsOccupancy)
        assertTrue(sel.overlapsPersonal)
    }

    @Test
    fun freeRoomFilteringTreatsAllOccupancyTypesAsBusy() {
        val occupancies =
            listOf(
                ClassroomOccupancy(id = "1", roomCode = "R_COURSE", periods = listOf(1, 2), type = OccupancyType.COURSE),
                ClassroomOccupancy(id = "2", roomCode = "R_BORROWED", periods = listOf(3, 4), type = OccupancyType.BORROWED),
                ClassroomOccupancy(id = "3", roomCode = "R_LOCKED", periods = listOf(5), type = OccupancyType.LOCKED),
                ClassroomOccupancy(id = "4", roomCode = "R_EXAM", periods = listOf(6, 7), type = OccupancyType.EXAM),
            )
        assertFalse(ClassroomGridHelper.isRoomFree(occupancies, "R_COURSE", setOf(1, 2)))
        assertTrue(ClassroomGridHelper.isRoomFree(occupancies, "R_COURSE", setOf(3, 4)))

        assertFalse(ClassroomGridHelper.isRoomFree(occupancies, "R_BORROWED", setOf(3)))
        assertFalse(ClassroomGridHelper.isRoomFree(occupancies, "R_LOCKED", setOf(5)))
        assertFalse(ClassroomGridHelper.isRoomFree(occupancies, "R_EXAM", setOf(6, 7)))
        assertTrue(ClassroomGridHelper.isRoomFree(occupancies, "R_FREE", setOf(1, 2, 3, 4, 5, 6, 7)))
    }

    @Test
    fun roomStatusDistinguishesAllFreePartialAndBusy() {
        val occupancies =
            listOf(
                ClassroomOccupancy(id = "1", roomCode = "R_PARTIAL", periods = listOf(1, 2, 3, 4), type = OccupancyType.COURSE),
                ClassroomOccupancy(id = "2", roomCode = "R_FULL", periods = (1..12).toList(), type = OccupancyType.COURSE),
            )
        assertEquals(
            ClassroomGridHelper.RoomStatus.ALL_FREE,
            ClassroomGridHelper.roomStatus(occupancies, "R_EMPTY"),
        )
        assertEquals(
            ClassroomGridHelper.RoomStatus.PARTIAL_FREE,
            ClassroomGridHelper.roomStatus(occupancies, "R_PARTIAL"),
        )
        assertEquals(
            ClassroomGridHelper.RoomStatus.BUSY,
            ClassroomGridHelper.roomStatus(occupancies, "R_FULL"),
        )
    }

    @Test
    fun periodDragSelectionAndSpanFormatting() {
        assertEquals("", ClassroomGridHelper.formatPeriodSpans(emptySet()))
        assertEquals("1–4、6–7、10", ClassroomGridHelper.formatPeriodSpans(setOf(1, 2, 3, 4, 6, 7, 10)))
        assertEquals("5", ClassroomGridHelper.formatPeriodSpans(setOf(5)))

        val added = ClassroomGridHelper.applyPeriodDrag(setOf(1, 2), anchorPeriod = 5, currentPeriod = 7, selectMode = true)
        assertEquals(setOf(1, 2, 5, 6, 7), added)

        val reversed = ClassroomGridHelper.applyPeriodDrag(emptySet(), anchorPeriod = 4, currentPeriod = 2, selectMode = true)
        assertEquals(setOf(2, 3, 4), reversed)

        val removed = ClassroomGridHelper.applyPeriodDrag(setOf(1, 2, 3, 4, 5), anchorPeriod = 2, currentPeriod = 4, selectMode = false)
        assertEquals(setOf(1, 5), removed)

        // width = 12*10 + 9*2 + 2*6 = 150
        assertEquals(1, ClassroomGridHelper.periodIndexAtX(0f, 150f, 2f, 6f))
        assertEquals(4, ClassroomGridHelper.periodIndexAtX(42f, 150f, 2f, 6f))
        assertEquals(5, ClassroomGridHelper.periodIndexAtX(52f, 150f, 2f, 6f))
        assertEquals(12, ClassroomGridHelper.periodIndexAtX(149f, 150f, 2f, 6f))
    }

    @Test
    fun todoEditPrefillsLocationWhenCreatingNewEvent() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val route = Route.TodoEdit(id = null, location = "教3-101")
        rule.setContent {
            val nav = rememberNav()
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings()) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                ) {
                    TodoEditScreen(
                        id = route.id,
                        locationArg = route.location,
                        onBack = {},
                    )
                }
            }
        }
        rule.onNodeWithText("教3-101").assertIsDisplayed()
    }

    @Test
    fun cleanTeacherLabelStripsRoleTags() {
        assertEquals("张三", ClassroomGridHelper.cleanTeacherLabel("张三[主讲]"))
        assertEquals("李四", ClassroomGridHelper.cleanTeacherLabel("李四 [辅讲]"))
        assertEquals("张三, 李四", ClassroomGridHelper.cleanTeacherLabel("张三[主讲], 李四[辅讲]"))
        assertEquals("王五", ClassroomGridHelper.cleanTeacherLabel("王五"))
        assertEquals("", ClassroomGridHelper.cleanTeacherLabel(""))
    }

    @Test
    fun roomScopedHelpersHandleEmptyListsAndEmptyTargetPeriods() {
        assertTrue(ClassroomGridHelper.isRoomFree(emptyList(), emptySet()))
        assertTrue(ClassroomGridHelper.isRoomFree(emptyList(), setOf(1, 6, 12)))
        assertEquals(ClassroomGridHelper.RoomStatus.ALL_FREE, ClassroomGridHelper.roomStatus(emptyList()))
        assertEquals((1..12).associateWith { null }, ClassroomGridHelper.roomDayAvailability(emptyList()))

        val partial = listOf(ClassroomOccupancy(id = "p", roomCode = "R1", periods = (1..11).toList(), type = OccupancyType.COURSE))
        val full = listOf(ClassroomOccupancy(id = "f", roomCode = "R2", periods = (1..12).toList(), type = OccupancyType.COURSE))
        assertTrue(ClassroomGridHelper.isRoomFree(partial, emptySet()))
        assertFalse(ClassroomGridHelper.isRoomFree(full, emptySet()))
    }

    @Test
    fun roomScopedHelpersPreserveFirstOverlapAndIgnoreOutOfRangePeriods() {
        val overlapping =
            listOf(
                ClassroomOccupancy(id = "1", roomCode = "R1", periods = listOf(0, 3, 4, 13), type = OccupancyType.BORROWED),
                ClassroomOccupancy(id = "2", roomCode = "R1", periods = listOf(-1, 3, 5, 99), type = OccupancyType.EXAM),
            )
        val availability = ClassroomGridHelper.roomDayAvailability(overlapping)
        assertEquals((1..12).toList(), availability.keys.toList())
        assertEquals(OccupancyType.BORROWED, availability[3])
        assertEquals(OccupancyType.BORROWED, availability[4])
        assertEquals(OccupancyType.EXAM, availability[5])
        for (p in listOf(1, 2, 6, 7, 8, 9, 10, 11, 12)) {
            assertNull(availability[p])
        }
        assertEquals(ClassroomGridHelper.RoomStatus.PARTIAL_FREE, ClassroomGridHelper.roomStatus(overlapping))
        assertTrue(ClassroomGridHelper.isRoomFree(overlapping, setOf(0, 13)))

        val onlyOutOfRange =
            listOf(ClassroomOccupancy(id = "3", roomCode = "R2", periods = listOf(-2, 0, 13, 14), type = OccupancyType.LOCKED))
        assertEquals(ClassroomGridHelper.RoomStatus.ALL_FREE, ClassroomGridHelper.roomStatus(onlyOutOfRange))
        assertTrue(ClassroomGridHelper.isRoomFree(onlyOutOfRange, emptySet()))
        assertTrue(ClassroomGridHelper.isRoomFree(onlyOutOfRange, setOf(1, 12)))
        assertEquals((1..12).associateWith { null }, ClassroomGridHelper.roomDayAvailability(onlyOutOfRange))
    }

    @Test
    fun roomScopedOverloadsMatchFlatListOverloads() {
        val occupancies =
            listOf(
                ClassroomOccupancy(id = "1", roomCode = "R_PARTIAL", periods = listOf(1, 2, 13), type = OccupancyType.COURSE),
                ClassroomOccupancy(id = "2", roomCode = "R_PARTIAL", periods = listOf(2, 5), type = OccupancyType.EXAM),
                ClassroomOccupancy(id = "3", roomCode = "R_FULL", periods = (1..12).toList(), type = OccupancyType.BORROWED),
                ClassroomOccupancy(id = "4", roomCode = "R_OOR", periods = listOf(0, 15), type = OccupancyType.LOCKED),
            )
        val byRoom = occupancies.groupBy { it.roomCode }
        val roomCodes = listOf("R_EMPTY", "R_PARTIAL", "R_FULL", "R_OOR")
        val periodSets = listOf(emptySet(), setOf(1), setOf(2, 3), setOf(5, 6), setOf(11, 12))

        for (code in roomCodes) {
            val roomOccs = byRoom[code].orEmpty()
            assertEquals(
                ClassroomGridHelper.roomStatus(occupancies, code),
                ClassroomGridHelper.roomStatus(roomOccs),
            )
            assertEquals(
                ClassroomGridHelper.roomDayAvailability(occupancies, code),
                ClassroomGridHelper.roomDayAvailability(roomOccs),
            )
            for (targets in periodSets) {
                assertEquals(
                    ClassroomGridHelper.isRoomFree(occupancies, code, targets),
                    ClassroomGridHelper.isRoomFree(roomOccs, targets),
                )
            }
        }
    }

    @Test
    fun groupedRoomScopedLookupOutperformsFlatListScanningOnLargeBuilding() {
        val roomCount = 200
        val visibleCount = 40
        val roomCodes = List(roomCount) { "R$it" }
        val types = OccupancyType.entries
        val dayOccupancies =
            buildList(roomCount * 6) {
                var id = 0
                for (r in 0 until roomCount) {
                    if (r % 10 == 0) continue
                    for (slot in 0 until 6) {
                        val p1 = (slot * 2) + 1
                        val p2 = p1 + 1
                        add(
                            ClassroomOccupancy(
                                id = "occ-${id++}",
                                roomCode = roomCodes[r],
                                periods = listOf(p1, p2),
                                type = types[(r + slot) % types.size],
                            ),
                        )
                    }
                }
            }
        val targetPeriods = setOf(3, 4)

        fun runFlatPass(): Int {
            var checksum = 0
            for (code in roomCodes) {
                if (ClassroomGridHelper.isRoomFree(dayOccupancies, code, targetPeriods)) checksum++
            }
            for (i in 0 until visibleCount) {
                val code = roomCodes[i]
                checksum += ClassroomGridHelper.roomStatus(dayOccupancies, code).ordinal
                checksum += ClassroomGridHelper.roomDayAvailability(dayOccupancies, code).count { it.value == null }
            }
            return checksum
        }

        fun runGroupedPass(byRoom: Map<String, List<ClassroomOccupancy>>): Int {
            var checksum = 0
            for (code in roomCodes) {
                if (ClassroomGridHelper.isRoomFree(byRoom[code].orEmpty(), targetPeriods)) checksum++
            }
            for (i in 0 until visibleCount) {
                val roomOccs = byRoom[roomCodes[i]].orEmpty()
                checksum += ClassroomGridHelper.roomStatus(roomOccs).ordinal
                checksum += ClassroomGridHelper.roomDayAvailability(roomOccs).count { it.value == null }
            }
            return checksum
        }

        val byRoom = dayOccupancies.groupBy { it.roomCode }
        assertEquals(runFlatPass(), runGroupedPass(byRoom))

        // Warmup
        repeat(20) {
            runFlatPass()
            runGroupedPass(byRoom)
        }

        val iterations = 80
        val flatStart = System.nanoTime()
        var flatTotal = 0
        repeat(iterations) { flatTotal += runFlatPass() }
        val flatNanos = System.nanoTime() - flatStart

        val groupedStart = System.nanoTime()
        val groupedByRoom = dayOccupancies.groupBy { it.roomCode }
        var groupedTotal = 0
        repeat(iterations) { groupedTotal += runGroupedPass(groupedByRoom) }
        val groupedNanos = System.nanoTime() - groupedStart

        assertEquals(flatTotal, groupedTotal)
        assertTrue(
            "Expected grouped room-scoped lookup (${groupedNanos / 1_000_000.0} ms) to be faster than flat scanning (${flatNanos / 1_000_000.0} ms)",
            groupedNanos < flatNanos,
        )
    }

    @Test
    fun roomStatusScopesToTargetPeriodsWhenProvided() {
        val occupancies =
            listOf(
                ClassroomOccupancy(id = "1", roomCode = "R1", periods = listOf(1, 2, 3), type = OccupancyType.COURSE),
                ClassroomOccupancy(id = "2", roomCode = "R1", periods = listOf(6), type = OccupancyType.BORROWED),
            )

        assertEquals(
            ClassroomGridHelper.RoomStatus.PARTIAL_FREE,
            ClassroomGridHelper.roomStatus(occupancies, "R1", emptySet()),
        )
        assertEquals(
            ClassroomGridHelper.RoomStatus.ALL_FREE,
            ClassroomGridHelper.roomStatus(occupancies, "R1", setOf(4, 5)),
        )
        assertEquals(
            ClassroomGridHelper.RoomStatus.PARTIAL_FREE,
            ClassroomGridHelper.roomStatus(occupancies, "R1", setOf(3, 4)),
        )
        assertEquals(
            ClassroomGridHelper.RoomStatus.BUSY,
            ClassroomGridHelper.roomStatus(occupancies, "R1", setOf(1, 2)),
        )
        assertEquals(
            ClassroomGridHelper.RoomStatus.BUSY,
            ClassroomGridHelper.roomStatus(occupancies, "R1", setOf(6)),
        )
        assertEquals(
            ClassroomGridHelper.RoomStatus.ALL_FREE,
            ClassroomGridHelper.roomStatus(occupancies, "R1", setOf(0, 13)),
        )
    }

    @Test
    fun classroomFinderFiltersRoomsBySelectedPeriodsAndShowsClearEmptyState() {
        val building = ClassroomBuilding(code = "B1", name = "教3", campusCode = "1", campusName = "大学城校区")
        val roomFree = ClassroomRoom(code = "R1", name = "教3-101", capacity = 60)
        val roomBusy = ClassroomRoom(code = "R2", name = "教3-102", capacity = 60)
        val occupanciesByRoom =
            mapOf(
                "R1" to listOf(ClassroomOccupancy(id = "1", roomCode = "R1", periods = listOf(5, 6), type = OccupancyType.COURSE)),
                "R2" to listOf(ClassroomOccupancy(id = "2", roomCode = "R2", periods = listOf(1, 2, 5, 6), type = OccupancyType.COURSE)),
            )
        val selectedPeriodsState = mutableStateOf(setOf(1, 2))
        val weekStart = LocalDate.of(2026, 9, 7)

        rule.setContent {
            var periods by remember { selectedPeriodsState }
            val freeCount =
                listOf(roomFree, roomBusy).count { r ->
                    ClassroomGridHelper.isRoomFree(occupanciesByRoom[r.code].orEmpty(), periods)
                }
            GokeTheme(settings = Settings()) {
                ClassroomFinderView(
                    campuses = listOf("大学城校区"),
                    activeCampus = "大学城校区",
                    allBuildings = listOf(building),
                    activeBuilding = building,
                    hotspots = emptyList(),
                    onSelectBuilding = {},
                    week = 1,
                    maxWeeks = 20,
                    weekStart = weekStart,
                    today = weekStart,
                    onWeekChange = {},
                    selectedDayOfWeek = 1,
                    onSelectDayOfWeek = {},
                    selectedPeriods = periods,
                    onSelectedPeriodsChange = { periods = it },
                    rooms = listOf(roomFree, roomBusy),
                    totalRoomsCount = 2,
                    freeRoomsCount = freeCount,
                    occupanciesByRoom = occupanciesByRoom,
                    hasOccupancyData = true,
                    targetPeriods = periods,
                    loading = false,
                    error = null,
                    errorKind = null,
                    onRetry = {},
                    onOpenJxfw = {},
                    onStartCaptcha = {},
                    onSelectRoom = {},
                )
            }
        }

        // With periods {1, 2} selected: R1 is free in {1, 2} and shown with period-scoped "空闲"; R2 is hidden.
        rule.onNodeWithText("教3-101").assertIsDisplayed()
        rule.onNodeWithText("教3-102").assertDoesNotExist()
        rule.onNodeWithText("空闲").assertIsDisplayed()

        // Selecting periods {5, 6} leaves zero free rooms -> period-aware empty state with Clear action.
        rule.runOnIdle { selectedPeriodsState.value = setOf(5, 6) }
        rule.onNodeWithText("所选节次暂无空闲教室").assertIsDisplayed()
        rule.onNodeWithText("清空节次").assertIsDisplayed().performClick()

        // Clearing periods restores all rooms and whole-day status badges.
        assertTrue(selectedPeriodsState.value.isEmpty())
        rule.onNodeWithText("教3-101").assertIsDisplayed()
        rule.onNodeWithText("教3-102").assertIsDisplayed()
    }
}
