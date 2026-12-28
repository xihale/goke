package app.goke.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.model.Snapshot
import app.goke.core.search.GlobalSearch
import app.goke.core.search.GlobalSearchCategory
import app.goke.core.search.GlobalSearchEntityKind
import app.goke.core.search.GlobalSearchHit
import app.goke.core.search.GlobalSearchIndex
import app.goke.core.search.GlobalSearchResult
import app.goke.ui.LocalNav
import app.goke.ui.Tab
import app.goke.ui.components.EmptyState
import app.goke.ui.components.InlineTabStrip
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintContentSwap
import app.goke.ui.components.MintSearchBar
import app.goke.ui.components.SectionLabel
import app.goke.ui.components.TonalIconBadge
import app.goke.ui.components.expressiveItemShape
import app.goke.ui.components.mintClickable
import app.goke.ui.icons.Event
import app.goke.ui.icons.Grade
import app.goke.ui.icons.School
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val SEARCH_DEBOUNCE_MS = 120L

private enum class GlobalSearchBodyState {
    HINT,
    EMPTY,
    RESULTS,
    LOADING,
}

/**
 * 全局跨实体搜索抽屉：纯内存检索 [Snapshot.live] 中的课程、考试、日程与待办，
 * 支持分类芯片与 `#清单` / `@标签` / `!高` 语法，点击后直接路由至对应详情/编辑页。
 */
@Composable
fun GlobalSearchSheet(
    snap: Snapshot,
    onDismiss: () -> Unit,
) {
    val nav = LocalNav.current
    val focusManager = LocalFocusManager.current
    val searchFocus = remember { FocusRequester() }
    var query by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf(GlobalSearchCategory.ALL) }
    var submitNonce by remember { mutableIntStateOf(0) }
    var skipDebounce by remember { mutableStateOf(false) }
    var isSearching by remember { mutableStateOf(false) }
    var result by remember {
        mutableStateOf(GlobalSearchResult(query = "", category = GlobalSearchCategory.ALL))
    }

    DisposableEffect(Unit) {
        nav.sheetOpen = true
        onDispose { nav.sheetOpen = false }
    }

    LaunchedEffect(Unit) {
        searchFocus.requestFocus()
    }

    val searchIndex by produceState<GlobalSearchIndex?>(initialValue = null, key1 = snap) {
        value = withContext(Dispatchers.Default) { GlobalSearch.buildIndex(snap) }
    }

    LaunchedEffect(searchIndex, query, selectedCategory, submitNonce) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            result = GlobalSearchResult(query = "", category = selectedCategory)
            isSearching = false
            skipDebounce = false
            return@LaunchedEffect
        }
        val index = searchIndex
        if (index == null) {
            isSearching = true
            return@LaunchedEffect
        }
        val shouldDebounce = !skipDebounce
        skipDebounce = false
        isSearching = true
        if (shouldDebounce) {
            delay(SEARCH_DEBOUNCE_MS)
        }
        val nextResult =
            withContext(Dispatchers.Default) {
                index.search(trimmed, selectedCategory)
            }
        result = nextResult
        isSearching = false
    }

    fun resetSearch() {
        query = ""
        selectedCategory = GlobalSearchCategory.ALL
        result = GlobalSearchResult(query = "", category = GlobalSearchCategory.ALL)
        isSearching = false
        skipDebounce = false
        searchFocus.requestFocus()
    }

    fun activateHit(hit: GlobalSearchHit) {
        focusManager.clearFocus()
        onDismiss()
        when (hit.entityKind) {
            GlobalSearchEntityKind.COURSE -> {
                val targetSemId = hit.semesterId
                if (targetSemId != null && targetSemId != snap.currentSemester?.id) {
                    nav.pendingSemesterId = targetSemId
                }
                nav.pendingCourseId = hit.id
                nav.clearToRoot()
                nav.tab = Tab.TIMETABLE
            }

            GlobalSearchEntityKind.EVENT -> {
                nav.pendingCalendarDate = hit.eventDate
                nav.pendingEventId = hit.id
                nav.clearToRoot()
                nav.tab = Tab.CALENDAR
            }

            GlobalSearchEntityKind.TASK -> {
                nav.openTask(hit.id)
            }
        }
    }

    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.global_search_title),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            MintSearchBar(
                value = query,
                onValueChange = { nextQuery ->
                    query = nextQuery
                    skipDebounce = false
                    if (nextQuery.isBlank()) {
                        result = GlobalSearchResult(query = "", category = selectedCategory)
                        isSearching = false
                    }
                },
                placeholder = stringResource(R.string.global_search_placeholder),
                contentDescription = stringResource(R.string.global_search_title),
                clearContentDescription = stringResource(R.string.global_search_reset),
                onSearch = {
                    focusManager.clearFocus()
                    if (query.isNotBlank()) {
                        skipDebounce = true
                        submitNonce++
                    }
                },
                focusRequester = searchFocus,
                inputTestTag = "global-search-input",
                clearTestTag = "global-search-clear",
            )

            val categories =
                listOf(
                    GlobalSearchCategory.ALL to stringResource(R.string.global_search_cat_all),
                    GlobalSearchCategory.COURSES to stringResource(R.string.global_search_cat_courses),
                    GlobalSearchCategory.TODOS to stringResource(R.string.global_search_cat_todos),
                    GlobalSearchCategory.EVENTS to stringResource(R.string.global_search_cat_events),
                    GlobalSearchCategory.EXAMS to stringResource(R.string.global_search_cat_exams),
                )
            InlineTabStrip(
                options = categories,
                selected = selectedCategory,
                onSelect = { nextCategory ->
                    if (nextCategory != selectedCategory) {
                        skipDebounce = true
                        selectedCategory = nextCategory
                    }
                },
                contentPadding = PaddingValues(horizontal = 0.dp),
            )

            val resultMatchesActiveInput =
                searchIndex != null &&
                    !isSearching &&
                    result.query == query.trim() &&
                    result.category == selectedCategory

            val bodyState =
                when {
                    query.isBlank() -> GlobalSearchBodyState.HINT
                    result.isEmpty && resultMatchesActiveInput -> GlobalSearchBodyState.EMPTY
                    !result.isEmpty -> GlobalSearchBodyState.RESULTS
                    else -> GlobalSearchBodyState.LOADING
                }

            MintContentSwap(
                targetState = bodyState,
                modifier = Modifier.fillMaxWidth(),
                animateSize = true,
                label = "global-search-body",
            ) { state ->
                when (state) {
                    GlobalSearchBodyState.HINT -> {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.global_search_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    GlobalSearchBodyState.EMPTY -> {
                        EmptyState(
                            title = stringResource(R.string.global_search_empty),
                            hint = null,
                            actionLabel = stringResource(R.string.global_search_reset),
                            onAction = ::resetSearch,
                        )
                    }

                    GlobalSearchBodyState.RESULTS -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).testTag("global-search-results"),
                            contentPadding = PaddingValues(bottom = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            val sections =
                                listOf(
                                    Triple(GlobalSearchCategory.COURSES, R.string.global_search_cat_courses, result.courses),
                                    Triple(GlobalSearchCategory.EXAMS, R.string.global_search_cat_exams, result.exams),
                                    Triple(GlobalSearchCategory.EVENTS, R.string.global_search_cat_events, result.events),
                                    Triple(GlobalSearchCategory.TODOS, R.string.global_search_cat_todos, result.todos),
                                ).filter { it.third.isNotEmpty() }

                            for ((sectionCat, titleRes, hits) in sections) {
                                item(key = "sec-${sectionCat.name}") {
                                    SectionLabel(
                                        text =
                                            stringResource(
                                                R.string.global_search_section_count,
                                                stringResource(titleRes),
                                                hits.size,
                                            ),
                                        modifier =
                                            Modifier
                                                .animateItem(
                                                    fadeInSpec = MintTheme.effects(),
                                                    placementSpec = MintTheme.spec(),
                                                    fadeOutSpec = MintTheme.fastEffects(),
                                                ).padding(top = 8.dp),
                                    )
                                }
                                itemsIndexed(
                                    items = hits,
                                    key = { _, hit -> "${hit.category.name}-${hit.entityKind.name}-${hit.id}" },
                                ) { idx, hit ->
                                    GlobalSearchHitRow(
                                        hit = hit,
                                        categoryLabel = stringResource(titleRes),
                                        shape = expressiveItemShape(idx, hits.size),
                                        onClick = { activateHit(hit) },
                                        modifier =
                                            Modifier.animateItem(
                                                fadeInSpec = MintTheme.effects(),
                                                placementSpec = MintTheme.spec(),
                                                fadeOutSpec = MintTheme.fastEffects(),
                                            ),
                                    )
                                }
                            }
                        }
                    }

                    GlobalSearchBodyState.LOADING -> {
                        Box(modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp))
                    }
                }
            }

            AnimatedVisibility(
                visible = query.isNotBlank() || selectedCategory != GlobalSearchCategory.ALL,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = ::resetSearch) {
                        Text(stringResource(R.string.global_search_reset))
                    }
                }
            }
        }
    }
}

