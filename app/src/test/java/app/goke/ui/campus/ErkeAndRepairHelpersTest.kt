package app.goke.ui.campus

import app.goke.core.change.apply
import app.goke.core.erke.ErkeActivity
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.repair.RepairBuilding
import app.goke.core.repair.RepairCategoryGroup
import app.goke.core.repair.RepairConstants
import app.goke.core.repair.RepairFaultType
import app.goke.core.repair.RepairLocationPreset
import app.goke.core.repair.RepairOrder
import app.goke.core.repair.RepairQuickDraftPrefs
import app.goke.core.repair.RepairSchool
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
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

    @Test
    fun repairOrderAutoCompletesAfter14DaysAndRespectsManualToggle() {
        val now = LocalDateTime.of(2026, 5, 20, 12, 0, 0)
        val recent = RepairOrder(id = 1, dateCreated = "2026-05-10 10:00:00", statusName = "受理中")
        val exact14d = RepairOrder(id = 2, dateCreated = "2026-05-06 12:00:00", statusName = "受理中")
        val olderDateOnly = RepairOrder(id = 3, dateCreated = "2026-05-01", statusName = "已派工")
        val olderMinute = RepairOrder(id = 4, dateCreated = "2026-05-05 23:59", statusName = "受理中")
        val serverDone = RepairOrder(id = 5, dateCreated = "2026-05-19 09:00:00", statusName = "已完工")

        assertTrue(recent.isEffectivelyActive(emptySet(), now))
        assertFalse(recent.isAutoCompletedByAge(now))

        // Manual complete overrides active state
        assertFalse(recent.isEffectivelyActive(setOf("1"), now))

        // 14-day threshold auto-completes
        assertTrue(exact14d.isAutoCompletedByAge(now))
        assertFalse(exact14d.isEffectivelyActive(emptySet(), now))
        assertTrue(olderDateOnly.isAutoCompletedByAge(now))
        assertFalse(olderDateOnly.isEffectivelyActive(emptySet(), now))
        assertTrue(olderMinute.isAutoCompletedByAge(now))
        assertFalse(olderMinute.isEffectivelyActive(emptySet(), now))

        // Server-completed order is not flagged as age-auto-completed
        assertFalse(serverDone.isAutoCompletedByAge(now))
        assertFalse(serverDone.isEffectivelyActive(emptySet(), now))
    }

    @Test
    fun repairProfileUpsertPreservesLocalCompletedIdsAndFiltersSearch() {
        val initial = RepairQuickDraftPrefs(locallyCompletedOrderIds = setOf("42"))
        val saved =
            upsertRepairProfile(
                current = initial,
                schoolId = "p002",
                schoolName = "大学城校区生活区",
                buildingId = "b2004",
                buildingName = "东四栋",
                address = "302室",
                defaultAcBrand = "美的",
                presetLabel = "宿舍",
                nowMs = 1_000L,
            )
        assertEquals(setOf("42"), saved.locallyCompletedOrderIds)
        assertEquals(1, saved.presets.size)
        assertEquals("宿舍", saved.presets.first().label)
        assertEquals(saved.presets.first().id, saved.activePresetId)

        // 匹配同一地点时保留原 preset ID，并在品牌留空时清除 defaultAcBrand
        val existingId = saved.presets.first().id
        val clearedBrand =
            upsertRepairProfile(
                current = saved,
                schoolId = "p002",
                schoolName = "大学城校区生活区",
                buildingId = "b2004",
                buildingName = "东四栋",
                address = " 302室 ",
                defaultAcBrand = "   ",
                presetLabel = "宿舍",
                nowMs = 2_000L,
            )
        assertEquals(1, clearedBrand.presets.size)
        assertEquals(existingId, clearedBrand.presets.first().id)
        assertEquals(existingId, clearedBrand.activePresetId)
        assertEquals("", clearedBrand.presets.first().defaultAcBrand)

        val buildings =
            listOf(
                RepairBuilding("b1", "东四栋"),
                RepairBuilding("b2", "西三栋"),
                RepairBuilding("b3", "工学一号馆"),
            )
        assertEquals(listOf("b1"), filterRepairBuildings(buildings, "东四").map { it.id })
        assertEquals(3, filterRepairBuildings(buildings, "").size)

        val cats =
            listOf(
                RepairCategoryGroup(
                    largeName = "电器",
                    items = listOf(RepairFaultType("f1", "学生宿舍空调", "电器"), RepairFaultType("f2", "光管", "电器")),
                ),
                RepairCategoryGroup(
                    largeName = "水电",
                    items = listOf(RepairFaultType("f3", "水龙头", "水电")),
                ),
            )
        assertEquals(listOf("f1"), filterRepairFaults(cats, "空调").map { it.id })
        assertEquals(listOf("f1", "f2"), filterRepairFaults(cats, "电器").map { it.id })
    }

    @Test
    fun repairProfileEditGateRequiresSessionWhenMetadataMissing() {
        val schools = listOf(RepairSchool("p002", "大学城校区生活区"))
        val buildings = mapOf("p002" to listOf(RepairBuilding("b2004", "东四栋")))
        val presetWithCachedBuildings =
            RepairLocationPreset(
                id = "preset-1",
                label = "宿舍",
                schoolId = "p002",
                schoolName = "大学城校区生活区",
                buildingId = "b2004",
                buildingName = "东四栋",
                address = "302室",
            )
        val presetWithoutCachedBuildings =
            presetWithCachedBuildings.copy(
                id = "preset-2",
                schoolId = "p003",
                schoolName = "东风路校区",
            )
        val presetBlankSchool = presetWithCachedBuildings.copy(id = "preset-3", schoolId = "")

        // Active session never requires re-gating
        assertFalse(
            needsRepairSessionForProfileEdit(
                sessionAuthenticated = true,
                cachedSchools = emptyList(),
                cachedBuildingsBySchool = emptyMap(),
                editingPreset = null,
            ),
        )
        assertFalse(
            needsRepairSessionForProfileEdit(
                sessionAuthenticated = true,
                cachedSchools = emptyList(),
                cachedBuildingsBySchool = emptyMap(),
                editingPreset = presetWithoutCachedBuildings,
            ),
        )

        // Unauthenticated with no cached schools gates both Add and Edit
        assertTrue(
            needsRepairSessionForProfileEdit(
                sessionAuthenticated = false,
                cachedSchools = emptyList(),
                cachedBuildingsBySchool = emptyMap(),
                editingPreset = null,
            ),
        )
        assertTrue(
            needsRepairSessionForProfileEdit(
                sessionAuthenticated = false,
                cachedSchools = emptyList(),
                cachedBuildingsBySchool = buildings,
                editingPreset = presetWithCachedBuildings,
            ),
        )

        // Unauthenticated with cached schools allows Add and Edit when buildings are cached
        assertFalse(
            needsRepairSessionForProfileEdit(
                sessionAuthenticated = false,
                cachedSchools = schools,
                cachedBuildingsBySchool = buildings,
                editingPreset = null,
            ),
        )
        assertFalse(
            needsRepairSessionForProfileEdit(
                sessionAuthenticated = false,
                cachedSchools = schools,
                cachedBuildingsBySchool = buildings,
                editingPreset = presetWithCachedBuildings,
            ),
        )

        // Unauthenticated Edit without cached buildings for the preset's school requires session
        assertTrue(
            needsRepairSessionForProfileEdit(
                sessionAuthenticated = false,
                cachedSchools = schools,
                cachedBuildingsBySchool = buildings,
                editingPreset = presetWithoutCachedBuildings,
            ),
        )
        assertTrue(
            needsRepairSessionForProfileEdit(
                sessionAuthenticated = false,
                cachedSchools = schools,
                cachedBuildingsBySchool = buildings,
                editingPreset = presetBlankSchool,
            ),
        )
    }

    @Test
    fun repairSheetLoadStateTransitionsCoverCacheConsentErrorsAndExpiry() {
        // Preload state
        assertEquals(
            RepairSheetLoadState.Ready,
            resolveRepairResourcePreloadState(
                hasCachedData = true,
                sessionAuthenticated = false,
                hasPendingConsent = false,
            ),
        )
        assertEquals(
            RepairSheetLoadState.Loading,
            resolveRepairResourcePreloadState(
                hasCachedData = false,
                sessionAuthenticated = true,
                hasPendingConsent = false,
            ),
        )
        assertEquals(
            RepairSheetLoadState.Loading,
            resolveRepairResourcePreloadState(
                hasCachedData = false,
                sessionAuthenticated = false,
                hasPendingConsent = true,
            ),
        )
        assertEquals(
            RepairSheetLoadState.AuthRequired(),
            resolveRepairResourcePreloadState(
                hasCachedData = false,
                sessionAuthenticated = false,
                hasPendingConsent = false,
            ),
        )

        // Post-fetch result state
        assertEquals(
            RepairSheetLoadState.Ready,
            resolveRepairResourceFetchResult(
                succeeded = true,
                sessionAuthenticated = true,
            ),
        )
        assertEquals(
            RepairSheetLoadState.Error("网络连接异常"),
            resolveRepairResourceFetchResult(
                succeeded = false,
                sessionAuthenticated = true,
                mappedErrorMessage = "网络连接异常",
                suggestsRelogin = false,
            ),
        )
        assertEquals(
            RepairSheetLoadState.AuthRequired("登录已过期"),
            resolveRepairResourceFetchResult(
                succeeded = false,
                sessionAuthenticated = false,
                mappedErrorMessage = "登录已过期",
                suggestsRelogin = false,
            ),
        )
        assertEquals(
            RepairSheetLoadState.AuthRequired("登录已过期"),
            resolveRepairResourceFetchResult(
                succeeded = false,
                sessionAuthenticated = true,
                mappedErrorMessage = "登录已过期",
                suggestsRelogin = true,
            ),
        )
        assertEquals(
            RepairSheetLoadState.AuthRequired(null),
            resolveRepairResourceFetchResult(
                succeeded = false,
                sessionAuthenticated = false,
                mappedErrorMessage = "   ",
                suggestsRelogin = false,
            ),
        )
    }

    @Test
    fun loadRepairSheetResourceHandlesCacheGateSuccessErrorsAndRelogin() =
        runBlocking {
            // Cached hit skips fetch and session sync
            val cachedStates = mutableListOf<RepairSheetLoadState>()
            var cachedFetchCalls = 0
            var cachedSessionCalls = 0
            loadRepairSheetResource(
                hasCachedData = true,
                isSessionAuthenticated = { false },
                hasPendingConsent = false,
                onStateChange = { cachedStates += it },
                onSessionChanged = { cachedSessionCalls++ },
                fetch = {
                    cachedFetchCalls++
                    Result.success("ignored")
                },
                mapError = { "unexpected" },
            )
            assertEquals(listOf(RepairSheetLoadState.Ready), cachedStates)
            assertEquals(0, cachedFetchCalls)
            assertEquals(0, cachedSessionCalls)

            // Unauthenticated gate skips fetch and enters AuthRequired
            val gatedStates = mutableListOf<RepairSheetLoadState>()
            var gatedFetchCalls = 0
            loadRepairSheetResource(
                hasCachedData = false,
                isSessionAuthenticated = { false },
                hasPendingConsent = false,
                onStateChange = { gatedStates += it },
                onSessionChanged = { error("onSessionChanged should not run when gated") },
                fetch = {
                    gatedFetchCalls++
                    Result.success("ignored")
                },
                mapError = { "unexpected" },
            )
            assertEquals(listOf(RepairSheetLoadState.AuthRequired()), gatedStates)
            assertEquals(0, gatedFetchCalls)

            // Fetch success invokes onSuccessValue before onSessionChanged and finishes Ready
            val successStates = mutableListOf<RepairSheetLoadState>()
            val successEvents = mutableListOf<String>()
            loadRepairSheetResource(
                hasCachedData = false,
                isSessionAuthenticated = { true },
                hasPendingConsent = false,
                onStateChange = {
                    successStates += it
                    successEvents += "state:$it"
                },
                onSessionChanged = { successEvents += "session" },
                fetch = { Result.success("detail-42") },
                mapError = { "unexpected" },
                onSuccessValue = { successEvents += "value:$it" },
            )
            assertEquals(
                listOf(RepairSheetLoadState.Loading, RepairSheetLoadState.Ready),
                successStates,
            )
            assertEquals(
                listOf("state:Loading", "value:detail-42", "session", "state:Ready"),
                successEvents,
            )

            // Fetch failure with non-relogin error while authenticated maps to Error
            val errorStates = mutableListOf<RepairSheetLoadState>()
            var errorSessionCalls = 0
            loadRepairSheetResource<Unit>(
                hasCachedData = false,
                isSessionAuthenticated = { true },
                hasPendingConsent = false,
                onStateChange = { errorStates += it },
                onSessionChanged = { errorSessionCalls++ },
                fetch = { Result.failure(IllegalStateException("network boom")) },
                mapError = { "网络连接异常" },
            )
            assertEquals(
                listOf(RepairSheetLoadState.Loading, RepairSheetLoadState.Error("网络连接异常")),
                errorStates,
            )
            assertEquals(1, errorSessionCalls)

            // Fetch failure suggesting relogin transitions to AuthRequired even if session flag is true
            val reloginStates = mutableListOf<RepairSheetLoadState>()
            loadRepairSheetResource<Unit>(
                hasCachedData = false,
                isSessionAuthenticated = { true },
                hasPendingConsent = false,
                onStateChange = { reloginStates += it },
                onSessionChanged = {},
                fetch = { Result.failure(IllegalStateException("401")) },
                mapError = { "登录已过期" },
            )
            assertEquals(
                listOf(RepairSheetLoadState.Loading, RepairSheetLoadState.AuthRequired("登录已过期")),
                reloginStates,
            )

            // Session expiry during fetch re-reads live isSessionAuthenticated and enters AuthRequired
            var liveAuth = true
            val expiredStates = mutableListOf<RepairSheetLoadState>()
            loadRepairSheetResource<Unit>(
                hasCachedData = false,
                sessionAuthenticated = true,
                isSessionAuthenticated = { liveAuth },
                hasPendingConsent = false,
                onStateChange = { expiredStates += it },
                onSessionChanged = {},
                fetch = {
                    liveAuth = false
                    Result.failure(IllegalStateException("session dropped"))
                },
                mapError = { "加载失败" },
            )
            assertEquals(
                listOf(RepairSheetLoadState.Loading, RepairSheetLoadState.AuthRequired("加载失败")),
                expiredStates,
            )
        }

    @Test
    fun erkeApplyButtonStateHandlesAllStatuses() {
        val open = ErkeActivity(id = 1L, name = "A", applyStatus = "ongoing", applyLimit = 10, enrolledCount = 3)
        val full = ErkeActivity(id = 2L, name = "B", applyStatus = "ongoing", applyLimit = 10, enrolledCount = 10)
        val notStarted = ErkeActivity(id = 3L, name = "C", applyStatus = "not_started")
        val ended = ErkeActivity(id = 4L, name = "D", applyStatus = "ended")

        assertEquals(ErkeApplyButtonState.CAN_APPLY, resolveErkeApplyState(open, isApplied = false))
        assertEquals(ErkeApplyButtonState.APPLIED, resolveErkeApplyState(open, isApplied = true))
        assertEquals(ErkeApplyButtonState.FULL, resolveErkeApplyState(full, isApplied = false))
        assertEquals(ErkeApplyButtonState.NOT_STARTED, resolveErkeApplyState(notStarted, isApplied = false))
        assertEquals(ErkeApplyButtonState.CLOSED, resolveErkeApplyState(ended, isApplied = false))
    }

    @Test
    fun erkeActivityVisualStateDistinguishesOngoingUpcomingAndEnded() {
        val ongoingActivity = ErkeActivity(id = 1L, name = "A", activityStatus = "ongoing", applyStatus = "ended")
        val ongoingApply = ErkeActivity(id = 2L, name = "B", activityStatus = "not_started", applyStatus = "ongoing")
        val upcoming = ErkeActivity(id = 3L, name = "C", activityStatus = "not_started", applyStatus = "ended")
        val endedActivity = ErkeActivity(id = 4L, name = "D", activityStatus = "ended", applyStatus = "ended")
        val endedApplyFallback = ErkeActivity(id = 5L, name = "E", activityStatus = "", applyStatus = "ended")
        val blankStatus = ErkeActivity(id = 6L, name = "F")

        assertEquals(ErkeActivityVisualState.ONGOING, resolveErkeActivityVisualState(ongoingActivity))
        assertEquals(ErkeActivityVisualState.ONGOING, resolveErkeActivityVisualState(ongoingApply))
        assertEquals(ErkeActivityVisualState.UPCOMING, resolveErkeActivityVisualState(upcoming))
        assertEquals(ErkeActivityVisualState.ENDED, resolveErkeActivityVisualState(endedActivity))
        assertEquals(ErkeActivityVisualState.ENDED, resolveErkeActivityVisualState(endedApplyFallback))
        assertEquals(ErkeActivityVisualState.UPCOMING, resolveErkeActivityVisualState(blankStatus))
    }

    @Test
    fun erkeCampusFilterPrioritizesUserCampusAndFiltersActivities() {
        val activities =
            listOf(
                ErkeActivity(id = 1L, name = "A", campusId = 5),
                ErkeActivity(id = 2L, name = "B", campusId = 1),
                ErkeActivity(id = 3L, name = "C", campusId = 6),
                ErkeActivity(id = 4L, name = "D", campusId = null),
            )

        assertEquals(
            listOf(4, null, 1, 2, 3, 5, 6),
            buildErkeCampusFilterIds(userCampusId = 4, activities = activities),
        )
        assertEquals(
            listOf(null, 1, 2, 3, 4, 5, 6),
            buildErkeCampusFilterIds(userCampusId = null, activities = activities),
        )
        assertEquals(activities, filterErkeActivitiesByCampus(activities, campusId = null))
        assertEquals(listOf(2L), filterErkeActivitiesByCampus(activities, campusId = 1).map { it.id })
        assertTrue(filterErkeActivitiesByCampus(activities, campusId = 2).isEmpty())
    }
}
