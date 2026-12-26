package app.goke.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.data.FaqArticle
import app.goke.data.FaqCatalog
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Route
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintScreen
import app.goke.ui.components.MintSearchBar
import app.goke.ui.components.NavRow
import app.goke.ui.components.QqGroupCardDialog
import app.goke.ui.components.mintClickable
import app.goke.ui.theme.MintTheme

/**
 * 离线帮助与常见问题页：100% 本地内置资源加载（零网络请求），支持分类浏览、关键词筛选、
 * 手风琴展开分步指引，以及一键跳转校园网连通性自检与 QQ 交流群反馈。
 */
@Composable
fun FaqScreen(
    onBack: () -> Unit,
    initialArticleId: String? = null,
    initialCategory: String? = null,
) {
    val ctx = LocalContext.current
    val app = LocalApp.current
    val nav = LocalNav.current
    val bundle = remember(ctx) { FaqCatalog.load(ctx) }
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember(initialCategory) { mutableStateOf(initialCategory) }
    var expandedIds by remember(initialArticleId) {
        mutableStateOf(
            buildSet {
                if (!initialArticleId.isNullOrBlank()) {
                    add(initialArticleId)
                } else {
                    bundle.articles
                        .firstOrNull()
                        ?.id
                        ?.let { add(it) }
                }
            },
        )
    }
    var showQqGroupDialog by remember { mutableStateOf(false) }

    val filteredArticles =
        remember(bundle, selectedCategory, query) {
            FaqCatalog.filter(bundle = bundle, categoryId = selectedCategory, query = query)
        }

    fun openPortalSelfCheck() {
        app.portalChecker.requestAutoCheckOnNextOpen()
        nav.push(Route.Reliability)
    }

    MintScreen(title = stringResource(R.string.faq_title), onBack = onBack) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            MintSearchBar(
                value = query,
                onValueChange = { query = it },
                placeholder = stringResource(R.string.faq_search_placeholder),
            )

            if (bundle.categories.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null },
                        label = { Text(stringResource(R.string.faq_category_all)) },
                    )
                    bundle.categories.forEach { category ->
                        FilterChip(
                            selected = selectedCategory == category.id,
                            onClick = {
                                selectedCategory = if (selectedCategory == category.id) null else category.id
                            },
                            label = { Text(category.title) },
                        )
                    }
                }
            }

            ExpressiveGroup {
                item {
                    NavRow(
                        title = stringResource(R.string.faq_portal_check_shortcut),
                        subtitle = stringResource(R.string.faq_portal_check_shortcut_desc),
                        onClick = ::openPortalSelfCheck,
                    )
                }
            }

            if (filteredArticles.isEmpty()) {
                MintCard {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            stringResource(R.string.faq_empty_title),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            stringResource(R.string.faq_empty_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                ExpressiveGroup(title = stringResource(R.string.portal_offline_faq_section)) {
                    filteredArticles.forEach { article ->
                        item {
                            val expanded = article.id in expandedIds
                            FaqAccordionRow(
                                article = article,
                                expanded = expanded,
                                onToggle = {
                                    expandedIds =
                                        if (expanded) {
                                            expandedIds - article.id
                                        } else {
                                            expandedIds + article.id
                                        }
                                },
                                onOpenPortalCheck =
                                    if (article.showPortalCheckShortcut) {
                                        ::openPortalSelfCheck
                                    } else {
                                        null
                                    },
                            )
                        }
                    }
                }
            }

            ExpressiveGroup {
                item {
                    NavRow(
                        title = stringResource(R.string.faq_fallback_qq_row),
                        onClick = { showQqGroupDialog = true },
                    )
                }
            }
        }
    }

    if (showQqGroupDialog) {
        QqGroupCardDialog(
            groupNumber = QQ_GROUP_NUMBER,
            joinUrl = QQ_GROUP_URL,
            onDismiss = { showQqGroupDialog = false },
        )
    }
}

@Composable
internal fun FaqAccordionRow(
    article: FaqArticle,
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpenPortalCheck: (() -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .mintClickable(pressedScale = 0.99f, role = Role.Button, onClick = onToggle)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = article.title,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector =
                    if (expanded) {
                        Icons.Rounded.KeyboardArrowDown
                    } else {
                        Icons.AutoMirrored.Rounded.KeyboardArrowRight
                    },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
            exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (article.summary.isNotBlank()) {
                    Text(
                        text = article.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                article.steps.forEachIndexed { index, step ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = "${index + 1}.",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = step,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                if (onOpenPortalCheck != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(
                            onClick = onOpenPortalCheck,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.error_banner_portal_check))
                        }
                    }
                }
            }
        }
    }
}
