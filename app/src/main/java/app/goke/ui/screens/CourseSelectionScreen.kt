package app.goke.ui.screens

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.core.jxfw.JxfwGeneralCourseType
import app.goke.core.jxfw.JxfwParse
import app.goke.core.jxfw.JxfwXkParse
import app.goke.core.jxfw.XkActionResult
import app.goke.core.jxfw.XkConflict
import app.goke.core.jxfw.XkConflictSource
import app.goke.core.jxfw.XkCourseDetail
import app.goke.core.jxfw.XkCourseItem
import app.goke.core.jxfw.XkCreditWallet
import app.goke.core.jxfw.XkFailureKind
import app.goke.core.jxfw.XkOccupiedSlot
import app.goke.core.jxfw.XkOpenPlan
import app.goke.core.jxfw.XkScheduleSummary
import app.goke.core.jxfw.XkSlotConflict
import app.goke.core.jxfw.XkWindowStatus
import app.goke.core.jxfw.XkWishlistItem
import app.goke.core.jxfw.XkWishlistOps
import app.goke.debug.DebugHooks
import app.goke.jxfw.JxfwCourseSelectionState
import app.goke.jxfw.JxfwException
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.LocalRecompositionCounter
import app.goke.ui.OnJxfwAuthReturn
import app.goke.ui.Route
import app.goke.ui.components.AnimatedErrorBanner
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.components.ConflictCard
import app.goke.ui.components.EmptyState
import app.goke.ui.components.ErrorMessageMapper
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.ExpressiveHeroCard
import app.goke.ui.components.FlatOptionRow
import app.goke.ui.components.HoldDragMenu
import app.goke.ui.components.HoldDragOption
import app.goke.ui.components.InlineTabItem
import app.goke.ui.components.JxfwCaptchaRecoveryHost
import app.goke.ui.components.JxfwErrorBanner
import app.goke.ui.components.MintAlertDialog
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintContentSwap
import app.goke.ui.components.MintLinearProgressIndicator
import app.goke.ui.components.MintProgressIndicator
import app.goke.ui.components.MintScreen
import app.goke.ui.components.MintSearchBar
import app.goke.ui.components.SectionLabel
import app.goke.ui.components.SegmentedPill
import app.goke.ui.components.Tag
import app.goke.ui.components.TonalField
import app.goke.ui.components.expressiveItemShape
import app.goke.ui.components.mintClickable
import app.goke.ui.components.rememberJxfwCaptchaRecovery
import app.goke.ui.icons.Checklist
import app.goke.ui.icons.DeleteOutline
import app.goke.ui.icons.Schedule
import app.goke.ui.icons.School
import app.goke.ui.theme.LocalThemeScope
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

internal const val XK_MAX_AUTO_FETCH_PAGES = 3

private enum class XkTab { AVAILABLE, WISHLIST, ENROLLED }

private enum class XkConfirmMode { ENROLL, DROP }

private data class XkConfirmRequest(
    val item: XkCourseItem,
    val mode: XkConfirmMode,
)

private data class XkAutoFetchContext(
    val onlyHasSeats: Boolean,
    val onlyNoConflict: Boolean,
    val selectedGeneralType: JxfwGeneralCourseType?,
    val searchKey: String,
    val searchValue: String,
)

private data class XkAutoFetchSession(
    val targetMinVisible: Int,
    val dispatchedPages: Int,
    val awaitingAfterPage: Int,
    val awaitingAfterSize: Int,
    val sawLoadingMore: Boolean = false,
    val initialError: String? = null,
)

