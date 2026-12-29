package app.goke.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.jxfw.XkConflict
import app.goke.core.jxfw.XkConflictSource
import app.goke.core.jxfw.XkCourseDetail
import app.goke.core.jxfw.XkCourseItem
import app.goke.core.jxfw.XkWindowStatus
import app.goke.core.jxfw.toWishlistItem
import app.goke.data.Settings
import app.goke.jxfw.JxfwCourseSelectionState
import app.goke.jxfw.JxfwException
import app.goke.ui.LocalApp
import app.goke.ui.LocalRecompositionCounter
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi", application = SmokeTestApp::class)
class CourseSelectionScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun sampleWindow(canDrop: Boolean = true): XkWindowStatus =
        XkWindowStatus(
            xkjd = "1",
            xnxqdm = "202601",
            canDrop = canDrop,
            maxCourses = 3,
        )

    private fun sampleCourse(
        index: Int,
        id: String = "rw-${index.toString().padStart(3, '0')}",
        enrolled: Boolean = false,
        full: Boolean = false,
        conflicting: Boolean = false,
    ): XkCourseItem =
        XkCourseItem(
            kcrwdm = id,
            name = "Course ${index.toString().padStart(3, '0')}",
            teacher = "Teacher $index",
            credit = 2.0,
            capacity = 60,
            enrolledCount = if (full) 60 else 30,
            enrolled = enrolled,
            conflicts =
                if (conflicting) {
                    listOf(
                        XkConflict(
                            courseName = "Existing Course",
                            dayOfWeek = 1,
                            periods = listOf(1, 2),
                            weeks = setOf(1, 2),
                            source = XkConflictSource.LOCAL_TIMETABLE,
                        ),
                    )
                } else {
                    emptyList()
                },
        )

    private fun mountContent(
        initialState: JxfwCourseSelectionState,
        stateHolder: MutableState<JxfwCourseSelectionState> = mutableStateOf(initialState),
        counts: MutableMap<String, Int> = mutableMapOf(),
        onSearch: (String, String) -> Unit = { _, _ -> },
        onLoadMore: () -> Unit = {},
        onLoadDetail: suspend (XkCourseItem) -> Result<XkCourseDetail> = { item ->
            Result.success(XkCourseDetail(kcrwdm = item.kcrwdm))
        },
        onAddToWishlist: (XkCourseItem, Int) -> Unit = { _, _ -> },
        onRemoveFromWishlist: (String, String) -> Unit = { _, _ -> },
    ) {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        rule.setContent {
            GokeTheme(settings = Settings()) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalRecompositionCounter provides { key ->
                        counts[key] = (counts[key] ?: 0) + 1
                    },
                ) {
                    CourseSelectionContent(
                        loggedIn = true,
                        xkState = stateHolder.value,
                        onBack = {},
                        onOpenJxfw = {},
                        onRefresh = {},
                        onSearch = onSearch,
                        onLoadMore = onLoadMore,
                        onLoadDetail = onLoadDetail,
                        onEnroll = {},
                        onDrop = {},
                        onAddToWishlist = onAddToWishlist,
                        onRemoveFromWishlist = onRemoveFromWishlist,
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    private fun verticalCourseList() =
        rule.onNode(
            hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange),
        )

    @Test
    fun availableTabVirtualizesHundredCoursesAndScrollsToTail() {
        val courses = List(100) { idx -> sampleCourse(idx) }
        val counts = mutableMapOf<String, Int>()
        mountContent(
            initialState =
                JxfwCourseSelectionState(
                    window = sampleWindow(),
                    available = courses,
                    availableTotal = 120,
                ),
            counts = counts,
        )

        val composedCards = counts.keys.filter { it.startsWith("XkCourseCard:") }
        assertTrue("Expected visible cards to compose initially, got ${composedCards.size}", composedCards.isNotEmpty())
        assertTrue(
            "LazyColumn should virtualize 100 courses instead of composing all of them, composed=${composedCards.size}",
            composedCards.size < 30,
        )
        assertTrue("First course should be composed initially", "XkCourseCard:rw-000" in composedCards)
        assertFalse("Last course should not be composed before scrolling", "XkCourseCard:rw-099" in composedCards)

        verticalCourseList().performScrollToNode(hasText("Course 099"))
        rule.waitForIdle()

        rule.onNodeWithText("Course 099").assertIsDisplayed()
        assertTrue("Last course should compose after scrolling into view", (counts["XkCourseCard:rw-099"] ?: 0) > 0)
    }

    @Test
    fun searchTypingRecomposesOnlySearchPanelAndPreservesSubmitAndClear() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val courses = List(30) { idx -> sampleCourse(idx) }
        val counts = mutableMapOf<String, Int>()
        val searchCalls = mutableListOf<Pair<String, String>>()

        mountContent(
            initialState =
                JxfwCourseSelectionState(
                    window = sampleWindow(),
                    available = courses,
                    availableTotal = courses.size,
                ),
            counts = counts,
            onSearch = { key, value -> searchCalls += key to value },
        )

        val contentBaseline = counts["CourseSelectionContent"] ?: 0
        val searchPanelBaseline = counts["XkSearchAndFilterPanel"] ?: 0
        val cardBaselines = counts.filterKeys { it.startsWith("XkCourseCard:") }.toMap()
        assertTrue("Expected initial XkCourseCard compositions", cardBaselines.isNotEmpty())

        rule.onNodeWithContentDescription(app.getString(R.string.xk_search_label)).performTextInput("Physics")
        rule.waitForIdle()

        assertTrue(
            "XkSearchAndFilterPanel should recompose while typing",
            (counts["XkSearchAndFilterPanel"] ?: 0) > searchPanelBaseline,
        )
        assertEquals(
            "CourseSelectionContent must not recompose during search typing",
            contentBaseline,
            counts["CourseSelectionContent"] ?: 0,
        )
        val afterTypingCards = counts.filterKeys { it.startsWith("XkCourseCard:") }
        assertEquals("No XkCourseCard should recompose during search typing", cardBaselines, afterTypingCards)

        rule.onNodeWithText(app.getString(R.string.xk_search_key_teacher)).performClick()
        rule.waitForIdle()
        assertEquals(
            "No XkCourseCard should recompose when switching search key",
            cardBaselines,
            counts.filterKeys { it.startsWith("XkCourseCard:") },
        )

        rule.onNodeWithContentDescription(app.getString(R.string.xk_search_cd)).performClick()
        rule.waitForIdle()
        assertEquals(listOf("teaxm" to "Physics"), searchCalls)

        rule.onNodeWithContentDescription(app.getString(R.string.xk_search_clear_cd)).performClick()
        rule.waitForIdle()
        assertEquals(listOf("teaxm" to "Physics", "teaxm" to ""), searchCalls)
    }

    @Test
    fun tabSwitchingPreservesSearchDraftAndRendersWishlistAndEnrolledTabs() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val available = List(5) { idx -> sampleCourse(idx) }
        val wishlistCourse = sampleCourse(1, id = "wish-001")
        val enrolledCourse = sampleCourse(2, id = "enr-002", enrolled = true)

        mountContent(
            initialState =
                JxfwCourseSelectionState(
                    window = sampleWindow(canDrop = true),
                    available = available,
                    availableTotal = available.size,
                    wishlist = listOf(wishlistCourse.toWishlistItem(priority = 1, addedAt = 100L)),
                    enrolled = listOf(enrolledCourse),
                ),
        )

        rule.onNodeWithContentDescription(app.getString(R.string.xk_search_label)).performTextInput("Algo")
        rule.waitForIdle()

        rule.onNodeWithText(app.getString(R.string.xk_tab_wishlist_count, 1)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Course 001").assertIsDisplayed()

        rule.onNodeWithText(app.getString(R.string.xk_tab_enrolled_count, 1)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Course 002").assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.xk_action_drop)).assertIsDisplayed()

        rule.onNodeWithText(app.getString(R.string.xk_tab_available_count, available.size)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Algo").assertIsDisplayed()
    }

    @Test
    fun paginationLoadMoreWishlistActionsAndDuplicateKeysWorkWithoutCrash() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val overlappingPageCourses =
            listOf(
                sampleCourse(0, id = "dup-1"),
                sampleCourse(1, id = "dup-1"),
                sampleCourse(2, id = "unique-2"),
            )
        var loadMoreCalls = 0
        val wishlistAdded = mutableListOf<Pair<String, Int>>()

        mountContent(
            initialState =
                JxfwCourseSelectionState(
                    window = sampleWindow(),
                    available = overlappingPageCourses,
                    availableTotal = 20,
                    reachedEnd = false,
                ),
            onLoadMore = { loadMoreCalls += 1 },
            onAddToWishlist = { item, tier -> wishlistAdded += item.kcrwdm to tier },
        )

        rule.onNodeWithText("Course 000").assertIsDisplayed()
        rule.onNodeWithText("Course 001").assertIsDisplayed()

        verticalCourseList().performScrollToNode(hasText(app.getString(R.string.xk_load_more)))
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.xk_load_more)).performClick()
        rule.waitForIdle()
        assertEquals(1, loadMoreCalls)

        rule.onAllNodesWithContentDescription(app.getString(R.string.xk_wishlist_add))[0].performClick()
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.xk_wishlist_tier_badge, 1)).performClick()
        rule.waitForIdle()
        assertEquals(listOf("dup-1" to 1), wishlistAdded)
    }

    @Test
    fun courseDetailSheetShowsErrorBannerAndRetriesSuccessfullyWhileKeepingSummaryVisible() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val course = sampleCourse(0)
        var loadCalls = 0
        val wishlistAdded = mutableListOf<Pair<String, Int>>()

        mountContent(
            initialState =
                JxfwCourseSelectionState(
                    window = sampleWindow(),
                    available = listOf(course),
                    availableTotal = 1,
                ),
            onLoadDetail = { item ->
                loadCalls += 1
                if (loadCalls == 1) {
                    Result.failure(JxfwException("SocketTimeoutException: timeout", JxfwException.Kind.NETWORK))
                } else {
                    Result.success(
                        XkCourseDetail(
                            kcrwdm = item.kcrwdm,
                            zhSyllabus = "Recovered syllabus overview",
                        ),
                    )
                }
            },
            onAddToWishlist = { item, tier -> wishlistAdded += item.kcrwdm to tier },
        )

        rule.onNodeWithText("Course 000").performClick()
        rule.waitForIdle()

        assertEquals(1, loadCalls)
        // Error banner with localized error text and retry button is displayed.
        rule.onNodeWithText(app.getString(R.string.error_banner_timeout)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.error_banner_retry)).assertIsDisplayed()
        // Course summary fields and actions remain visible and usable during error.
        rule.onNodeWithText("Teacher 0").assertIsDisplayed()
        rule.onNode(hasText(app.getString(R.string.xk_action_enroll)) and hasClickAction()).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.xk_wishlist_tier_badge, 1)).performClick()
        rule.waitForIdle()
        assertEquals(listOf(course.kcrwdm to 1), wishlistAdded)

        // Tapping retry invokes onLoadDetail again and displays the loaded syllabus on success.
        rule.onNodeWithText(app.getString(R.string.error_banner_retry)).performClick()
        rule.waitForIdle()

        assertEquals(2, loadCalls)
        rule.onNodeWithText("Recovered syllabus overview").assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.error_banner_retry)).assertDoesNotExist()
    }

    @Test
    fun courseDetailSheetShowsTbaWithoutErrorBannerOnValidEmptyDetail() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val course = sampleCourse(0)

        mountContent(
            initialState =
                JxfwCourseSelectionState(
                    window = sampleWindow(),
                    available = listOf(course),
                    availableTotal = 1,
                ),
            onLoadDetail = { item -> Result.success(XkCourseDetail(kcrwdm = item.kcrwdm)) },
        )

        rule.onNodeWithText("Course 000").performClick()
        rule.waitForIdle()

        rule.onNodeWithText(app.getString(R.string.xk_detail_schedule_section)).assertIsDisplayed()
        rule.onAllNodesWithText(app.getString(R.string.xk_schedule_tba)).onLast().assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.error_banner_retry)).assertDoesNotExist()
    }

    @Test
    fun filterEmptyAutoFetchesBoundedPagesUntilMatchAppears() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val initial =
            JxfwCourseSelectionState(
                window = sampleWindow(),
                available = listOf(sampleCourse(0, full = true), sampleCourse(1, full = true)),
                availableTotal = 20,
                currentPage = 1,
                reachedEnd = false,
            )
        val stateHolder = mutableStateOf(initial)
        var loadMoreCalls = 0

        mountContent(
            initialState = initial,
            stateHolder = stateHolder,
            onLoadMore = {
                loadMoreCalls += 1
                val current = stateHolder.value
                val nextPage = current.currentPage + 1
                val nextItems =
                    when (nextPage) {
                        2 -> listOf(sampleCourse(2, full = true), sampleCourse(3, full = true))
                        3 -> listOf(sampleCourse(4, full = true), sampleCourse(5, full = false))
                        else -> listOf(sampleCourse(6, full = false))
                    }
                stateHolder.value =
                    current.copy(
                        available = current.available + nextItems,
                        currentPage = nextPage,
                        loadingMore = false,
                    )
            },
        )

        rule.onNodeWithText(app.getString(R.string.xk_filter_has_seats)).performClick()
        rule.waitForIdle()

        assertEquals("Auto-fetch should stop as soon as a matching course loads", 2, loadMoreCalls)
        rule.onNodeWithText("Course 005").assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.xk_load_more)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.xk_empty_filtered_title)).assertDoesNotExist()
    }

    @Test
    fun filterEmptyAutoFetchStopsAtCapAndShowsRecoveryActions() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val initial =
            JxfwCourseSelectionState(
                window = sampleWindow(),
                available = listOf(sampleCourse(0, full = true), sampleCourse(1, full = true)),
                availableTotal = 20,
                currentPage = 1,
                reachedEnd = false,
            )
        val stateHolder = mutableStateOf(initial)
        var loadMoreCalls = 0

        mountContent(
            initialState = initial,
            stateHolder = stateHolder,
            onLoadMore = {
                loadMoreCalls += 1
                val current = stateHolder.value
                val nextPage = current.currentPage + 1
                val baseIndex = current.available.size
                val nextItems =
                    if (nextPage <= 4) {
                        listOf(sampleCourse(baseIndex, full = true), sampleCourse(baseIndex + 1, full = true))
                    } else {
                        listOf(sampleCourse(baseIndex, full = false))
                    }
                stateHolder.value =
                    current.copy(
                        available = current.available + nextItems,
                        currentPage = nextPage,
                        loadingMore = false,
                    )
            },
        )

        rule.onNodeWithText(app.getString(R.string.xk_filter_has_seats)).performClick()
        rule.waitForIdle()

        assertEquals("Auto-fetch must strictly stop at page cap", XK_MAX_AUTO_FETCH_PAGES, loadMoreCalls)
        rule.onNodeWithText(app.getString(R.string.xk_empty_filtered_title)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.xk_empty_filtered_hint_more, 8, 20)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.xk_load_more)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.xk_clear_filters)).assertIsDisplayed()

        rule.onNodeWithText(app.getString(R.string.xk_load_more)).performClick()
        rule.waitForIdle()

        assertEquals(XK_MAX_AUTO_FETCH_PAGES + 1, loadMoreCalls)
        rule.onNodeWithText("Course 008").assertIsDisplayed()
    }

    @Test
    fun filterEmptyClearFiltersRestoresHiddenCoursesWhenNoMorePages() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val initial =
            JxfwCourseSelectionState(
                window = sampleWindow(),
                available = listOf(sampleCourse(0, conflicting = true), sampleCourse(1, conflicting = true)),
                availableTotal = 2,
                currentPage = 1,
                reachedEnd = true,
            )
        var loadMoreCalls = 0

        mountContent(
            initialState = initial,
            onLoadMore = { loadMoreCalls += 1 },
        )

        rule.onNodeWithText(app.getString(R.string.xk_filter_no_conflict)).performClick()
        rule.waitForIdle()

        assertEquals(0, loadMoreCalls)
        rule.onNodeWithText(app.getString(R.string.xk_empty_filtered_title)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.xk_empty_filtered_hint_all, 2, 2)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.xk_load_more)).assertDoesNotExist()

        rule.onNodeWithText(app.getString(R.string.xk_clear_filters)).performClick()
        rule.waitForIdle()

        rule.onNodeWithText("Course 000").assertIsDisplayed()
    }

    @Test
    fun autoFetchStopsOnErrorAndShowsRecoveryEmptyState() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val initial =
            JxfwCourseSelectionState(
                window = sampleWindow(),
                available = listOf(sampleCourse(0, full = true), sampleCourse(1, full = true)),
                availableTotal = 20,
                currentPage = 1,
                reachedEnd = false,
            )
        val stateHolder = mutableStateOf(initial)
        var loadMoreCalls = 0

        mountContent(
            initialState = initial,
            stateHolder = stateHolder,
            onLoadMore = {
                loadMoreCalls += 1
                stateHolder.value =
                    stateHolder.value.copy(
                        loadingMore = false,
                        lastError = "SocketTimeoutException: timeout",
                        lastErrorKind = JxfwException.Kind.NETWORK,
                    )
            },
        )

        rule.onNodeWithText(app.getString(R.string.xk_filter_has_seats)).performClick()
        rule.waitForIdle()

        assertEquals("Auto-fetch should stop immediately on error", 1, loadMoreCalls)
        rule.onNodeWithText(app.getString(R.string.xk_empty_filtered_title)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.xk_load_more)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.xk_clear_filters)).assertIsDisplayed()
    }

    @Test
    fun autoFetchStopsWhenHasMoreBecomesFalse() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val initial =
            JxfwCourseSelectionState(
                window = sampleWindow(),
                available = listOf(sampleCourse(0, full = true), sampleCourse(1, full = true)),
                availableTotal = 4,
                currentPage = 1,
                reachedEnd = false,
            )
        val stateHolder = mutableStateOf(initial)
        var loadMoreCalls = 0

        mountContent(
            initialState = initial,
            stateHolder = stateHolder,
            onLoadMore = {
                loadMoreCalls += 1
                val current = stateHolder.value
                stateHolder.value =
                    current.copy(
                        available = current.available + listOf(sampleCourse(2, full = true), sampleCourse(3, full = true)),
                        currentPage = 2,
                        reachedEnd = true,
                        loadingMore = false,
                    )
            },
        )

        rule.onNodeWithText(app.getString(R.string.xk_filter_has_seats)).performClick()
        rule.waitForIdle()

        assertEquals(1, loadMoreCalls)
        rule.onNodeWithText(app.getString(R.string.xk_empty_filtered_hint_all, 4, 4)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.xk_load_more)).assertDoesNotExist()
        rule.onNodeWithText(app.getString(R.string.xk_clear_filters)).assertIsDisplayed()
    }

    @Test
    fun autoFetchStopsWhenSwitchingTabsOrEditingSearchDraft() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val initial =
            JxfwCourseSelectionState(
                window = sampleWindow(),
                available = listOf(sampleCourse(0, full = true), sampleCourse(1, full = true)),
                availableTotal = 20,
                currentPage = 1,
                reachedEnd = false,
            )
        val stateHolder = mutableStateOf(initial)
        var loadMoreCalls = 0

        mountContent(
            initialState = initial,
            stateHolder = stateHolder,
            onLoadMore = {
                loadMoreCalls += 1
                stateHolder.value = stateHolder.value.copy(loadingMore = true)
            },
        )

        rule.onNodeWithText(app.getString(R.string.xk_filter_has_seats)).performClick()
        rule.waitForIdle()

        assertEquals(1, loadMoreCalls)
        rule.onNodeWithText(app.getString(R.string.xk_auto_fetching_more)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.xk_empty_filtered_title)).assertDoesNotExist()

        // Editing search draft mid-fetch cancels further automatic page fetches.
        rule.onNodeWithContentDescription(app.getString(R.string.xk_search_label)).performTextInput("Math")
        rule.waitForIdle()

        stateHolder.value =
            stateHolder.value.copy(
                available = stateHolder.value.available + listOf(sampleCourse(2, full = true)),
                currentPage = 2,
                loadingMore = false,
            )
        rule.waitForIdle()

        assertEquals("Auto-fetch should not continue after search draft changes", 1, loadMoreCalls)

        // Start a fresh manual load-more, then switch tabs mid-fetch to verify cancellation.
        rule.onNodeWithText(app.getString(R.string.xk_load_more)).performClick()
        rule.waitForIdle()
        assertEquals(2, loadMoreCalls)

        rule.onNodeWithText(app.getString(R.string.xk_tab_wishlist)).performClick()
        rule.waitForIdle()

        stateHolder.value =
            stateHolder.value.copy(
                available = stateHolder.value.available + listOf(sampleCourse(3, full = true)),
                currentPage = 3,
                loadingMore = false,
            )
        rule.waitForIdle()

        rule.onNodeWithText(app.getString(R.string.xk_tab_available_count, 20)).performClick()
        rule.waitForIdle()

        assertEquals("Auto-fetch should not continue after switching tabs", 2, loadMoreCalls)
    }

    @Test
    fun manualLoadMoreWithActiveFilterFetchesBoundedPagesUntilNewMatchAppears() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val initial =
            JxfwCourseSelectionState(
                window = sampleWindow(),
                available = listOf(sampleCourse(0, full = false), sampleCourse(1, full = true)),
                availableTotal = 20,
                currentPage = 1,
                reachedEnd = false,
            )
        val stateHolder = mutableStateOf(initial)
        var loadMoreCalls = 0

        mountContent(
            initialState = initial,
            stateHolder = stateHolder,
            onLoadMore = {
                loadMoreCalls += 1
                val current = stateHolder.value
                val nextPage = current.currentPage + 1
                val nextItems =
                    when (nextPage) {
                        2 -> listOf(sampleCourse(2, full = true), sampleCourse(3, full = true))
                        else -> listOf(sampleCourse(4, full = false))
                    }
                stateHolder.value =
                    current.copy(
                        available = current.available + nextItems,
                        currentPage = nextPage,
                        loadingMore = false,
                    )
            },
        )

        rule.onNodeWithText(app.getString(R.string.xk_filter_has_seats)).performClick()
        rule.waitForIdle()
        assertEquals(0, loadMoreCalls)

        rule.onNodeWithText(app.getString(R.string.xk_load_more)).performClick()
        rule.waitForIdle()

        assertEquals("Manual load-more with active filter should fetch until a new match appears", 2, loadMoreCalls)
        rule.onNodeWithText("Course 000").assertIsDisplayed()
        rule.onNodeWithText("Course 004").assertIsDisplayed()
    }

    @Test
    fun loadingMoreWithEmptyVisibleShowsLoadingProgressInsteadOfEmptyState() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        mountContent(
            initialState =
                JxfwCourseSelectionState(
                    window = sampleWindow(),
                    available = emptyList(),
                    availableTotal = 20,
                    loadingMore = true,
                    reachedEnd = false,
                ),
        )

        rule.onNodeWithText(app.getString(R.string.xk_loading_more)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.xk_empty_available_title)).assertDoesNotExist()
    }

    @Test
    fun standardEmptyStatePreservedWhenUnfilteredAndNoMorePages() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        mountContent(
            initialState =
                JxfwCourseSelectionState(
                    window = sampleWindow(),
                    available = emptyList(),
                    availableTotal = 0,
                    reachedEnd = true,
                ),
        )

        rule.onNodeWithText(app.getString(R.string.xk_empty_available_title)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.xk_empty_available_hint)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.xk_load_more)).assertDoesNotExist()
        rule.onNodeWithText(app.getString(R.string.xk_clear_filters)).assertDoesNotExist()
    }
}