@Composable
private fun GlobalSearchHitRow(
    hit: GlobalSearchHit,
    categoryLabel: String,
    shape: androidx.compose.ui.graphics.Shape,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val icon: ImageVector =
        when (hit.category) {
            GlobalSearchCategory.COURSES -> Icons.Rounded.School
            GlobalSearchCategory.EXAMS -> Icons.Rounded.Grade
            GlobalSearchCategory.EVENTS -> Icons.Rounded.Event
            GlobalSearchCategory.TODOS, GlobalSearchCategory.ALL -> Icons.Rounded.CheckCircle
        }
    val accent =
        when (hit.category) {
            GlobalSearchCategory.COURSES -> MintTheme.colors.resolveBg(hit.course?.colorIndex ?: 0, hit.course?.customColor)
            GlobalSearchCategory.EXAMS -> scheme.errorContainer
            GlobalSearchCategory.EVENTS -> scheme.tertiaryContainer
            GlobalSearchCategory.TODOS, GlobalSearchCategory.ALL -> scheme.secondaryContainer
        }
    val iconTint =
        when (hit.category) {
            GlobalSearchCategory.COURSES -> MintTheme.colors.resolveFg(hit.course?.colorIndex ?: 0, hit.course?.customColor)
            GlobalSearchCategory.EXAMS -> scheme.onErrorContainer
            GlobalSearchCategory.EVENTS -> scheme.onTertiaryContainer
            GlobalSearchCategory.TODOS, GlobalSearchCategory.ALL -> scheme.onSecondaryContainer
        }
    val a11yDesc =
        if (hit.subtitle.isNotEmpty()) {
            stringResource(R.string.global_search_result_a11y_sub, categoryLabel, hit.title, hit.subtitle)
        } else {
            stringResource(R.string.global_search_result_a11y, categoryLabel, hit.title)
        }

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clip(shape)
                .background(scheme.surfaceContainerLow)
                .semantics { contentDescription = a11yDesc }
                .mintClickable(pressedScale = 0.98f, role = Role.Button, onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TonalIconBadge(
            icon = icon,
            containerColor = accent,
            contentColor = iconTint,
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = hit.title,
                style = MaterialTheme.typography.bodyLarge,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (hit.subtitle.isNotEmpty()) {
                Text(
                    text = hit.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