/** 「选课」：直连广工教务选课门户，支持窗口状态、学分钱包、时间冲突检测与选退课。 */
@Composable
fun CourseSelectionScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val app = LocalApp.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()

    val jxfwState by app.jxfw.state.collectAsStateWithLifecycle()
    val xkState by app.jxfw.xkState.collectAsStateWithLifecycle()
    var cookieSessionActive by remember { mutableStateOf(app.jxfw.exportSessionCookieHeader() != null) }
    var showCookieSheet by remember { mutableStateOf(false) }
    var cookieBusy by remember { mutableStateOf(false) }
    val effectiveLoggedIn = jxfwState.loggedIn || cookieSessionActive

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { app.jxfw.hydrate() }
        cookieSessionActive = app.jxfw.exportSessionCookieHeader() != null
    }

    LaunchedEffect(effectiveLoggedIn) {
        if (effectiveLoggedIn && xkState.window == null && !xkState.loading) {
            app.jxfw.loadCourseSelection()
        }
    }

    val onRefresh: () -> Unit = {
        scope.launch {
            app.jxfw
                .loadCourseSelection(
                    searchKey = xkState.searchKey.ifBlank { "kcmc" },
                    searchValue = xkState.searchValue,
                    page = 1,
                ).onSuccess {
                    actions.feedback(FeedbackEvent.SUCCESS)
                }
        }
    }

    val captchaRecovery =
        rememberJxfwCaptchaRecovery(
            username = jxfwState.username.orEmpty(),
            onRetry = onRefresh,
        )

    OnJxfwAuthReturn(nav = nav) {
        if (!xkState.loading) {
            onRefresh()
        }
    }

    CourseSelectionContent(
        loggedIn = effectiveLoggedIn,
        xkState = xkState,
        supportsCookieSession = app.jxfw.supportsCookieSession,
        onOpenCookieSheet = { showCookieSheet = true },
        onBack = onBack,
        onOpenJxfw = { nav.push(Route.Jxfw(returnToCaller = true)) },
        onRefresh = onRefresh,
        onStartCaptcha = captchaRecovery::start,
        onSearch = { key, value ->
            scope.launch {
                app.jxfw.loadCourseSelection(
                    searchKey = key,
                    searchValue = value,
                    page = 1,
                    refresh = false,
                )
            }
        },
        onLoadMore = {
            scope.launch {
                val current = app.jxfw.xkState.value
                app.jxfw.loadCourseSelection(
                    searchKey = current.searchKey.ifBlank { "kcmc" },
                    searchValue = current.searchValue,
                    page = current.currentPage + 1,
                )
            }
        },
        onLoadDetail = { item -> app.jxfw.loadCourseDetail(item) },
        onEnroll = { item ->
            scope.launch {
                app.jxfw
                    .enrollCourse(item)
                    .onSuccess { res ->
                        when (res) {
                            is XkActionResult.Success -> {
                                actions.feedback(FeedbackEvent.SUCCESS)
                                actions.toast(resources.getString(R.string.xk_enroll_success, item.displayName))
                            }

                            is XkActionResult.Failure -> {
                                actions.toast(formatXkFailure(ctx, res.kind, res.reason))
                            }
                        }
                    }.onFailure { err ->
                        actions.toast(ErrorMessageMapper.mapJxfwMessage(ctx, err, R.string.xk_err_other_default))
                    }
            }
        },
        onDrop = { item ->
            scope.launch {
                app.jxfw
                    .dropCourse(item)
                    .onSuccess { res ->
                        when (res) {
                            is XkActionResult.Success -> {
                                actions.feedback(FeedbackEvent.SUCCESS)
                                actions.toast(resources.getString(R.string.xk_drop_success, item.displayName))
                            }

                            is XkActionResult.Failure -> {
                                actions.toast(formatXkFailure(ctx, res.kind, res.reason))
                            }
                        }
                    }.onFailure { err ->
                        actions.toast(ErrorMessageMapper.mapJxfwMessage(ctx, err, R.string.xk_err_other_default))
                    }
            }
        },
        onSwap = { dropItem, enrollItem ->
            scope.launch {
                app.jxfw
                    .dropCourse(dropItem)
                    .onSuccess { dropRes ->
                        when (dropRes) {
                            is XkActionResult.Success -> {
                                delay(1_050L)
                                app.jxfw
                                    .enrollCourse(enrollItem)
                                    .onSuccess { enrollRes ->
                                        when (enrollRes) {
                                            is XkActionResult.Success -> {
                                                actions.feedback(FeedbackEvent.SUCCESS)
                                                actions.toast(resources.getString(R.string.xk_swap_success, enrollItem.displayName))
                                            }

                                            is XkActionResult.Failure -> {
                                                actions.toast(
                                                    resources.getString(
                                                        R.string.xk_swap_dropped_only,
                                                        dropItem.displayName,
                                                        formatXkFailure(ctx, enrollRes.kind, enrollRes.reason),
                                                    ),
                                                )
                                            }
                                        }
                                    }.onFailure { err ->
                                        actions.toast(
                                            resources.getString(
                                                R.string.xk_swap_dropped_only,
                                                dropItem.displayName,
                                                ErrorMessageMapper.mapJxfwMessage(ctx, err, R.string.xk_err_other_default),
                                            ),
                                        )
                                    }
                            }

                            is XkActionResult.Failure -> {
                                actions.toast(formatXkFailure(ctx, dropRes.kind, dropRes.reason))
                            }
                        }
                    }.onFailure { err ->
                        actions.toast(ErrorMessageMapper.mapJxfwMessage(ctx, err, R.string.xk_err_other_default))
                    }
            }
        },
        onPortalSelfCheck = {
            app.portalChecker.requestAutoCheckOnNextOpen()
            nav.push(Route.Reliability)
        },
        onAddToWishlist = { item, priority ->
            app.jxfw.addToXkWishlist(item, priority)
            actions.toast(resources.getString(R.string.xk_wishlist_added_toast, priority, item.parsedTitle.shortTitle))
        },
        onRemoveFromWishlist = { kcrwdm, name ->
            app.jxfw.removeFromXkWishlist(kcrwdm)
            actions.toast(resources.getString(R.string.xk_wishlist_removed_toast, name))
        },
        onSetWishlistPriority = { kcrwdm, priority ->
            app.jxfw.setXkWishlistPriority(kcrwdm, priority)
        },
        onMoveWishlistItem = { kcrwdm, delta ->
            app.jxfw.moveXkWishlistItem(kcrwdm, delta)
        },
        onClearWishlist = {
            app.jxfw.clearXkWishlist()
        },
    )

    JxfwCaptchaRecoveryHost(captchaRecovery)

    if (showCookieSheet) {
        XkCookieSessionSheet(
            busy = cookieBusy,
            exportedCookie = remember(showCookieSheet, effectiveLoggedIn, xkState.window) { app.jxfw.exportSessionCookieHeader() },
            portalHost = app.jxfw.portalHost,
            onDismiss = { if (!cookieBusy) showCookieSheet = false },
            onLoginWithCookie = { rawCookie ->
                val trimmed = rawCookie.trim()
                if (trimmed.isEmpty()) {
                    actions.toast(resources.getString(R.string.xk_cookie_login_empty))
                    return@XkCookieSessionSheet
                }
                cookieBusy = true
                scope.launch {
                    app.jxfw
                        .loginWithCookieHeader(trimmed)
                        .onSuccess { names ->
                            cookieSessionActive = true
                            cookieBusy = false
                            showCookieSheet = false
                            actions.feedback(FeedbackEvent.SUCCESS)
                            actions.toast(
                                resources.getString(
                                    R.string.xk_cookie_login_success,
                                    names.joinToString(", ").ifBlank { "OK" },
                                ),
                            )
                            app.jxfw.loadCourseSelection(
                                searchKey = xkState.searchKey.ifBlank { "kcmc" },
                                searchValue = xkState.searchValue,
                                page = 1,
                            )
                        }.onFailure { err ->
                            cookieBusy = false
                            actions.toast(ErrorMessageMapper.mapJxfwMessage(ctx, err, R.string.xk_err_other_default))
                        }
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CourseSelectionContent(
    loggedIn: Boolean,
    xkState: JxfwCourseSelectionState,
    onBack: () -> Unit,
    onOpenJxfw: () -> Unit,
    onRefresh: () -> Unit,
    onSearch: (String, String) -> Unit,
    onLoadMore: () -> Unit,
    onLoadDetail: suspend (XkCourseItem) -> Result<XkCourseDetail>,
    onEnroll: (XkCourseItem) -> Unit,
    onDrop: (XkCourseItem) -> Unit,
    onSwap: (XkCourseItem, XkCourseItem) -> Unit = { _, _ -> },
    onStartCaptcha: (() -> Unit)? = null,
    onPortalSelfCheck: (() -> Unit)? = null,
    supportsCookieSession: Boolean = false,
    onOpenCookieSheet: () -> Unit = {},
    onAddToWishlist: (XkCourseItem, Int) -> Unit = { _, _ -> },
    onRemoveFromWishlist: (String, String) -> Unit = { _, _ -> },
    onSetWishlistPriority: (String, Int) -> Unit = { _, _ -> },
    onMoveWishlistItem: (String, Int) -> Unit = { _, _ -> },
    onClearWishlist: () -> Unit = {},
) {
    LocalRecompositionCounter.current?.invoke("CourseSelectionContent")
    var tab by rememberSaveable { mutableStateOf(XkTab.AVAILABLE) }
    val searchKeyState = rememberSaveable { mutableStateOf(xkState.searchKey.ifBlank { "kcmc" }) }
    val searchQueryState = rememberSaveable { mutableStateOf(xkState.searchValue) }
    var onlyHasSeats by rememberSaveable { mutableStateOf(false) }
    var onlyNoConflict by rememberSaveable { mutableStateOf(false) }
    var selectedGeneralType by rememberSaveable { mutableStateOf<JxfwGeneralCourseType?>(null) }
    var selectedItem by remember { mutableStateOf<XkCourseItem?>(null) }
    var confirmRequest by remember { mutableStateOf<XkConfirmRequest?>(null) }
    var pendingSwap by remember { mutableStateOf<Pair<XkCourseItem, XkCourseItem>?>(null) }
    var pendingDrop by remember { mutableStateOf<Pair<XkCourseItem, Int>?>(null) }
    var showClearWishlistConfirm by remember { mutableStateOf(false) }
    var autoFetchSession by remember { mutableStateOf<XkAutoFetchSession?>(null) }
    var autoAttemptedContext by remember { mutableStateOf<XkAutoFetchContext?>(null) }
    val availableListState = rememberLazyListState()

    val wishlistById =
        remember(xkState.wishlist) {
            xkState.wishlist.associateBy { it.kcrwdm }
        }
    val existingTiers = remember(xkState.wishlist) { XkWishlistOps.existingTiers(xkState.wishlist) }
    val nextNewTier = remember(xkState.wishlist) { XkWishlistOps.nextNewTier(xkState.wishlist) }

    LaunchedEffect(xkState.searchKey, xkState.searchValue) {
        if (xkState.searchKey.isNotBlank()) {
            searchKeyState.value = xkState.searchKey
        }
        searchQueryState.value = xkState.searchValue
        if (autoFetchSession != null) {
            autoFetchSession = null
        }
    }

    val hasActiveFilters = onlyHasSeats || onlyNoConflict || selectedGeneralType != null
    val currentFilterContext =
        if (hasActiveFilters) {
            XkAutoFetchContext(
                onlyHasSeats = onlyHasSeats,
                onlyNoConflict = onlyNoConflict,
                selectedGeneralType = selectedGeneralType,
                searchKey = xkState.searchKey,
                searchValue = xkState.searchValue,
            )
        } else {
            null
        }
    val visibleAvailable =
        remember(xkState.available, onlyHasSeats, onlyNoConflict, selectedGeneralType) {
            xkState.available.filter { item ->
                (!onlyHasSeats || !item.isFull) &&
                    (!onlyNoConflict || !item.hasConflict) &&
                    (selectedGeneralType == null || item.generalType == selectedGeneralType)
            }
        }
    val enrolledGeneralCredits =
        remember(xkState.enrolled) {
            JxfwXkParse.summarizeGeneralCredits(xkState.enrolled)
        }
    val shouldStartAutoFetch =
        loggedIn &&
            xkState.window != null &&
            tab == XkTab.AVAILABLE &&
            hasActiveFilters &&
            visibleAvailable.isEmpty() &&
            xkState.hasMore &&
            xkState.lastError == null &&
            !xkState.loading &&
            !xkState.loadingMore &&
            autoFetchSession == null &&
            autoAttemptedContext != currentFilterContext
    val isFetchingMore = xkState.loadingMore || autoFetchSession != null || shouldStartAutoFetch

    LaunchedEffect(
        loggedIn,
        xkState.window != null,
        tab,
        hasActiveFilters,
        currentFilterContext,
        visibleAvailable.size,
        xkState.available.size,
        xkState.currentPage,
        xkState.hasMore,
        xkState.loading,
        xkState.loadingMore,
        xkState.lastError,
        autoFetchSession,
    ) {
        if (!loggedIn || xkState.window == null || tab != XkTab.AVAILABLE || !hasActiveFilters) {
            if (autoFetchSession != null) {
                autoFetchSession = null
            }
            if (!hasActiveFilters && autoAttemptedContext != null) {
                autoAttemptedContext = null
            }
            return@LaunchedEffect
        }

        val session = autoFetchSession
        if (session != null) {
            if (xkState.loading) {
                autoFetchSession = null
                return@LaunchedEffect
            }
            if (xkState.loadingMore) {
                if (!session.sawLoadingMore || (session.initialError != null && xkState.lastError == null)) {
                    autoFetchSession =
                        session.copy(
                            sawLoadingMore = true,
                            initialError = xkState.lastError,
                        )
                }
                return@LaunchedEffect
            }

            val errorOccurred =
                xkState.lastError != null &&
                    (session.initialError == null || xkState.lastError != session.initialError || session.sawLoadingMore)
            if (errorOccurred) {
                autoFetchSession = null
                return@LaunchedEffect
            }

            val pageAdvanced =
                xkState.currentPage != session.awaitingAfterPage ||
                    xkState.available.size != session.awaitingAfterSize
            if (!pageAdvanced) {
                if (session.sawLoadingMore) {
                    autoFetchSession = null
                }
                return@LaunchedEffect
            }

            if (
                visibleAvailable.size >= session.targetMinVisible ||
                !xkState.hasMore ||
                session.dispatchedPages >= XK_MAX_AUTO_FETCH_PAGES
            ) {
                autoFetchSession = null
                return@LaunchedEffect
            }

            autoFetchSession =
                XkAutoFetchSession(
                    targetMinVisible = session.targetMinVisible,
                    dispatchedPages = session.dispatchedPages + 1,
                    awaitingAfterPage = xkState.currentPage,
                    awaitingAfterSize = xkState.available.size,
                    sawLoadingMore = false,
                    initialError = null,
                )
            onLoadMore()
            return@LaunchedEffect
        }

        if (shouldStartAutoFetch) {
            autoAttemptedContext = currentFilterContext
            autoFetchSession =
                XkAutoFetchSession(
                    targetMinVisible = 1,
                    dispatchedPages = 1,
                    awaitingAfterPage = xkState.currentPage,
                    awaitingAfterSize = xkState.available.size,
                    sawLoadingMore = false,
                    initialError = null,
                )
            onLoadMore()
        }
    }

    val availableKeys = remember(visibleAvailable) { buildCourseItemKeys("avail", visibleAvailable) }
    val enrolledKeys = remember(xkState.enrolled) { buildCourseItemKeys("enrolled", xkState.enrolled) }

    val requestEnroll: (XkCourseItem) -> Unit = { target ->
        val w = xkState.window
        val maxCourses = w?.maxCourses
        val quotaFull = maxCourses != null && maxCourses > 0 && xkState.enrolled.size >= maxCourses
        val notAlreadyEnrolled = xkState.enrolled.none { it.kcrwdm == target.kcrwdm }
        if (w?.canDrop == true && quotaFull && notAlreadyEnrolled && xkState.enrolled.isNotEmpty()) {
            pendingSwap = xkState.enrolled.first() to target
        } else {
            confirmRequest = XkConfirmRequest(target, XkConfirmMode.ENROLL)
        }
    }
    val onCardClick = remember { { item: XkCourseItem -> selectedItem = item } }
    val onCardDropClick = remember { { item: XkCourseItem -> pendingDrop = item to 1 } }
    val onCardSelectWishlistTier =
        remember(onAddToWishlist, onRemoveFromWishlist) {
            { item: XkCourseItem, tier: Int ->
                if (tier < 0) {
                    onRemoveFromWishlist(item.kcrwdm, item.parsedTitle.shortTitle)
                } else {
                    onAddToWishlist(item, tier)
                }
            }
        }
    val onSearchDraftChanged =
        remember {
            {
                if (autoFetchSession != null) {
                    autoFetchSession = null
                }
            }
        }
    val onSearchSubmit =
        remember(onSearch) {
            { key: String, value: String ->
                autoFetchSession = null
                autoAttemptedContext = null
                onSearch(key, value)
            }
        }
    val onRefreshAll =
        remember(onRefresh) {
            {
                autoFetchSession = null
                autoAttemptedContext = null
                onRefresh()
            }
        }
    val onToggleHasSeats =
        remember {
            {
                autoFetchSession = null
                autoAttemptedContext = null
                onlyHasSeats = !onlyHasSeats
            }
        }
    val onToggleNoConflict =
        remember {
            {
                autoFetchSession = null
                autoAttemptedContext = null
                onlyNoConflict = !onlyNoConflict
            }
        }
    val onToggleGeneralType =
        remember {
            { type: JxfwGeneralCourseType ->
                autoFetchSession = null
                autoAttemptedContext = null
                selectedGeneralType = if (selectedGeneralType == type) null else type
            }
        }
    val onClearFilters =
        remember {
            {
                autoFetchSession = null
                autoAttemptedContext = null
                onlyHasSeats = false
                onlyNoConflict = false
                selectedGeneralType = null
            }
        }
    val triggerLoadMore = {
        if (!xkState.loading && !xkState.loadingMore && autoFetchSession == null) {
            if (hasActiveFilters) {
                autoAttemptedContext = currentFilterContext
                autoFetchSession =
                    XkAutoFetchSession(
                        targetMinVisible = visibleAvailable.size + 1,
                        dispatchedPages = 1,
                        awaitingAfterPage = xkState.currentPage,
                        awaitingAfterSize = xkState.available.size,
                        sawLoadingMore = false,
                        initialError = xkState.lastError,
                    )
            }
            onLoadMore()
        }
    }

    MintScreen(
        title = stringResource(R.string.xk_title),
        onBack = onBack,
        actions = {
            if (supportsCookieSession) {
                XkCompactPillButton(
                    text = stringResource(R.string.xk_cookie_action),
                    onClick = onOpenCookieSheet,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                )
            }
            Tag(
                text = stringResource(R.string.xk_exp_badge),
                bg = MaterialTheme.colorScheme.tertiaryContainer,
                fg = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        },
        onRefresh = if (loggedIn) onRefreshAll else null,
        isRefreshing = xkState.loading,
        refreshContentDescription = stringResource(R.string.xk_refresh_cd),
    ) {
        val bodyStage =
            when {
                !loggedIn -> XkBodyStage.NOT_LOGGED_IN
                xkState.window == null && xkState.loading && xkState.lastError == null -> XkBodyStage.LOADING
                else -> XkBodyStage.CONTENT
            }
        MintContentSwap(
            targetState = bodyStage,
            modifier = Modifier.fillMaxSize(),
            label = "xk-body-stage",
        ) { stage ->
            when (stage) {
                XkBodyStage.NOT_LOGGED_IN -> {
                    EmptyState(
                        title = stringResource(R.string.xk_not_logged_in_title),
                        hint = stringResource(R.string.xk_not_logged_in_hint),
                        icon = Icons.Rounded.School,
                        actionLabel = stringResource(R.string.jxfw_card_bind_action),
                        onAction = onOpenJxfw,
                        modifier = Modifier.padding(top = 48.dp, start = 24.dp, end = 24.dp),
                    )
                }

                XkBodyStage.LOADING -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            MintProgressIndicator()
                            Text(
                                stringResource(R.string.xk_loading),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                XkBodyStage.CONTENT -> {
                    val window = xkState.window
                    LaunchedEffect(
                        availableListState,
                        tab,
                        xkState.hasMore,
                        xkState.loading,
                        xkState.loadingMore,
                        isFetchingMore,
                        xkState.lastError,
                        visibleAvailable.size,
                    ) {
                        if (tab != XkTab.AVAILABLE || !xkState.hasMore || xkState.lastError != null || visibleAvailable.isEmpty()) {
                            return@LaunchedEffect
                        }
                        snapshotFlow {
                            val info = availableListState.layoutInfo
                            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
                            val totalItems = info.totalItemsCount
                            val userScrolled = availableListState.firstVisibleItemIndex > 0 || availableListState.isScrollInProgress
                            userScrolled && totalItems > 0 && lastVisible >= totalItems - 4
                        }.collect { nearEnd ->
                            if (nearEnd && !xkState.loading && !xkState.loadingMore && !isFetchingMore && xkState.hasMore && xkState.lastError == null) {
                                triggerLoadMore()
                            }
                        }
                    }
                    LazyColumn(
                        state = availableListState,
                        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        item(key = "debug-banner") {
                            DebugHooks.CourseSelectionDebugBanner(onRefresh = onRefreshAll)
                        }
                        item(key = "error") {
                            AnimatedErrorBanner(
                                error = xkState.lastError?.let { xkState.lastErrorKind to it },
                                modifier =
                                    Modifier.animateItem(
                                        fadeInSpec = MintTheme.effects(),
                                        placementSpec = MintTheme.spec(),
                                        fadeOutSpec = MintTheme.fastEffects(),
                                    ),
                                label = "xk-error-banner",
                            ) { (kind, raw) ->
                                Box(Modifier.padding(bottom = 8.dp)) {
                                    XkErrorBanner(
                                        kind = kind,
                                        raw = raw,
                                        loading = xkState.loading,
                                        onRetry = onRefreshAll,
                                        onOpenJxfw = onOpenJxfw,
                                        onStartCaptcha = onStartCaptcha,
                                        onPortalSelfCheck = onPortalSelfCheck,
                                    )
                                }
                            }
                        }

                        item(key = "exp-disclaimer") {
                            Box(Modifier.padding(bottom = 8.dp)) {
                                XkExpDisclaimerBanner()
                            }
                        }

                        if (window == null) return@LazyColumn

                        if (!window.isOpen) {
                            item(key = "closed-window") {
                                Box(Modifier.padding(bottom = 8.dp)) {
                                    XkClosedWindowCard(window = window)
                                }
                            }
                        } else {
                            item(key = "open-summary") {
                                Box(Modifier.padding(bottom = 8.dp)) {
                                    XkOpenSummaryCard(
                                        window = window,
                                        wallet = xkState.wallet,
                                        enrolledGeneralCredits = enrolledGeneralCredits,
                                        loading = xkState.loading,
                                    )
                                }
                            }
                        }

                        item(key = "tabs") {
                            val availableLabel =
                                if (xkState.availableTotal > 0) {
                                    stringResource(R.string.xk_tab_available_count, xkState.availableTotal)
                                } else {
                                    stringResource(R.string.xk_tab_available)
                                }
                            val wishlistLabel =
                                if (xkState.wishlist.isNotEmpty()) {
                                    stringResource(R.string.xk_tab_wishlist_count, xkState.wishlist.size)
                                } else {
                                    stringResource(R.string.xk_tab_wishlist)
                                }
                            val enrolledLabel = stringResource(R.string.xk_tab_enrolled_count, xkState.enrolled.size)
                            Box(Modifier.padding(bottom = 8.dp)) {
                                SegmentedPill(
                                    options =
                                        listOf(
                                            XkTab.AVAILABLE to availableLabel,
                                            XkTab.WISHLIST to wishlistLabel,
                                            XkTab.ENROLLED to enrolledLabel,
                                        ),
                                    selected = tab,
                                    onSelect = { tab = it },
                                )
                            }
                        }

                        when (tab) {
                            XkTab.AVAILABLE -> {
                                item(key = "search-panel", contentType = "search-panel") {
                                    Box(Modifier.padding(bottom = 8.dp)) {
                                        XkSearchAndFilterPanel(
                                            searchKeyState = searchKeyState,
                                            searchQueryState = searchQueryState,
                                            onlyHasSeats = onlyHasSeats,
                                            onlyNoConflict = onlyNoConflict,
                                            selectedGeneralType = selectedGeneralType,
                                            onSearch = onSearchSubmit,
                                            onSearchDraftChanged = onSearchDraftChanged,
                                            onToggleHasSeats = onToggleHasSeats,
                                            onToggleNoConflict = onToggleNoConflict,
                                            onToggleGeneralType = onToggleGeneralType,
                                        )
                                    }
                                }

                                if (visibleAvailable.isEmpty()) {
                                    if (isFetchingMore) {
                                        item(key = "available-loading-more", contentType = "loading-more") {
                                            XkInlineLoadingMoreIndicator(
                                                filtered = hasActiveFilters,
                                                modifier =
                                                    Modifier
                                                        .animateItem(
                                                            fadeInSpec = MintTheme.effects(),
                                                            placementSpec = MintTheme.spec(),
                                                            fadeOutSpec = MintTheme.fastEffects(),
                                                        ).padding(top = 12.dp),
                                            )
                                        }
                                    } else if (!xkState.loading) {
                                        item(key = "available-empty", contentType = "empty-state") {
                                            val isFilteredEmpty = hasActiveFilters && xkState.available.isNotEmpty()
                                            val displayTotal = maxOf(xkState.availableTotal, xkState.available.size)
                                            val emptyModifier =
                                                Modifier
                                                    .animateItem(
                                                        fadeInSpec = MintTheme.effects(),
                                                        placementSpec = MintTheme.spec(),
                                                        fadeOutSpec = MintTheme.fastEffects(),
                                                    ).padding(top = 12.dp)
                                            when {
                                                isFilteredEmpty && xkState.hasMore -> {
                                                    EmptyState(
                                                        title = stringResource(R.string.xk_empty_filtered_title),
                                                        hint =
                                                            stringResource(
                                                                R.string.xk_empty_filtered_hint_more,
                                                                xkState.available.size,
                                                                displayTotal,
                                                            ),
                                                        icon = Icons.Rounded.Checklist,
                                                        actionLabel = stringResource(R.string.xk_load_more),
                                                        onAction = triggerLoadMore,
                                                        secondaryLabel = stringResource(R.string.xk_clear_filters),
                                                        onSecondary = onClearFilters,
                                                        modifier = emptyModifier,
                                                    )
                                                }

                                                isFilteredEmpty -> {
                                                    EmptyState(
                                                        title = stringResource(R.string.xk_empty_filtered_title),
                                                        hint =
                                                            stringResource(
                                                                R.string.xk_empty_filtered_hint_all,
                                                                xkState.available.size,
                                                                displayTotal,
                                                            ),
                                                        icon = Icons.Rounded.Checklist,
                                                        actionLabel = stringResource(R.string.xk_clear_filters),
                                                        onAction = onClearFilters,
                                                        modifier = emptyModifier,
                                                    )
                                                }

                                                xkState.hasMore -> {
                                                    EmptyState(
                                                        title = stringResource(R.string.xk_empty_available_title),
                                                        hint = stringResource(R.string.xk_empty_available_hint),
                                                        icon = Icons.Rounded.Checklist,
                                                        actionLabel = stringResource(R.string.xk_load_more),
                                                        onAction = triggerLoadMore,
                                                        secondaryLabel =
                                                            if (hasActiveFilters) {
                                                                stringResource(R.string.xk_clear_filters)
                                                            } else {
                                                                null
                                                            },
                                                        onSecondary = if (hasActiveFilters) onClearFilters else null,
                                                        modifier = emptyModifier,
                                                    )
                                                }

                                                else -> {
                                                    EmptyState(
                                                        title = stringResource(R.string.xk_empty_available_title),
                                                        hint = stringResource(R.string.xk_empty_available_hint),
                                                        icon = Icons.Rounded.Checklist,
                                                        modifier = emptyModifier,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    itemsIndexed(
                                        items = visibleAvailable,
                                        key = { idx, _ -> availableKeys[idx] },
                                        contentType = { _, _ -> "course-card" },
                                    ) { idx, item ->
                                        val wishEntry = wishlistById[item.kcrwdm]
                                        XkCourseCard(
                                            item = item,
                                            canDrop = window.canDrop,
                                            busy = xkState.actionBusyId == item.kcrwdm,
                                            actionsDisabled = xkState.actionBusyId != null,
                                            wishlistPriority = wishEntry?.priority,
                                            existingTiers = existingTiers,
                                            nextNewTier = nextNewTier,
                                            shape = expressiveItemShape(idx, visibleAvailable.size),
                                            modifier =
                                                Modifier.animateItem(
                                                    fadeInSpec = MintTheme.effects(),
                                                    placementSpec = MintTheme.spec(),
                                                    fadeOutSpec = MintTheme.fastEffects(),
                                                ),
                                            onClick = onCardClick,
                                            onDropClick = onCardDropClick,
                                            onSelectWishlistTier = onCardSelectWishlistTier,
                                        )
                                    }
                                    if (xkState.hasMore) {
                                        item(key = "load-more", contentType = "load-more") {
                                            Box(
                                                modifier =
                                                    Modifier
                                                        .animateItem(
                                                            fadeInSpec = MintTheme.effects(),
                                                            placementSpec = MintTheme.spec(),
                                                            fadeOutSpec = MintTheme.fastEffects(),
                                                        ).fillMaxWidth()
                                                        .padding(top = 8.dp, bottom = 4.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                FilledTonalButton(
                                                    onClick = triggerLoadMore,
                                                    enabled = !isFetchingMore && !xkState.loading,
                                                    modifier = Modifier.heightIn(min = 48.dp),
                                                ) {
                                                    MintContentSwap(
                                                        targetState = isFetchingMore,
                                                        contentAlignment = Alignment.Center,
                                                        label = "xk-load-more-label",
                                                    ) { fetching ->
                                                        if (fetching) {
                                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                                MintProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                                                Spacer(Modifier.width(8.dp))
                                                                Text(stringResource(R.string.xk_loading_more))
                                                            }
                                                        } else {
                                                            Text(stringResource(R.string.xk_load_more))
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            XkTab.WISHLIST -> {
                                item(key = "wishlist-tab", contentType = "wishlist-tab") {
                                    val enrolledIds = remember(xkState.enrolled) { xkState.enrolled.map { it.kcrwdm }.toSet() }
                                    XkWishlistTabContent(
                                        wishlist = xkState.wishlist,
                                        maxCourses = window.maxCourses,
                                        enrolledCount = xkState.enrolled.size,
                                        windowOpen = window.isOpen,
                                        enrolledIds = enrolledIds,
                                        busyId = xkState.actionBusyId,
                                        actionsDisabled = xkState.actionBusyId != null,
                                        onSetPriority = onSetWishlistPriority,
                                        onMoveItem = onMoveWishlistItem,
                                        onRemoveItem = { entry -> onRemoveFromWishlist(entry.kcrwdm, entry.parsedTitle.shortTitle) },
                                        onRequestClear = { showClearWishlistConfirm = true },
                                        onEnrollItem = { entry ->
                                            val target =
                                                xkState.available.find { it.kcrwdm == entry.kcrwdm }
                                                    ?: xkState.enrolled.find { it.kcrwdm == entry.kcrwdm }
                                                    ?: entry.toFallbackCourseItem()
                                            requestEnroll(target)
                                        },
                                        onOpenItem = { entry ->
                                            selectedItem =
                                                xkState.available.find { it.kcrwdm == entry.kcrwdm }
                                                    ?: xkState.enrolled.find { it.kcrwdm == entry.kcrwdm }
                                                    ?: entry.toFallbackCourseItem()
                                        },
                                    )
                                }
                            }

                            XkTab.ENROLLED -> {
                                if (xkState.enrolled.isEmpty() && !xkState.loading) {
                                    item(key = "enrolled-empty", contentType = "empty-state") {
                                        EmptyState(
                                            title = stringResource(R.string.xk_empty_enrolled_title),
                                            hint = stringResource(R.string.xk_empty_enrolled_hint),
                                            icon = Icons.Rounded.Checklist,
                                            modifier = Modifier.padding(top = 12.dp),
                                        )
                                    }
                                } else {
                                    itemsIndexed(
                                        items = xkState.enrolled,
                                        key = { idx, _ -> enrolledKeys[idx] },
                                        contentType = { _, _ -> "course-card" },
                                    ) { idx, item ->
                                        XkCourseCard(
                                            item = item,
                                            canDrop = window.canDrop,
                                            busy = xkState.actionBusyId == item.kcrwdm,
                                            actionsDisabled = xkState.actionBusyId != null,
                                            shape = expressiveItemShape(idx, xkState.enrolled.size),
                                            modifier =
                                                Modifier.animateItem(
                                                    fadeInSpec = MintTheme.effects(),
                                                    placementSpec = MintTheme.spec(),
                                                    fadeOutSpec = MintTheme.fastEffects(),
                                                ),
                                            onClick = onCardClick,
                                            onDropClick = onCardDropClick,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    selectedItem?.let { item ->
        XkCourseDetailSheet(
            item = item,
            occupiedSlots = xkState.occupiedSlots,
            canDrop = xkState.window?.canDrop ?: false,
            windowOpen = xkState.window?.isOpen ?: false,
            busy = xkState.actionBusyId == item.kcrwdm,
            wishlistPriority = wishlistById[item.kcrwdm]?.priority,
            existingTiers = existingTiers,
            nextNewTier = nextNewTier,
            onDismiss = { selectedItem = null },
            onLoadDetail = onLoadDetail,
            onOpenJxfw = {
                selectedItem = null
                onOpenJxfw()
            },
            onStartCaptcha = onStartCaptcha,
            onPortalSelfCheck =
                onPortalSelfCheck?.let { cb ->
                    {
                        selectedItem = null
                        cb()
                    }
                },
            onAddToWishlist = { priority -> onAddToWishlist(item, priority) },
            onRemoveFromWishlist = { onRemoveFromWishlist(item.kcrwdm, item.parsedTitle.shortTitle) },
            onEnrollClick = {
                selectedItem = null
                requestEnroll(item)
            },
            onDropClick = {
                selectedItem = null
                pendingDrop = item to 1
            },
        )
    }

    if (showClearWishlistConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.xk_wishlist_clear_title),
            text = stringResource(R.string.xk_wishlist_clear_body, xkState.wishlist.size),
            confirm = stringResource(R.string.xk_wishlist_clear),
            danger = true,
            onConfirm = {
                onClearWishlist()
                showClearWishlistConfirm = false
            },
            onDismiss = { showClearWishlistConfirm = false },
        )
    }

    confirmRequest?.let { req ->
        val ctx = LocalContext.current
        val (title, body, confirmLabel, danger) =
            when (req.mode) {
                XkConfirmMode.ENROLL -> {
                    val bodyText =
                        if (req.item.hasConflict) {
                            val lines = req.item.conflicts.joinToString("\n") { formatConflictLine(ctx, it) }
                            stringResource(R.string.xk_confirm_enroll_conflict_body, req.item.displayName, lines)
                        } else {
                            stringResource(R.string.xk_confirm_enroll_body, req.item.displayName)
                        }
                    ConfirmMeta(
                        title = stringResource(R.string.xk_confirm_enroll_title),
                        body = bodyText,
                        confirm = stringResource(R.string.xk_action_enroll),
                        danger = req.item.hasConflict,
                    )
                }

                XkConfirmMode.DROP -> {
                    ConfirmMeta(
                        title = stringResource(R.string.xk_confirm_drop_title),
                        body = stringResource(R.string.xk_confirm_drop_body, req.item.displayName),
                        confirm = stringResource(R.string.xk_action_drop),
                        danger = true,
                    )
                }
            }
        ConfirmDialog(
            title = title,
            text = body,
            confirm = confirmLabel,
            danger = danger,
            onConfirm = {
                when (req.mode) {
                    XkConfirmMode.ENROLL -> onEnroll(req.item)
                    XkConfirmMode.DROP -> onDrop(req.item)
                }
            },
            onDismiss = { confirmRequest = null },
        )
    }

    pendingSwap?.let { (dropItem, enrollItem) ->
        val limit = xkState.window?.maxCourses ?: xkState.enrolled.size
        ConfirmDialog(
            title = stringResource(R.string.xk_confirm_swap_title),
            text =
                stringResource(
                    R.string.xk_confirm_swap_body,
                    limit,
                    dropItem.displayName,
                    enrollItem.displayName,
                ),
            confirm = stringResource(R.string.xk_action_swap),
            danger = true,
            onConfirm = { onSwap(dropItem, enrollItem) },
            onDismiss = { pendingSwap = null },
        )
    }

    pendingDrop?.let { (item, step) ->
        MintAlertDialog(
            onDismissRequest = { pendingDrop = null },
            title = {
                MintContentSwap(
                    targetState = step,
                    label = "xk-drop-step-title",
                ) { currentStep ->
                    Text(stringResource(R.string.xk_confirm_drop_step_title, currentStep))
                }
            },
            text = {
                MintContentSwap(
                    targetState = step,
                    animateSize = true,
                    label = "xk-drop-step-body",
                ) { currentStep ->
                    val body =
                        when (currentStep) {
                            1 -> stringResource(R.string.xk_confirm_drop_step1_body, item.displayName)
                            2 -> stringResource(R.string.xk_confirm_drop_step2_body, item.displayName)
                            else -> stringResource(R.string.xk_confirm_drop_step3_body)
                        }
                    Text(body)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (step < 3) {
                            pendingDrop = item to (step + 1)
                        } else {
                            pendingDrop = null
                            onDrop(item)
                        }
                    },
                ) {
                    MintContentSwap(
                        targetState = step,
                        contentAlignment = Alignment.Center,
                        label = "xk-drop-step-confirm",
                    ) { currentStep ->
                        val confirmLabel =
                            if (currentStep < 3) {
                                stringResource(R.string.xk_confirm_drop_step_next, currentStep)
                            } else {
                                stringResource(R.string.xk_confirm_drop_step_final)
                            }
                        Text(confirmLabel, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDrop = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
            shape = RoundedCornerShape(28.dp),
        )
    }
}

private data class ConfirmMeta(
    val title: String,
    val body: String,
    val confirm: String,
    val danger: Boolean,
)

/** 卡片与顶栏共用的紧凑胶囊按钮：视觉高度统一为 32.dp，外层保留 48.dp 可触控区域。 */
@Composable
private fun XkCompactPillButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    busy: Boolean = false,
    containerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    val alpha by animateFloatAsState(
        targetValue = if (enabled) 1f else 0.45f,
        animationSpec = MintTheme.effects(),
        label = "xk-compact-pill-alpha",
    )
    Box(
        modifier =
            Modifier
                .heightIn(min = 48.dp)
                .widthIn(min = 48.dp)
                .clip(CircleShape)
                .mintClickable(enabled = enabled && !busy, pressedScale = 0.94f, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = containerColor.copy(alpha = containerColor.alpha * alpha),
            modifier = Modifier.height(32.dp),
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                MintContentSwap(
                    targetState = busy,
                    contentAlignment = Alignment.Center,
                    label = "xk-compact-pill-content",
                ) { isBusy ->
                    if (isBusy) {
                        MintProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = contentColor,
                        )
                    } else {
                        Text(
                            text = text,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = contentColor.copy(alpha = contentColor.alpha * alpha),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun XkCookieSessionSheet(
    busy: Boolean,
    exportedCookie: String?,
    portalHost: String,
    onDismiss: () -> Unit,
    onLoginWithCookie: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val scheme = MaterialTheme.colorScheme
    var cookieInput by remember { mutableStateOf("") }

    MintBottomSheet(
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = stringResource(R.string.xk_cookie_sheet_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = scheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.xk_cookie_import_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.xk_cookie_import_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                    TonalField(
                        label = stringResource(R.string.xk_cookie_input_label),
                        value = cookieInput,
                        onChange = { cookieInput = it },
                        singleLine = false,
                        minLines = 2,
                        maxLines = 4,
                        enabled = !busy,
                        placeholder = stringResource(R.string.xk_cookie_input_placeholder),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { onLoginWithCookie(cookieInput) },
                        enabled = !busy && cookieInput.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        MintContentSwap(
                            targetState = busy,
                            contentAlignment = Alignment.Center,
                            label = "xk-cookie-login-btn",
                        ) { isBusy ->
                            if (isBusy) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    MintProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = scheme.onPrimary,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.xk_cookie_login_loading))
                                }
                            } else {
                                Text(stringResource(R.string.xk_cookie_login_action))
                            }
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = scheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.xk_cookie_export_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text =
                            if (exportedCookie != null) {
                                stringResource(R.string.xk_cookie_export_hint)
                            } else {
                                stringResource(R.string.xk_cookie_export_empty)
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(
                            onClick = {
                                val value = exportedCookie ?: return@FilledTonalButton
                                val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                val clip = android.content.ClipData.newPlainText("goke-xk-cookie", value)
                                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                                    clip.description.extras =
                                        android.os.PersistableBundle().apply {
                                            putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
                                        }
                                }
                                cm.setPrimaryClip(clip)
                                android.widget.Toast
                                    .makeText(ctx, resources.getString(R.string.xk_cookie_copied), android.widget.Toast.LENGTH_SHORT)
                                    .show()
                            },
                            enabled = exportedCookie != null,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.xk_cookie_copy_action), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        FilledTonalButton(
                            onClick = {
                                runCatching {
                                    val targetUrl = portalHost.ifBlank { "https://jxfw.gdut.edu.cn" }
                                    val url = if (targetUrl.startsWith("http")) targetUrl else "https://$targetUrl"
                                    ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, url.toUri()))
                                }.onFailure {
                                    android.widget.Toast
                                        .makeText(ctx, resources.getString(R.string.xk_cookie_browser_failed), android.widget.Toast.LENGTH_SHORT)
                                        .show()
                                }
                            },
                            colors =
                                ButtonDefaults.filledTonalButtonColors(
                                    containerColor = scheme.surfaceContainerHighest,
                                    contentColor = scheme.onSurface,
                                ),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.xk_cookie_open_browser), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun XkExpDisclaimerBanner() {
    Text(
        text = stringResource(R.string.xk_exp_disclaimer),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
    )
}

@Composable
private fun XkErrorBanner(
    kind: JxfwException.Kind?,
    raw: String?,
    loading: Boolean,
    onRetry: () -> Unit,
    onOpenJxfw: () -> Unit,
    onStartCaptcha: (() -> Unit)? = null,
    onPortalSelfCheck: (() -> Unit)? = null,
) {
    JxfwErrorBanner(
        kind = kind,
        raw = raw,
        source = "CourseSelection",
        onRetry = onRetry,
        retryEnabled = !loading,
        onOpenJxfw = onOpenJxfw,
        reloginLabel = stringResource(R.string.xk_relogin_jxfw),
        onStartCaptcha = onStartCaptcha,
        onPortalSelfCheck = onPortalSelfCheck,
    )
}

@Composable
private fun XkClosedWindowCard(window: XkWindowStatus) {
    val scheme = MaterialTheme.colorScheme
    var plansExpanded by rememberSaveable(window.openPlans.size) { mutableStateOf(false) }
    MintCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        Icons.Rounded.Schedule,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        stringResource(R.string.xk_window_closed_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        window.headerNotice.ifBlank { stringResource(R.string.xk_window_closed_hint) },
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                XkWindowBadges(window = window)
            }
            if (window.openPlans.isNotEmpty()) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .mintClickable(pressedScale = 0.99f) { plansExpanded = !plansExpanded }
                            .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.xk_open_plans_toggle, window.openPlans.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.primary,
                    )
                    val chevronRotation by animateFloatAsState(
                        targetValue = if (plansExpanded) 180f else 0f,
                        animationSpec = MintTheme.spec(),
                        label = "xk-closed-window-chevron",
                    )
                    Icon(
                        Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = chevronRotation },
                    )
                }
                AnimatedVisibility(
                    visible = plansExpanded,
                    enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                    exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                    label = "xk-open-plans",
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        window.openPlans.forEach { plan ->
                            XkOpenPlanCard(plan = plan)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun XkOpenPlanCard(
    plan: XkOpenPlan,
    shape: Shape = MaterialTheme.shapes.large,
) {
    MintCard(shape = shape) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    plan.planName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                if (plan.planType.isNotBlank()) {
                    Tag(
                        text = plan.planType,
                        bg = MaterialTheme.colorScheme.primaryContainer,
                        fg = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            if (plan.startTime.isNotBlank() || plan.endTime.isNotBlank()) {
                Text(
                    stringResource(R.string.xk_plan_time_range, plan.startTime, plan.endTime),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun XkOpenSummaryCard(
    window: XkWindowStatus,
    wallet: XkCreditWallet?,
    enrolledGeneralCredits: Pair<Double, Double>,
    loading: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    val campusTheme = LocalThemeScope.current.campus
    val heroBg = if (campusTheme) scheme.primaryContainer else scheme.surfaceContainerHigh
    val heroFg = if (campusTheme) scheme.onPrimaryContainer else scheme.onSurface
    val heroSubFg = if (campusTheme) scheme.onPrimaryContainer.copy(alpha = 0.78f) else scheme.onSurfaceVariant
    var noticeExpanded by rememberSaveable(window.headerNotice) { mutableStateOf(false) }
    ExpressiveHeroCard(containerColor = heroBg) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    JxfwParse.termLabel(window.xnxqdm),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = heroFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Tag(
                    text = stringResource(R.string.xk_window_open_badge),
                    bg = scheme.surfaceContainerHigh,
                    fg = scheme.onSurface,
                )
            }
            val metaLine =
                listOfNotNull(
                    stringResource(if (window.canDrop) R.string.xk_can_drop else R.string.xk_cannot_drop),
                    window.maxCourses?.let { stringResource(R.string.xk_max_courses, it) },
                ).joinToString(" · ")
            Text(
                metaLine,
                style = MaterialTheme.typography.bodySmall,
                color = heroSubFg,
            )
            if (wallet != null) {
                val ratio =
                    if (wallet.totalCredits > 0.0) {
                        (wallet.usedCredits / wallet.totalCredits).toFloat().coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            stringResource(R.string.xk_wallet_title),
                            style = MaterialTheme.typography.labelMedium,
                            color = heroSubFg,
                        )
                        Text(
                            stringResource(
                                R.string.xk_wallet_summary,
                                formatNumber(wallet.availableCredits),
                                formatNumber(wallet.usedCredits),
                                formatNumber(wallet.totalCredits),
                            ),
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = heroFg,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    val animatedRatio by animateFloatAsState(
                        targetValue = ratio,
                        animationSpec = MintTheme.spec(),
                        label = "xk-credit-ratio",
                    )
                    LinearProgressIndicator(
                        progress = { animatedRatio },
                        color = heroFg,
                        trackColor = heroFg.copy(alpha = 0.2f),
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    )
                }
            }
            val (humanitiesCredits, naturalCredits) = enrolledGeneralCredits
            if (humanitiesCredits > 0.0 || naturalCredits > 0.0) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.xk_enrolled_general_summary),
                        style = MaterialTheme.typography.labelMedium,
                        color = heroSubFg,
                    )
                    if (humanitiesCredits > 0.0) {
                        Tag(
                            text = stringResource(R.string.grades_general_credits_humanities, formatNumber(humanitiesCredits)),
                            bg = scheme.tertiaryContainer,
                            fg = scheme.onTertiaryContainer,
                            tabularNums = true,
                        )
                    }
                    if (naturalCredits > 0.0) {
                        Tag(
                            text = stringResource(R.string.grades_general_credits_natural_science, formatNumber(naturalCredits)),
                            bg = scheme.secondaryContainer,
                            fg = scheme.onSecondaryContainer,
                            tabularNums = true,
                        )
                    }
                }
            }
            if (window.headerNotice.isNotBlank()) {
                Text(
                    window.headerNotice,
                    style = MaterialTheme.typography.bodySmall,
                    color = heroSubFg,
                    maxLines = if (noticeExpanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .animateContentSize(MintTheme.spec())
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .mintClickable(pressedScale = 0.99f) { noticeExpanded = !noticeExpanded }
                            .wrapContentHeight(Alignment.CenterVertically),
                )
            }
            AnimatedVisibility(
                visible = loading,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
            ) {
                MintLinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape))
            }
        }
    }
}

@Composable
private fun XkWindowBadges(window: XkWindowStatus) {
    val scheme = MaterialTheme.colorScheme
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Tag(
            text = stringResource(if (window.canDrop) R.string.xk_can_drop else R.string.xk_cannot_drop),
            bg = if (window.canDrop) scheme.secondaryContainer else scheme.surfaceContainerHighest,
            fg = if (window.canDrop) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
        )
        window.maxCourses?.let { maxCount ->
            Tag(
                text = stringResource(R.string.xk_max_courses, maxCount),
                bg = scheme.surfaceContainerHighest,
                fg = scheme.onSurfaceVariant,
            )
        }
    }
}

private fun buildCourseItemKeys(
    prefix: String,
    items: List<XkCourseItem>,
): List<String> {
    val seen = HashMap<String, Int>(items.size)
    return items.mapIndexed { idx, item ->
        val rawId = item.kcrwdm
        if (rawId.isBlank()) {
            "$prefix-idx-$idx"
        } else {
            val occurrence = seen.getOrDefault(rawId, 0)
            seen[rawId] = occurrence + 1
            if (occurrence == 0) "$prefix-$rawId" else "$prefix-$rawId#$occurrence"
        }
    }
}

@Composable
private fun XkInlineLoadingMoreIndicator(
    filtered: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MintProgressIndicator()
        Text(
            text = stringResource(if (filtered) R.string.xk_auto_fetching_more else R.string.xk_loading_more),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun XkSearchAndFilterPanel(
    searchKeyState: MutableState<String>,
    searchQueryState: MutableState<String>,
    onlyHasSeats: Boolean,
    onlyNoConflict: Boolean,
    selectedGeneralType: JxfwGeneralCourseType?,
    onSearch: (String, String) -> Unit,
    onSearchDraftChanged: () -> Unit,
    onToggleHasSeats: () -> Unit,
    onToggleNoConflict: () -> Unit,
    onToggleGeneralType: (JxfwGeneralCourseType) -> Unit,
) {
    LocalRecompositionCounter.current?.invoke("XkSearchAndFilterPanel")
    val scheme = MaterialTheme.colorScheme
    val searchLabel = stringResource(R.string.xk_search_label)
    val searchKey = searchKeyState.value
    val searchQuery = searchQueryState.value

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MintSearchBar(
            value = searchQuery,
            onValueChange = {
                searchQueryState.value = it
                onSearchDraftChanged()
            },
            placeholder = stringResource(R.string.xk_search_placeholder),
            contentDescription = searchLabel,
            clearContentDescription = stringResource(R.string.xk_search_clear_cd),
            onClear = {
                searchQueryState.value = ""
                onSearch(searchKeyState.value, "")
            },
            onSearch = { onSearch(searchKeyState.value, searchQueryState.value.trim()) },
            submitContentDescription = stringResource(R.string.xk_search_cd),
        )

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(
                listOf(
                    "kcmc" to R.string.xk_search_key_name,
                    "teaxm" to R.string.xk_search_key_teacher,
                    "kcflmc" to R.string.xk_search_key_category,
                ),
                key = { it.first },
            ) { (key, labelRes) ->
                InlineTabItem(
                    label = stringResource(labelRes),
                    selected = searchKey == key,
                    onClick = {
                        searchKeyState.value = key
                        onSearchDraftChanged()
                    },
                )
            }
            item(key = "filter-divider") {
                Box(
                    Modifier
                        .width(1.dp)
                        .height(18.dp)
                        .background(scheme.outlineVariant.copy(alpha = 0.6f)),
                )
            }
            item(key = "only-seats") {
                InlineTabItem(
                    label = stringResource(R.string.xk_filter_has_seats),
                    selected = onlyHasSeats,
                    role = Role.Checkbox,
                    onClick = onToggleHasSeats,
                )
            }
            item(key = "no-conflict") {
                InlineTabItem(
                    label = stringResource(R.string.xk_filter_no_conflict),
                    selected = onlyNoConflict,
                    role = Role.Checkbox,
                    onClick = onToggleNoConflict,
                )
            }
            item(key = "general-humanities") {
                InlineTabItem(
                    label = stringResource(R.string.xk_filter_humanities),
                    selected = selectedGeneralType == JxfwGeneralCourseType.HUMANITIES,
                    role = Role.Checkbox,
                    onClick = { onToggleGeneralType(JxfwGeneralCourseType.HUMANITIES) },
                )
            }
            item(key = "general-natural") {
                InlineTabItem(
                    label = stringResource(R.string.xk_filter_natural_science),
                    selected = selectedGeneralType == JxfwGeneralCourseType.NATURAL_SCIENCE,
                    role = Role.Checkbox,
                    onClick = { onToggleGeneralType(JxfwGeneralCourseType.NATURAL_SCIENCE) },
                )
            }
        }
    }
}

private enum class XkBodyStage {
    NOT_LOGGED_IN,
    LOADING,
    CONTENT,
}

@Composable
private fun XkCourseCard(
    item: XkCourseItem,
    canDrop: Boolean,
    busy: Boolean,
    actionsDisabled: Boolean,
    wishlistPriority: Int? = null,
    existingTiers: List<Int> = emptyList(),
    nextNewTier: Int = 1,
    shape: Shape = MaterialTheme.shapes.large,
    modifier: Modifier = Modifier,
    onClick: (XkCourseItem) -> Unit,
    onDropClick: (XkCourseItem) -> Unit,
    onSelectWishlistTier: ((XkCourseItem, Int) -> Unit)? = null,
) {
    LocalRecompositionCounter.current?.invoke("XkCourseCard:${item.kcrwdm}")
    val scheme = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val parsed = remember(item.name, item.projectSuffix) { item.parsedTitle }
    MintCard(modifier = modifier, shape = shape, onClick = { onClick(item) }) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    parsed.shortTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                val seatTag =
                    if (item.capacity != null && item.enrolledCount != null) {
                        val rem = item.remainingSeats ?: 0
                        if (item.isFull) {
                            stringResource(R.string.xk_seats_full, item.enrolledCount!!, item.capacity!!)
                        } else {
                            stringResource(R.string.xk_seats_remaining, rem, item.capacity!!)
                        }
                    } else {
                        null
                    }
                if (seatTag != null) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier =
                            Modifier
                                .clip(CircleShape)
                                .background(if (item.isFull) scheme.surfaceContainerHighest else scheme.secondaryContainer)
                                .padding(horizontal = 10.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = seatTag,
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = if (item.isFull) scheme.onSurfaceVariant else scheme.onSecondaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            val metaParts =
                listOfNotNull(
                    parsed.parentCourse.takeIf { it.isNotBlank() },
                    item.teacher.takeIf { it.isNotBlank() },
                    item.credit?.let { stringResource(R.string.xk_credit_value, formatNumber(it)) },
                    item.campusHint.takeIf { it.isNotBlank() && parsed.primaryLocation.isBlank() },
                )
            if (metaParts.isNotEmpty() || item.generalType != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    item.generalType?.let { GeneralCourseTypeTag(it) }
                    if (metaParts.isNotEmpty()) {
                        Text(
                            metaParts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val scheduleText =
                    if (item.scheduleSummary.isEmpty()) {
                        parsed.timeHint.ifBlank { stringResource(R.string.xk_schedule_tba) }
                    } else {
                        formatScheduleSummary(ctx, item.scheduleSummary.first())
                    }
                val bottomParts =
                    listOfNotNull(
                        parsed.primaryLocation.takeIf { it.isNotBlank() },
                        scheduleText.takeIf { it.isNotBlank() },
                    )
                Text(
                    bottomParts.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                if (item.enrolled) {
                    Spacer(Modifier.width(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Tag(
                            text = stringResource(R.string.xk_action_enrolled_tag),
                            bg = scheme.primaryContainer,
                            fg = scheme.onPrimaryContainer,
                        )
                        XkCompactPillButton(
                            text = stringResource(if (canDrop) R.string.xk_action_drop else R.string.xk_cannot_drop),
                            onClick = { onDropClick(item) },
                            enabled = canDrop && !actionsDisabled,
                            busy = busy,
                            containerColor = scheme.errorContainer,
                            contentColor = scheme.error,
                        )
                    }
                } else {
                    Spacer(Modifier.width(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (item.hasConflict) {
                            Row(
                                modifier =
                                    Modifier
                                        .clip(CircleShape)
                                        .background(MintTheme.colors.conflictBg)
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.Warning,
                                    contentDescription = null,
                                    tint = MintTheme.colors.removed,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = stringResource(R.string.xk_conflict_badge, item.conflicts.size),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = MintTheme.colors.removed,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                )
                            }
                        }
                        if (onSelectWishlistTier != null) {
                            val res = LocalResources.current
                            val inWishlist = wishlistPriority != null
                            val tierOptions =
                                remember(existingTiers, nextNewTier, inWishlist, scheme, res) {
                                    buildList {
                                        val tiersToShow = existingTiers.ifEmpty { listOf(1) }
                                        tiersToShow.forEach { tier ->
                                            add(
                                                HoldDragOption(
                                                    value = tier,
                                                    label = res.getString(R.string.xk_wishlist_tier_badge, tier),
                                                    dotColor =
                                                        if (tier == 1) {
                                                            scheme.primary
                                                        } else {
                                                            scheme.secondary
                                                        },
                                                ),
                                            )
                                        }
                                        if (existingTiers.isNotEmpty()) {
                                            add(
                                                HoldDragOption(
                                                    value = nextNewTier,
                                                    label = "+ ${res.getString(R.string.xk_wishlist_new_tier)} ($nextNewTier)",
                                                    dotColor = scheme.tertiary,
                                                ),
                                            )
                                        }
                                        if (inWishlist) {
                                            add(
                                                HoldDragOption(
                                                    value = -1,
                                                    label = res.getString(R.string.xk_wishlist_remove),
                                                    dotColor = scheme.error,
                                                ),
                                            )
                                        }
                                    }
                                }
                            HoldDragMenu(
                                options = tierOptions,
                                selected = wishlistPriority,
                                onSelect = { tier -> onSelectWishlistTier(item, tier) },
                            ) { expanded ->
                                val bg =
                                    when {
                                        expanded -> scheme.primary
                                        inWishlist -> scheme.primaryContainer
                                        else -> scheme.surfaceContainerHigh
                                    }
                                val fg =
                                    when {
                                        expanded -> scheme.onPrimary
                                        inWishlist -> scheme.onPrimaryContainer
                                        else -> scheme.onSurfaceVariant
                                    }
                                Box(
                                    modifier =
                                        Modifier
                                            .size(48.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier =
                                            Modifier
                                                .size(32.dp)
                                                .clip(CircleShape)
                                                .background(bg),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = if (inWishlist) Icons.Rounded.Check else Icons.Rounded.Add,
                                            contentDescription = stringResource(R.string.xk_wishlist_add),
                                            tint = fg,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun XkCourseDetailSheet(
    item: XkCourseItem,
    occupiedSlots: List<XkOccupiedSlot>,
    canDrop: Boolean,
    windowOpen: Boolean,
    busy: Boolean,
    wishlistPriority: Int? = null,
    existingTiers: List<Int> = emptyList(),
    nextNewTier: Int = 1,
    onDismiss: () -> Unit,
    onLoadDetail: suspend (XkCourseItem) -> Result<XkCourseDetail>,
    onOpenJxfw: (() -> Unit)? = null,
    onStartCaptcha: (() -> Unit)? = null,
    onPortalSelfCheck: (() -> Unit)? = null,
    onAddToWishlist: (Int) -> Unit = {},
    onRemoveFromWishlist: () -> Unit = {},
    onEnrollClick: () -> Unit,
    onDropClick: () -> Unit,
) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    var loading by remember(item.kcrwdm) { mutableStateOf(true) }
    var detail by remember(item.kcrwdm) { mutableStateOf<XkCourseDetail?>(null) }
    var detailError by remember(item.kcrwdm) { mutableStateOf<Throwable?>(null) }
    var retryTick by remember(item.kcrwdm) { mutableIntStateOf(0) }

    LaunchedEffect(item.kcrwdm, retryTick) {
        loading = true
        detailError = null
        onLoadDetail(item)
            .onSuccess { loaded ->
                detail = loaded
                detailError = null
            }.onFailure { err ->
                detailError = err
            }
        loading = false
    }

    val preview =
        remember(occupiedSlots, item, detail?.calendar) {
            JxfwXkParse.buildSchedulePreview(
                occupiedSlots = occupiedSlots,
                candidate = item,
                calendarOverride = detail?.calendar.orEmpty(),
            )
        }

    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val parsed = remember(item.name, item.projectSuffix) { item.parsedTitle }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    parsed.shortTitle,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                val subtitle =
                    listOfNotNull(
                        parsed.parentCourse.takeIf { it.isNotBlank() },
                        detail?.extra?.englishName?.takeIf { it.isNotBlank() },
                    ).joinToString(" · ")
                if (subtitle.isNotBlank()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item.generalType?.let { GeneralCourseTypeTag(it) }
                item.credit?.let {
                    Tag(
                        text = stringResource(R.string.xk_credit_value, formatNumber(it)),
                        bg = scheme.primaryContainer,
                        fg = scheme.onPrimaryContainer,
                    )
                }
                if (item.capacity != null && item.enrolledCount != null) {
                    val rem = item.remainingSeats ?: 0
                    val seatLabel =
                        if (item.isFull) {
                            stringResource(R.string.xk_seats_full, item.enrolledCount!!, item.capacity!!)
                        } else {
                            stringResource(R.string.xk_seats_remaining, rem, item.capacity!!)
                        }
                    Tag(
                        text = seatLabel,
                        bg = if (item.isFull) scheme.surfaceContainerHighest else scheme.secondaryContainer,
                        fg = if (item.isFull) scheme.onSurfaceVariant else scheme.onSecondaryContainer,
                    )
                }
                if (item.enrolled) {
                    Tag(
                        text = stringResource(R.string.xk_action_enrolled_tag),
                        bg = scheme.primaryContainer,
                        fg = scheme.onPrimaryContainer,
                    )
                }
            }

            val code = detail?.extra?.courseCode?.takeIf { it.isNotBlank() } ?: item.kcdm
            val hours = detail?.extra?.plannedHours.orEmpty()
            val rawClassGroup = detail?.extra?.classGroup?.takeIf { it.isNotBlank() } ?: item.classGroup
            val classGroup = remember(rawClassGroup) { JxfwXkParse.cleanClassGroup(rawClassGroup) }
            val platform = detail?.extra?.platformName?.takeIf { it.isNotBlank() } ?: item.category
            val studyMode = detail?.extra?.studyMode.orEmpty()
            val gradingMode = detail?.extra?.gradingMode.orEmpty()
            val detailSummaries =
                remember(item.scheduleSummary, detail?.calendar) {
                    val cal = detail?.calendar.orEmpty()
                    if (cal.isNotEmpty()) JxfwXkParse.summarizeSchedule(cal) else item.scheduleSummary
                }
            val timeSummary =
                if (detailSummaries.isNotEmpty()) {
                    formatScheduleSummary(ctx, detailSummaries.first())
                } else {
                    parsed.timeHint
                }
            val metaRows =
                listOfNotNull(
                    timeSummary.takeIf { it.isNotBlank() }?.let { stringResource(R.string.xk_detail_label_time) to it },
                    parsed.location.takeIf { it.isNotBlank() }?.let { stringResource(R.string.xk_detail_label_location) to it },
                    parsed.firstMeetingLocation
                        .takeIf { it.isNotBlank() && it != parsed.location }
                        ?.let { stringResource(R.string.xk_detail_label_first_meeting) to it },
                    item.teacher.takeIf { it.isNotBlank() }?.let { stringResource(R.string.xk_detail_label_teacher) to it },
                    classGroup.takeIf { it.isNotBlank() }?.let { stringResource(R.string.xk_detail_label_class_group) to it },
                    code.takeIf { it.isNotBlank() }?.let { stringResource(R.string.xk_detail_label_code) to it },
                    hours.takeIf { it.isNotBlank() }?.let { stringResource(R.string.xk_detail_label_hours) to it },
                    platform.takeIf { it.isNotBlank() }?.let { stringResource(R.string.xk_detail_label_platform) to it },
                    item.subCategory.takeIf { it.isNotBlank() }?.let { stringResource(R.string.xk_detail_label_sub_category) to it },
                    studyMode.takeIf { it.isNotBlank() }?.let { stringResource(R.string.xk_detail_label_study_mode) to it },
                    gradingMode.takeIf { it.isNotBlank() }?.let { stringResource(R.string.xk_detail_label_grading_mode) to it },
                )
            if (metaRows.isNotEmpty()) {
                ExpressiveGroup {
                    metaRows.forEach { (label, value) ->
                        item {
                            Box(Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) {
                                XkDetailMetaRow(label = label, value = value)
                            }
                        }
                    }
                }
            }

            if (preview.candidateBlocks.isNotEmpty()) {
                XkTimetablePreview(preview = preview)
            }

            val previewSlotConflicts =
                remember(preview.conflictCells) {
                    preview.conflictCells.values
                        .flatten()
                        .distinct()
                }
            val displaySlotConflicts = previewSlotConflicts.ifEmpty { item.slotConflicts }
            if (!item.enrolled && (displaySlotConflicts.isNotEmpty() || item.conflicts.isNotEmpty())) {
                ConflictCard(title = stringResource(R.string.xk_detail_conflicts_section)) {
                    if (displaySlotConflicts.isNotEmpty()) {
                        displaySlotConflicts.forEach { slotConflict ->
                            Text(
                                formatSlotConflictLine(ctx, slotConflict),
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurface,
                            )
                        }
                    } else {
                        item.conflicts.forEach { conflict ->
                            Text(
                                formatConflictLine(ctx, conflict),
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurface,
                            )
                        }
                    }
                }
            }

            val summaries =
                remember(item.scheduleSummary, detail?.calendar) {
                    val cal = detail?.calendar.orEmpty()
                    if (cal.isNotEmpty()) JxfwXkParse.summarizeSchedule(cal) else item.scheduleSummary
                }
            if (summaries.isNotEmpty() || detailError == null) {
                SectionLabel(stringResource(R.string.xk_detail_schedule_section))
                if (summaries.isEmpty()) {
                    Text(
                        stringResource(R.string.xk_schedule_tba),
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        summaries.forEach { summary ->
                            Text(
                                formatScheduleSummary(ctx, summary),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }

            val currentDetailError = detailError
            val detailStage =
                when {
                    loading -> XkDetailBodyStage.Loading
                    currentDetailError != null -> XkDetailBodyStage.Error(currentDetailError)
                    else -> XkDetailBodyStage.Syllabus
                }
            MintContentSwap(
                targetState = detailStage,
                modifier = Modifier.fillMaxWidth(),
                animateSize = true,
                label = "xk-detail-body",
                contentKey = { it::class },
            ) { stage ->
                when (stage) {
                    XkDetailBodyStage.Loading -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MintProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text(
                                stringResource(R.string.xk_detail_loading),
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }

                    is XkDetailBodyStage.Error -> {
                        val err = stage.error
                        JxfwErrorBanner(
                            kind = (err as? JxfwException)?.kind,
                            raw = err.message, // ui-lint-ok: 交由 JxfwErrorBanner 经 ErrorMessageMapper 映射并用于诊断复制
                            source = "CourseSelectionDetail",
                            onRetry = { retryTick += 1 },
                            retryEnabled = !loading,
                            onOpenJxfw = onOpenJxfw,
                            reloginLabel = stringResource(R.string.xk_relogin_jxfw),
                            onStartCaptcha = onStartCaptcha,
                            onPortalSelfCheck = onPortalSelfCheck,
                        )
                    }

                    XkDetailBodyStage.Syllabus -> {
                        val zh = remember(detail?.zhSyllabus) { cleanSyllabusText(detail?.zhSyllabus) }
                        val en = remember(detail?.enSyllabus) { cleanSyllabusText(detail?.enSyllabus) }
                        if (zh.isNotBlank() || en.isNotBlank()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (zh.isNotBlank()) {
                                    SectionLabel(stringResource(R.string.xk_detail_syllabus_zh))
                                    Text(zh, style = MaterialTheme.typography.bodyMedium)
                                }
                                if (en.isNotBlank()) {
                                    SectionLabel(stringResource(R.string.xk_detail_syllabus_en))
                                    Text(en, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                                }
                            }
                        } else {
                            Spacer(Modifier.fillMaxWidth())
                        }
                    }
                }
            }

            if (!item.enrolled) {
                SectionLabel(stringResource(R.string.xk_wishlist_detail_section))
                val tiersToShow = existingTiers.ifEmpty { listOf(1) }
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    tiersToShow.forEach { tier ->
                        FlatOptionRow(
                            label = stringResource(R.string.xk_wishlist_tier_badge, tier),
                            selected = wishlistPriority == tier,
                            onClick = {
                                if (wishlistPriority == tier) {
                                    onRemoveFromWishlist()
                                } else {
                                    onAddToWishlist(tier)
                                }
                            },
                        )
                    }
                }
                if (existingTiers.isNotEmpty() || wishlistPriority != null) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (existingTiers.isNotEmpty()) {
                            FilledTonalButton(
                                onClick = { onAddToWishlist(nextNewTier) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("+ ${stringResource(R.string.xk_wishlist_new_tier)}")
                            }
                        }
                        if (wishlistPriority != null) {
                            TextButton(
                                onClick = onRemoveFromWishlist,
                                modifier = Modifier.heightIn(min = 48.dp),
                                colors = ButtonDefaults.textButtonColors(contentColor = scheme.error),
                            ) {
                                Text(stringResource(R.string.xk_wishlist_remove))
                            }
                        }
                    }
                }
            }

            if (windowOpen) {
                Spacer(Modifier.height(4.dp))
                if (item.enrolled) {
                    FilledTonalButton(
                        onClick = onDropClick,
                        enabled = canDrop && !busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        colors =
                            ButtonDefaults.filledTonalButtonColors(
                                containerColor = scheme.errorContainer,
                                contentColor = scheme.error,
                            ),
                    ) {
                        Text(stringResource(if (canDrop) R.string.xk_action_drop else R.string.xk_cannot_drop))
                    }
                } else {
                    Button(
                        onClick = onEnrollClick,
                        enabled = !item.isFull && !busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.xk_action_enroll))
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun XkWishlistTabContent(
    wishlist: List<XkWishlistItem>,
    maxCourses: Int?,
    enrolledCount: Int,
    windowOpen: Boolean,
    enrolledIds: Set<String>,
    busyId: String?,
    actionsDisabled: Boolean,
    onSetPriority: (String, Int) -> Unit,
    onMoveItem: (String, Int) -> Unit,
    onRemoveItem: (XkWishlistItem) -> Unit,
    onRequestClear: () -> Unit,
    onEnrollItem: (XkWishlistItem) -> Unit,
    onOpenItem: (XkWishlistItem) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val sorted = remember(wishlist) { XkWishlistOps.sort(wishlist) }
    val grouped = remember(sorted) { sorted.groupBy { it.priority }.toSortedMap() }
    val nextNewTier = remember(sorted) { XkWishlistOps.nextNewTier(sorted) }

    // 拖拽排序状态：支持跨志愿拖动、同志愿内排序与拖到底部新建志愿
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var dragPointerRootY by remember { mutableFloatStateOf(0f) }
    var hoveredTier by remember { mutableStateOf<Int?>(null) }
    var hoverNewTier by remember { mutableStateOf(false) }
    val tierHeaderBounds = remember { mutableStateMapOf<Int, Rect>() }
    val itemBounds = remember { mutableStateMapOf<String, Pair<Int, Rect>>() }
    var newTierDropBounds by remember { mutableStateOf<Rect?>(null) }

    fun finishDrag() {
        val id = draggingId
        val entry = sorted.find { it.kcrwdm == id }
        val y = dragPointerRootY
        if (id != null && entry != null) {
            val newZone = newTierDropBounds
            when {
                newZone != null && y >= newZone.top && y <= newZone.bottom -> {
                    onSetPriority(id, nextNewTier)
                }

                else -> {
                    val headerHit =
                        tierHeaderBounds.entries.firstOrNull { (_, rect) -> y >= rect.top && y <= rect.bottom }?.key
                    val itemHit =
                        itemBounds.entries.firstOrNull { (otherId, pair) ->
                            otherId != id && y >= pair.second.top && y <= pair.second.bottom
                        }
                    when {
                        itemHit != null && itemHit.value.first != entry.priority -> {
                            onSetPriority(id, itemHit.value.first)
                        }

                        itemHit != null -> {
                            val sameTier = grouped[entry.priority].orEmpty()
                            val fromIdx = sameTier.indexOfFirst { it.kcrwdm == id }
                            val toIdx = sameTier.indexOfFirst { it.kcrwdm == itemHit.key }
                            if (fromIdx >= 0 && toIdx >= 0 && fromIdx != toIdx) {
                                val step = if (toIdx > fromIdx) 1 else -1
                                repeat(kotlin.math.abs(toIdx - fromIdx)) {
                                    onMoveItem(id, step)
                                }
                            }
                        }

                        headerHit != null && headerHit != entry.priority -> {
                            onSetPriority(id, headerHit)
                        }
                    }
                }
            }
        }
        draggingId = null
        dragOffsetY = 0f
        hoveredTier = null
        hoverNewTier = false
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (maxCourses != null && maxCourses > 0) {
            val limitReached = enrolledCount >= maxCourses
            Text(
                text = stringResource(R.string.xk_quota_summary, enrolledCount, maxCourses),
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = if (limitReached) scheme.error else scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        if (sorted.isEmpty()) {
            EmptyState(
                title = stringResource(R.string.xk_wishlist_empty_title),
                hint = stringResource(R.string.xk_wishlist_empty_hint),
                icon = Icons.Rounded.Checklist,
                modifier = Modifier.padding(top = 12.dp),
            )
        } else {
            if (sorted.size > 1) {
                Text(
                    stringResource(R.string.xk_wishlist_drag_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            grouped.forEach { (priority, tierItems) ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val headerHighlighted = draggingId != null && hoveredTier == priority
                    val headerBg by animateColorAsState(
                        targetValue = if (headerHighlighted) scheme.primaryContainer.copy(alpha = 0.5f) else Color.Transparent,
                        animationSpec = MintTheme.fastEffects(),
                        label = "xk-wishlist-tier-bg",
                    )
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(headerBg)
                                .onGloballyPositioned { coords ->
                                    val pos = coords.positionInRoot()
                                    tierHeaderBounds[priority] =
                                        Rect(pos.x, pos.y, pos.x + coords.size.width, pos.y + coords.size.height)
                                }.padding(horizontal = 4.dp, vertical = 2.dp),
                    ) {
                        SectionLabel(
                            stringResource(R.string.xk_wishlist_tier_section, priority, tierItems.size),
                        )
                    }
                    tierItems.forEachIndexed { idx, entry ->
                        key("wish-${entry.kcrwdm}") {
                            val isDragging = draggingId == entry.kcrwdm
                            XkWishlistItemCard(
                                item = entry,
                                windowOpen = windowOpen,
                                enrolled = entry.kcrwdm in enrolledIds,
                                busy = busyId == entry.kcrwdm,
                                actionsDisabled = actionsDisabled,
                                isDragging = isDragging,
                                dragOffsetY = if (isDragging) dragOffsetY else 0f,
                                shape = expressiveItemShape(idx, tierItems.size),
                                modifier =
                                    Modifier
                                        .zIndex(if (isDragging) 10f else 0f)
                                        .onGloballyPositioned { coords ->
                                            val pos = coords.positionInRoot()
                                            itemBounds[entry.kcrwdm] =
                                                priority to Rect(pos.x, pos.y, pos.x + coords.size.width, pos.y + coords.size.height)
                                        }.pointerInput(entry.kcrwdm, sorted) {
                                            detectDragGesturesAfterLongPress(
                                                onDragStart = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    draggingId = entry.kcrwdm
                                                    dragOffsetY = 0f
                                                    val ownRect = itemBounds[entry.kcrwdm]?.second
                                                    dragPointerRootY = ownRect?.center?.y ?: 0f
                                                },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    dragOffsetY += dragAmount.y
                                                    dragPointerRootY += dragAmount.y
                                                    val y = dragPointerRootY
                                                    val newZone = newTierDropBounds
                                                    hoverNewTier = newZone != null && y >= newZone.top && y <= newZone.bottom
                                                    hoveredTier =
                                                        if (hoverNewTier) {
                                                            null
                                                        } else {
                                                            tierHeaderBounds.entries
                                                                .firstOrNull { (_, r) -> y >= r.top && y <= r.bottom }
                                                                ?.key
                                                                ?: itemBounds.entries
                                                                    .firstOrNull { (_, p) -> y >= p.second.top && y <= p.second.bottom }
                                                                    ?.value
                                                                    ?.first
                                                        }
                                                },
                                                onDragEnd = { finishDrag() },
                                                onDragCancel = { finishDrag() },
                                            )
                                        },
                                onClick = { onOpenItem(entry) },
                                onEnroll = { onEnrollItem(entry) },
                                onRemove = { onRemoveItem(entry) },
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = draggingId != null,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                label = "xk-wishlist-drop-zone",
            ) {
                val dropContainerColor by animateColorAsState(
                    targetValue = if (hoverNewTier) scheme.primaryContainer else scheme.surfaceContainerLow,
                    animationSpec = MintTheme.fastEffects(),
                    label = "xk-wishlist-drop-bg",
                )
                val dropContentColor by animateColorAsState(
                    targetValue = if (hoverNewTier) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                    animationSpec = MintTheme.fastEffects(),
                    label = "xk-wishlist-drop-fg",
                )
                Surface(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .onGloballyPositioned { coords ->
                                val pos = coords.positionInRoot()
                                newTierDropBounds =
                                    Rect(pos.x, pos.y, pos.x + coords.size.width, pos.y + coords.size.height)
                            },
                    shape = RoundedCornerShape(14.dp),
                    color = dropContainerColor,
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 14.dp, horizontal = 16.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.Add,
                            contentDescription = null,
                            tint = dropContentColor,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            stringResource(R.string.xk_wishlist_drop_new_tier),
                            style = MaterialTheme.typography.labelMedium,
                            color = dropContentColor,
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = draggingId == null,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                label = "xk-wishlist-clear-button",
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    TextButton(
                        onClick = onRequestClear,
                        modifier = Modifier.heightIn(min = 48.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = scheme.error),
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.xk_wishlist_clear))
                    }
                }
            }
        }
    }
}

@Composable
private fun XkWishlistItemCard(
    item: XkWishlistItem,
    windowOpen: Boolean,
    enrolled: Boolean,
    busy: Boolean,
    actionsDisabled: Boolean,
    isDragging: Boolean = false,
    dragOffsetY: Float = 0f,
    shape: Shape = MaterialTheme.shapes.large,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onEnroll: () -> Unit,
    onRemove: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val parsed = remember(item.name, item.projectSuffix) { item.parsedTitle }
    Box(
        modifier =
            modifier.graphicsLayer {
                translationY = dragOffsetY
                val s = if (isDragging) 1.02f else 1f
                scaleX = s
                scaleY = s
                shadowElevation = if (isDragging) 12f else 0f
            },
    ) {
        MintCard(shape = shape, onClick = onClick) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        parsed.shortTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val metaParts =
                        listOfNotNull(
                            item.teacher.takeIf { it.isNotBlank() },
                            item.credit?.let { stringResource(R.string.xk_credit_value, formatNumber(it)) },
                            parsed.primaryLocation.takeIf { it.isNotBlank() },
                            item.scheduleSummary.firstOrNull()?.let { formatScheduleSummary(ctx, it) }
                                ?: parsed.timeHint.takeIf { it.isNotBlank() },
                        )
                    if (metaParts.isNotEmpty() || item.generalType != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            item.generalType?.let { GeneralCourseTypeTag(it) }
                            if (metaParts.isNotEmpty()) {
                                Text(
                                    metaParts.joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (enrolled) {
                        Tag(
                            text = stringResource(R.string.xk_action_enrolled_tag),
                            bg = scheme.primaryContainer,
                            fg = scheme.onPrimaryContainer,
                        )
                    } else if (windowOpen) {
                        XkCompactPillButton(
                            text = stringResource(R.string.xk_action_enroll),
                            onClick = onEnroll,
                            enabled = !actionsDisabled,
                            busy = busy,
                            containerColor = scheme.secondaryContainer,
                            contentColor = scheme.onSecondaryContainer,
                        )
                    }
                    IconButton(
                        onClick = onRemove,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.xk_wishlist_remove_cd),
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

private val HTML_TAG_RE = Regex("<[^>]+>")

private fun cleanSyllabusText(raw: String?): String {
    if (raw.isNullOrBlank()) return ""
    val stripped =
        raw
            .replace(HTML_TAG_RE, "")
            .replace("&nbsp;", " ")
            .trim()
    return if (stripped.isBlank() || stripped.equals("null", ignoreCase = true)) "" else stripped
}

@Composable
private fun XkDetailMetaRow(
    label: String,
    value: String,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 12.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurface,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun XkTimetablePreview(preview: app.goke.core.jxfw.XkSchedulePreview) {
    val scheme = MaterialTheme.colorScheme
    val weekdays = stringArrayResource(R.array.weekday_short)
    val candidateDays = remember(preview) { preview.candidateBlocks.map { it.dayOfWeek }.toSet() }
    val conflictDays =
        remember(preview) {
            preview.conflictCells.keys
                .map { it.first }
                .toSet()
        }
    val conflictRuns =
        remember(preview) {
            preview.conflictCells.keys
                .groupBy { it.first }
                .flatMap { (day, cells) ->
                    val sorted = cells.map { it.second }.distinct().sorted()
                    val runs = mutableListOf<Pair<Int, Int>>()
                    var start = -1
                    var prev = -1
                    for (p in sorted) {
                        if (start == -1) {
                            start = p
                            prev = p
                        } else if (p == prev + 1) {
                            prev = p
                        } else {
                            runs += start to prev
                            start = p
                            prev = p
                        }
                    }
                    if (start != -1) runs += start to prev
                    runs.map { Triple(day, it.first, it.second) }
                }
        }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionLabel(stringResource(R.string.xk_preview_section))

        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            XkLegendItem(
                label = stringResource(R.string.xk_preview_legend_existing),
                bg = scheme.surfaceContainerHighest,
                border = null,
            )
            XkLegendItem(
                label = stringResource(R.string.xk_preview_legend_candidate),
                bg = scheme.primaryContainer,
                border = scheme.primary,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    Modifier
                        .size(10.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(MintTheme.colors.conflictBg)
                        // ui-lint-ok: legend swatch
                        .border(1.5.dp, MintTheme.colors.removed, RoundedCornerShape(3.dp)),
                )
                Icon(
                    Icons.Rounded.Warning,
                    contentDescription = null,
                    tint = MintTheme.colors.removed,
                    modifier = Modifier.size(12.dp),
                )
                Text(
                    stringResource(R.string.xk_preview_legend_conflict),
                    style = MaterialTheme.typography.labelSmall,
                    color = MintTheme.colors.removed,
                )
            }
        }

        if (preview.candidateWeeks.isNotEmpty()) {
            val weeksText = JxfwXkParse.formatWeeksRange(preview.candidateWeeks)
            if (weeksText.isNotBlank()) {
                Text(
                    stringResource(R.string.xk_preview_week_scope, weeksText),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = scheme.surfaceContainer,
        ) {
            BoxWithConstraints(
                modifier = Modifier.fillMaxWidth().padding(8.dp),
            ) {
                val fontScale = LocalDensity.current.fontScale.coerceIn(1f, 1.3f)
                val axisW = 24.dp * fontScale
                val colW = ((maxWidth - axisW) / 7f).coerceAtLeast(16.dp)
                val rowH = 22.dp * fontScale
                val groupGap = 6.dp
                val gridLineColor = scheme.outlineVariant.copy(alpha = 0.35f)
                val groupLineColor = scheme.outlineVariant.copy(alpha = 0.7f)

                fun periodTop(period: Int): Dp {
                    val p = (period - 1).coerceAtLeast(0)
                    val gap =
                        when {
                            period > 8 -> groupGap * 2
                            period > 4 -> groupGap
                            else -> 0.dp
                        }
                    return rowH * p + gap
                }

                fun periodBottom(period: Int): Dp = periodTop(period) + rowH

                val totalGridH = periodBottom(preview.maxPeriod)

                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = axisW, bottom = 4.dp),
                    ) {
                        for (day in 1..7) {
                            val hasConflict = day in conflictDays
                            val isCandidate = day in candidateDays
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = weekdays.getOrElse(day - 1) { day.toString() },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (hasConflict || isCandidate) FontWeight.Bold else FontWeight.Normal,
                                    color =
                                        when {
                                            hasConflict -> MintTheme.colors.removed
                                            isCandidate -> scheme.primary
                                            else -> scheme.onSurfaceVariant
                                        },
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(totalGridH)
                                .drawBehind {
                                    val axisPx = axisW.toPx()
                                    for (p in 2..preview.maxPeriod) {
                                        if (p == 5 || p == 9) {
                                            val y = (periodTop(p) - groupGap / 2).toPx()
                                            drawLine(
                                                color = groupLineColor,
                                                start = Offset(axisPx, y),
                                                end = Offset(size.width, y),
                                                strokeWidth = 1.dp.toPx(),
                                            )
                                        } else {
                                            val y = periodTop(p).toPx()
                                            drawLine(
                                                color = gridLineColor,
                                                start = Offset(axisPx, y),
                                                end = Offset(size.width, y),
                                                strokeWidth = 0.5.dp.toPx(),
                                            )
                                        }
                                    }
                                },
                    ) {
                        for (p in 1..preview.maxPeriod) {
                            Box(
                                modifier =
                                    Modifier
                                        .absoluteOffset(x = 0.dp, y = periodTop(p))
                                        .size(width = axisW, height = rowH),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = p.toString(),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontFeatureSettings = "tnum"),
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }

                        preview.occupiedBlocks.forEach { block ->
                            if (block.dayOfWeek in 1..7) {
                                val top = periodTop(block.startPeriod)
                                val bottom = periodBottom(block.endPeriod)
                                val span = (block.endPeriod - block.startPeriod + 1).coerceAtLeast(1)
                                Box(
                                    modifier =
                                        Modifier
                                            .absoluteOffset(
                                                x = axisW + colW * (block.dayOfWeek - 1) + 1.dp,
                                                y = top + 1.dp,
                                            ).size(
                                                width = (colW - 2.dp).coerceAtLeast(1.dp),
                                                height = (bottom - top - 2.dp).coerceAtLeast(1.dp),
                                            ).clip(RoundedCornerShape(6.dp))
                                            .background(scheme.surfaceContainerHighest.copy(alpha = 0.85f))
                                            .padding(horizontal = 2.dp, vertical = 1.dp),
                                    contentAlignment = Alignment.TopStart,
                                ) {
                                    Text(
                                        text = block.title,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 10.sp),
                                        color = scheme.onSurfaceVariant,
                                        maxLines = span.coerceAtMost(2),
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        preview.candidateBlocks.forEach { block ->
                            if (block.dayOfWeek in 1..7) {
                                val top = periodTop(block.startPeriod)
                                val bottom = periodBottom(block.endPeriod)
                                val span = (block.endPeriod - block.startPeriod + 1).coerceAtLeast(1)
                                Box(
                                    modifier =
                                        Modifier
                                            .absoluteOffset(
                                                x = axisW + colW * (block.dayOfWeek - 1) + 1.dp,
                                                y = top + 1.dp,
                                            ).size(
                                                width = (colW - 2.dp).coerceAtLeast(1.dp),
                                                height = (bottom - top - 2.dp).coerceAtLeast(1.dp),
                                            ).clip(RoundedCornerShape(6.dp))
                                            .background(scheme.primaryContainer)
                                            // ui-lint-ok: selection ring
                                            .border(1.5.dp, scheme.primary, RoundedCornerShape(6.dp))
                                            .padding(horizontal = 2.dp, vertical = 1.dp),
                                    contentAlignment = Alignment.TopStart,
                                ) {
                                    Text(
                                        text = block.title,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 10.sp),
                                        fontWeight = FontWeight.SemiBold,
                                        color = scheme.onPrimaryContainer,
                                        maxLines = span.coerceAtMost(2),
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        conflictRuns.forEach { (day, startP, endP) ->
                            if (day in 1..7) {
                                val top = periodTop(startP)
                                val bottom = periodBottom(endP)
                                Box(
                                    modifier =
                                        Modifier
                                            .absoluteOffset(
                                                x = axisW + colW * (day - 1) + 1.dp,
                                                y = top + 1.dp,
                                            ).size(
                                                width = (colW - 2.dp).coerceAtLeast(1.dp),
                                                height = (bottom - top - 2.dp).coerceAtLeast(1.dp),
                                            ).clip(RoundedCornerShape(6.dp))
                                            .background(MintTheme.colors.conflictBg)
                                            // ui-lint-ok: conflict highlight ring
                                            .border(2.dp, MintTheme.colors.removed, RoundedCornerShape(6.dp))
                                            .padding(horizontal = 2.dp, vertical = 1.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Icon(
                                            Icons.Rounded.Warning,
                                            contentDescription = null,
                                            tint = MintTheme.colors.removed,
                                            modifier = Modifier.size(11.dp),
                                        )
                                        Text(
                                            text = stringResource(R.string.xk_preview_conflict_tag),
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 10.sp),
                                            fontWeight = FontWeight.Bold,
                                            color = MintTheme.colors.removed,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun XkLegendItem(
    label: String,
    bg: Color,
    border: Color?,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val baseMod =
            Modifier
                .size(10.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(bg)
        // ui-lint-ok: legend swatch
        Box(if (border != null) baseMod.border(1.dp, border, RoundedCornerShape(3.dp)) else baseMod)
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun formatSlotConflictLine(
    ctx: Context,
    conflict: XkSlotConflict,
): String {
    val weekday = weekdayLabel(ctx, conflict.dayOfWeek)
    val periods = ctx.getString(R.string.xk_schedule_periods, formatPeriods(conflict.periods))
    val weeks = JxfwXkParse.formatWeeksRange(conflict.weeks)
    val source =
        ctx.getString(
            when (conflict.source) {
                XkConflictSource.JXFW -> R.string.xk_conflict_source_jxfw
                XkConflictSource.LOCAL_TIMETABLE -> R.string.xk_conflict_source_local
            },
        )
    return ctx.getString(R.string.xk_conflict_line, conflict.courseName, weekday, periods, weeks, source)
}

private fun formatScheduleSummary(
    ctx: Context,
    summary: XkScheduleSummary,
): String {
    val parts = mutableListOf<String>()
    val weekday = weekdayLabel(ctx, summary.dayOfWeek)
    val periods = formatPeriods(summary.periods)
    if (weekday.isNotEmpty() || periods.isNotEmpty()) {
        val periodStr = if (periods.isNotEmpty()) ctx.getString(R.string.xk_schedule_periods, periods) else ""
        parts += listOf(weekday, periodStr).filter { it.isNotEmpty() }.joinToString(" ")
    }
    val weeks = JxfwXkParse.formatWeeksRange(summary.weeks)
    if (weeks.isNotEmpty()) parts += weeks
    if (summary.room.isNotBlank()) parts += summary.room
    if (summary.campusHint.isNotBlank() && !summary.room.contains(summary.campusHint)) {
        parts += summary.campusHint
    }
    return parts.joinToString(" · ")
}

private fun formatConflictLine(
    ctx: Context,
    conflict: XkConflict,
): String {
    val weekday = weekdayLabel(ctx, conflict.dayOfWeek)
    val periods = ctx.getString(R.string.xk_schedule_periods, formatPeriods(conflict.periods))
    val weeks = JxfwXkParse.formatWeeksRange(conflict.weeks)
    val source =
        ctx.getString(
            when (conflict.source) {
                XkConflictSource.JXFW -> R.string.xk_conflict_source_jxfw
                XkConflictSource.LOCAL_TIMETABLE -> R.string.xk_conflict_source_local
            },
        )
    return ctx.getString(R.string.xk_conflict_line, conflict.courseName, weekday, periods, weeks, source)
}

private fun weekdayLabel(
    ctx: Context,
    dayOfWeek: Int,
): String =
    when (dayOfWeek) {
        1 -> ctx.getString(R.string.xk_weekday_mon)
        2 -> ctx.getString(R.string.xk_weekday_tue)
        3 -> ctx.getString(R.string.xk_weekday_wed)
        4 -> ctx.getString(R.string.xk_weekday_thu)
        5 -> ctx.getString(R.string.xk_weekday_fri)
        6 -> ctx.getString(R.string.xk_weekday_sat)
        7 -> ctx.getString(R.string.xk_weekday_sun)
        else -> ""
    }

private fun formatPeriods(periods: List<Int>): String {
    val sorted = periods.filter { it > 0 }.distinct().sorted()
    if (sorted.isEmpty()) return ""
    val isContiguous = sorted.zipWithNext().all { (a, b) -> b == a + 1 }
    return if (isContiguous && sorted.size > 1) {
        "${sorted.first()}-${sorted.last()}"
    } else {
        sorted.joinToString(",")
    }
}

private fun formatNumber(value: Double): String {
    val fmt = DecimalFormat("0.##", DecimalFormatSymbols(Locale.ROOT))
    return fmt.format(value)
}

private sealed interface XkDetailBodyStage {
    data object Loading : XkDetailBodyStage

    data class Error(
        val error: Throwable,
    ) : XkDetailBodyStage

    data object Syllabus : XkDetailBodyStage
}

internal fun formatXkFailure(
    ctx: Context,
    kind: XkFailureKind,
    reason: String,
): String =
    when (kind) {
        XkFailureKind.FULL -> {
            ctx.getString(R.string.xk_err_full)
        }

        XkFailureKind.CONFLICT -> {
            ctx.getString(R.string.xk_err_conflict)
        }

        XkFailureKind.CREDIT_LIMIT -> {
            ctx.getString(R.string.xk_err_credit_limit)
        }

        XkFailureKind.OUT_OF_WINDOW -> {
            ctx.getString(R.string.xk_err_out_of_window)
        }

        XkFailureKind.ALREADY_ENROLLED -> {
            ctx.getString(R.string.xk_err_already_enrolled)
        }

        XkFailureKind.NOT_DROPPABLE -> {
            ctx.getString(R.string.xk_err_not_droppable)
        }

        XkFailureKind.OTHER -> {
            if (reason.isNotBlank()) {
                ctx.getString(R.string.xk_err_other, reason)
            } else {
                ctx.getString(R.string.xk_err_other_default)
            }
        }
    }
