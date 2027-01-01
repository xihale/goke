package app.goke.ui.screens

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.AlarmManagerCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.data.FaqCatalog
import app.goke.data.PortalCheckSnapshot
import app.goke.data.PortalDiagnosticsFormatter
import app.goke.data.PortalProbeResult
import app.goke.data.PortalProbeStatus
import app.goke.notify.Notifications
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Route
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.ExpressiveHeroCard
import app.goke.ui.components.MintContentSwap
import app.goke.ui.components.MintProgressIndicator
import app.goke.ui.components.MintScreen
import app.goke.ui.components.MintSearchBar
import app.goke.ui.components.NavRow
import app.goke.ui.components.QqGroupCardDialog
import app.goke.ui.components.copyPlainText
import app.goke.ui.components.mintClickable
import app.goke.ui.components.rememberCalendarPermissionRequester
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.provider.Settings as AndroidSettings

private data class ReliabilityState(
    val notifOn: Boolean = true,
    val channelOn: Boolean = true,
    val exactOn: Boolean = true,
    val batteryOn: Boolean = true,
    val parcelListenerOn: Boolean = false,
    val parcelChannelOn: Boolean = true,
    val dndOn: Boolean = false,
    val calendarPermOn: Boolean = false,
)

/**
 * 权限与自检页：
 * 1. 校园网与教务连通性自检（用户点击或刷新触发，探测 authserver / jxfw 的 DNS 与 HTTPS 可达性，
 *    支持一键跳转对应离线 VPN/故障指引与复制脱敏诊断摘要）；
 * 2. 离线常见问题快速检索与展开；
 * 3. 提醒可靠性系统权限自检与厂商指引。
 */
@Composable
fun ReliabilityScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val app = LocalApp.current
    val actions = LocalActions.current
    val nav = LocalNav.current
    var state by remember { mutableStateOf(ReliabilityState()) }
    val portalSnapshot by app.portalChecker.snapshot.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val faqBundle = remember(ctx) { FaqCatalog.load(ctx) }
    var faqQuery by remember { mutableStateOf("") }
    var expandedFaqIds by remember {
        mutableStateOf(setOf(FaqCatalog.ARTICLE_VPN_GUIDE))
    }
    var copiedSummary by remember { mutableStateOf(false) }
    var showQqGroupDialog by remember { mutableStateOf(false) }

    fun refreshPermissions() {
        scope.launch {
            val s =
                withContext(Dispatchers.IO) {
                    val notif = NotificationManagerCompat.from(ctx).areNotificationsEnabled()
                    Notifications.ensureChannels(ctx, force = true)
                    val nm = ctx.getSystemService(NotificationManager::class.java)
                    val channel =
                        nm?.getNotificationChannel(Notifications.CHANNEL_REMINDER)?.let {
                            it.importance != NotificationManager.IMPORTANCE_NONE && it.importance >= NotificationManager.IMPORTANCE_DEFAULT
                        } ?: false
                    val exact =
                        ctx.getSystemService(AlarmManager::class.java)?.let { AlarmManagerCompat.canScheduleExactAlarms(it) } ?: false
                    val battery =
                        ctx.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(ctx.packageName) == true
                    val parcelListener = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)
                    val parcelChannel =
                        nm?.getNotificationChannel(Notifications.CHANNEL_PARCEL)?.importance != NotificationManager.IMPORTANCE_NONE
                    val dnd = nm?.isNotificationPolicyAccessGranted == true
                    val calendar = app.calendarSync.hasPermissions()
                    ReliabilityState(notif, channel, exact, battery, parcelListener, parcelChannel, dnd, calendar)
                }
            state = s
        }
    }

    fun runPortalCheck() {
        if (portalSnapshot.isChecking) return
        copiedSummary = false
        scope.launch {
            app.portalChecker.runCheck(ctx)
        }
    }

    val requestCalendarPermissions =
        rememberCalendarPermissionRequester {
            refreshPermissions()
        }

    LaunchedEffect(Unit) {
        refreshPermissions()
        if (app.portalChecker.consumePendingAutoCheck()) {
            runPortalCheck()
        }
    }
    // 从系统设置页回来后在异步协程中重新检测本地权限（不静默探测网络）
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refreshPermissions() }

    val notifOn = state.notifOn
    val channelOn = state.channelOn
    val exactOn = state.exactOn
    val batteryOn = state.batteryOn
    // 已授权的项不再显示一行「已授权」，只把还没过的项列出来；全过时整节隐藏
    val anyIssue = !(notifOn && channelOn && exactOn && batteryOn)

    fun open(intent: Intent) {
        runCatching { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    val appDetails = Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${ctx.packageName}".toUri())

    // 厂商识别：只展开本机对应的品牌指引，其余收进「查看其他系统设置说明」
    val mfr = Build.MANUFACTURER.lowercase()
    val (vendorTitle, vendorDesc, vendorMatched) =
        when (mfr) {
            in listOf("xiaomi", "redmi", "blackshark") -> Triple(R.string.reliability_vendor_xiaomi, R.string.reliability_vendor_xiaomi_desc, true)
            in listOf("huawei", "honor") -> Triple(R.string.reliability_vendor_huawei, R.string.reliability_vendor_huawei_desc, true)
            in listOf("oppo", "realme", "oneplus") -> Triple(R.string.reliability_vendor_oppo, R.string.reliability_vendor_oppo_desc, true)
            in listOf("vivo", "iqoo") -> Triple(R.string.reliability_vendor_vivo, R.string.reliability_vendor_vivo_desc, true)
            else -> Triple(R.string.reliability_vendor, R.string.reliability_vendor_desc, false)
        }
    var showOtherVendors by remember { mutableStateOf(false) }

    val previewFaqArticles =
        remember(faqBundle, faqQuery) {
            val matched = FaqCatalog.filter(bundle = faqBundle, query = faqQuery)
            if (faqQuery.isBlank()) matched.take(4) else matched.take(6)
        }

    MintScreen(
        title = stringResource(R.string.reliability_title),
        onBack = onBack,
        onRefresh = {
            refreshPermissions()
            runPortalCheck()
        },
        isRefreshing = portalSnapshot.isChecking,
        refreshContentDescription = stringResource(R.string.portal_refresh_cd),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            PortalStatusBanner(
                snapshot = portalSnapshot,
                permissionsAllOk = !anyIssue,
            )

            // 校园网与教务连通性
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.portal_section_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = ::runPortalCheck,
                        enabled = !portalSnapshot.isChecking,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text =
                                stringResource(
                                    when {
                                        portalSnapshot.isChecking -> R.string.portal_checking
                                        portalSnapshot.hasChecked -> R.string.portal_recheck_action
                                        else -> R.string.portal_check_action
                                    },
                                ),
                        )
                    }
                }
                ExpressiveGroup {
                    portalSnapshot.results.forEach { result ->
                        item {
                            PortalProbeRow(
                                result = result,
                                onOpenFaqArticle = { articleId ->
                                    nav.push(Route.Faq(initialArticleId = articleId))
                                },
                            )
                        }
                    }
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    val summary =
                                        PortalDiagnosticsFormatter.formatSummary(
                                            snapshot = portalSnapshot,
                                            networkSummary = "n/a",
                                            recentErrorSummary = null,
                                        )
                                    copyPlainText(ctx, "goke_portal_summary", summary, resources.getString(R.string.portal_copy_summary_done))
                                    copiedSummary = true
                                },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) {
                                Text(
                                    stringResource(
                                        if (copiedSummary) R.string.portal_copy_summary_done else R.string.portal_copy_summary,
                                    ),
                                )
                            }
                        }
                    }
                }
            }

            // 离线常见问题（内联快速检索 + 跳转完整 FAQ）
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.portal_offline_faq_section),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = { nav.push(Route.Faq()) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.faq_view_all))
                    }
                }
                MintSearchBar(
                    value = faqQuery,
                    onValueChange = { faqQuery = it },
                    placeholder = stringResource(R.string.faq_search_placeholder),
                )
                if (previewFaqArticles.isNotEmpty()) {
                    ExpressiveGroup {
                        previewFaqArticles.forEach { article ->
                            item {
                                val expanded = article.id in expandedFaqIds
                                FaqAccordionRow(
                                    article = article,
                                    expanded = expanded,
                                    onToggle = {
                                        expandedFaqIds =
                                            if (expanded) {
                                                expandedFaqIds - article.id
                                            } else {
                                                expandedFaqIds + article.id
                                            }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            if (anyIssue) {
                ExpressiveGroup(title = stringResource(R.string.reliability_checks)) {
                    if (!notifOn) {
                        item {
                            CheckRow(stringResource(R.string.reliability_notif), stringResource(R.string.reliability_notif_desc), notifOn, stringResource(R.string.reliability_fix)) {
                                open(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, ctx.packageName))
                            }
                        }
                    }
                    if (!channelOn) {
                        item {
                            CheckRow(stringResource(R.string.reliability_channel), stringResource(R.string.reliability_channel_desc), channelOn, stringResource(R.string.reliability_fix)) {
                                open(
                                    Intent(AndroidSettings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                                        .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, ctx.packageName)
                                        .putExtra(AndroidSettings.EXTRA_CHANNEL_ID, Notifications.CHANNEL_REMINDER),
                                )
                            }
                        }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !exactOn) {
                        item {
                            CheckRow(stringResource(R.string.reliability_exact), stringResource(R.string.reliability_exact_desc), exactOn, stringResource(R.string.reliability_fix)) {
                                open(Intent(AndroidSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:${ctx.packageName}".toUri()))
                            }
                        }
                    }
                    if (!batteryOn) {
                        item {
                            CheckRow(stringResource(R.string.reliability_battery), stringResource(R.string.reliability_battery_desc), batteryOn, stringResource(R.string.reliability_fix)) {
                                open(Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                            }
                        }
                    }
                }
            }
            ExpressiveGroup(title = stringResource(vendorTitle)) {
                item {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(vendorDesc), style = MaterialTheme.typography.bodyMedium)
                        if (vendorMatched) {
                            TextButton(onClick = { showOtherVendors = !showOtherVendors }) { Text(stringResource(R.string.reliability_vendor_all_toggle)) }
                            AnimatedVisibility(
                                visible = showOtherVendors,
                                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
                            ) {
                                Text(
                                    stringResource(R.string.reliability_vendor_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 4.dp),
                                )
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { open(appDetails) }) { Text(stringResource(R.string.reliability_open_details)) }
                        }
                    }
                }
            }
            ExpressiveGroup(title = stringResource(R.string.reliability_section_optional)) {
                val parcelReady = state.parcelListenerOn && state.parcelChannelOn
                item {
                    OptionalCheckRow(
                        title = stringResource(R.string.reliability_parcel_listener),
                        desc = stringResource(R.string.reliability_parcel_listener_desc),
                        ready = parcelReady,
                        onAction = {
                            when {
                                !state.parcelListenerOn -> {
                                    open(Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                }

                                !state.parcelChannelOn -> {
                                    open(
                                        Intent(AndroidSettings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                                            .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, ctx.packageName)
                                            .putExtra(AndroidSettings.EXTRA_CHANNEL_ID, Notifications.CHANNEL_PARCEL),
                                    )
                                }

                                else -> {
                                    open(Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                }
                            }
                        },
                    )
                }
                item {
                    OptionalCheckRow(
                        title = stringResource(R.string.reliability_dnd_policy),
                        desc = stringResource(R.string.reliability_dnd_policy_desc),
                        ready = state.dndOn,
                        onAction = { open(Intent(AndroidSettings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) },
                    )
                }
                item {
                    OptionalCheckRow(
                        title = stringResource(R.string.reliability_calendar_perm),
                        desc = stringResource(R.string.reliability_calendar_perm_desc),
                        ready = state.calendarPermOn,
                        onAction = {
                            if (!state.calendarPermOn) {
                                requestCalendarPermissions()
                            } else {
                                open(appDetails)
                            }
                        },
                    )
                }
            }
            ExpressiveGroup(title = stringResource(R.string.reliability_test)) {
                item {
                    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Start) {
                        Button(onClick = {
                            val ok = app.reminders.scheduleTest(resources.getString(R.string.reliability_test_title), resources.getString(R.string.reliability_test_text), 60)
                            actions.toast(resources.getString(if (ok) R.string.reliability_test_scheduled else R.string.reliability_test_failed))
                        }) { Text(stringResource(R.string.reliability_test_button)) }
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

private enum class PortalBannerState {
    OFFLINE,
    DNS_FAILURE,
    CONN_FAILURE,
    ALL_REACHABLE,
    PERMISSIONS_OK,
}

@Composable
private fun PortalStatusBanner(
    snapshot: PortalCheckSnapshot,
    permissionsAllOk: Boolean,
) {
    val hasOffline = snapshot.results.any { it.status is PortalProbeStatus.Offline }
    val hasDnsFailure = snapshot.results.any { it.status is PortalProbeStatus.DnsFailure }
    val hasConnFailure = snapshot.results.any { it.status is PortalProbeStatus.ConnectionOrTlsFailure }
    val bannerState =
        when {
            hasOffline -> PortalBannerState.OFFLINE
            hasDnsFailure -> PortalBannerState.DNS_FAILURE
            hasConnFailure -> PortalBannerState.CONN_FAILURE
            snapshot.allReachable -> PortalBannerState.ALL_REACHABLE
            permissionsAllOk -> PortalBannerState.PERMISSIONS_OK
            else -> null
        }
    var cachedBannerState by remember { mutableStateOf(bannerState) }
    if (bannerState != null) {
        cachedBannerState = bannerState
    }
    AnimatedVisibility(
        visible = bannerState != null,
        enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
        exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
        label = "portal-status-banner-visibility",
    ) {
        val activeState = cachedBannerState
        if (activeState != null) {
            MintContentSwap(
                targetState = activeState,
                modifier = Modifier.fillMaxWidth(),
                animateSize = true,
                label = "portal-status-banner",
            ) { state ->
                when (state) {
                    PortalBannerState.OFFLINE -> {
                        ExpressiveHeroCard(containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Icon(
                                    Icons.Rounded.Warning,
                                    null,
                                    Modifier.padding(top = 2.dp).size(24.dp),
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        stringResource(R.string.portal_banner_offline_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                    Text(
                                        stringResource(R.string.portal_banner_offline_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                }
                            }
                        }
                    }

                    PortalBannerState.DNS_FAILURE -> {
                        ExpressiveHeroCard(containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Icon(
                                    Icons.Rounded.Warning,
                                    null,
                                    Modifier.padding(top = 2.dp).size(24.dp),
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        stringResource(R.string.portal_banner_dns_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                    Text(
                                        stringResource(R.string.portal_banner_dns_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                }
                            }
                        }
                    }

                    PortalBannerState.CONN_FAILURE -> {
                        ExpressiveHeroCard(containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Icon(
                                    Icons.Rounded.Warning,
                                    null,
                                    Modifier.padding(top = 2.dp).size(24.dp),
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        stringResource(R.string.portal_banner_conn_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                    Text(
                                        stringResource(R.string.portal_banner_conn_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                }
                            }
                        }
                    }

                    PortalBannerState.ALL_REACHABLE -> {
                        ExpressiveHeroCard(containerColor = MaterialTheme.colorScheme.primaryContainer) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Icon(Icons.Rounded.CheckCircle, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        stringResource(R.string.portal_banner_ok_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                    Text(
                                        stringResource(if (permissionsAllOk) R.string.settings_perm_desc_ok else R.string.portal_banner_ok_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }
                        }
                    }

                    PortalBannerState.PERMISSIONS_OK -> {
                        ExpressiveHeroCard(containerColor = MaterialTheme.colorScheme.primaryContainer) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Icon(Icons.Rounded.CheckCircle, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                Text(
                                    stringResource(R.string.settings_perm_desc_ok),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PortalProbeRow(
    result: PortalProbeResult,
    onOpenFaqArticle: (String) -> Unit,
) {
    val labelRes =
        if (result.target.id == "authserver") {
            R.string.portal_host_authserver
        } else {
            R.string.portal_host_jxfw
        }
    val statusText =
        when (val st = result.status) {
            PortalProbeStatus.Idle -> {
                stringResource(R.string.portal_status_idle)
            }

            PortalProbeStatus.Checking -> {
                stringResource(R.string.portal_status_checking)
            }

            is PortalProbeStatus.Reachable -> {
                stringResource(R.string.portal_status_reachable, st.latencyMs)
            }

            PortalProbeStatus.DnsFailure -> {
                stringResource(R.string.portal_status_dns_failure)
            }

            is PortalProbeStatus.ConnectionOrTlsFailure -> {
                stringResource(if (st.isTimeout) R.string.portal_status_timeout else R.string.portal_status_connection_tls)
            }

            PortalProbeStatus.Offline -> {
                stringResource(R.string.portal_status_offline)
            }
        }
    val statusColor by
        animateColorAsState(
            targetValue =
                when (result.status) {
                    PortalProbeStatus.Idle, PortalProbeStatus.Checking -> MaterialTheme.colorScheme.onSurfaceVariant
                    is PortalProbeStatus.Reachable -> MintTheme.colors.added
                    PortalProbeStatus.DnsFailure, PortalProbeStatus.Offline -> MintTheme.colors.removed
                    is PortalProbeStatus.ConnectionOrTlsFailure -> MintTheme.colors.modified
                },
            animationSpec = MintTheme.effects(),
            label = "portal-probe-status-color",
        )
    val guideLabelRes =
        when (result.status) {
            PortalProbeStatus.DnsFailure -> R.string.portal_guide_vpn
            is PortalProbeStatus.ConnectionOrTlsFailure -> R.string.portal_guide_timeout
            PortalProbeStatus.Offline -> R.string.portal_guide_offline
            else -> null
        }

    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(labelRes),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = result.target.host,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedVisibility(
                    visible = result.status is PortalProbeStatus.Checking,
                    enter = expandHorizontally(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                    exit = shrinkHorizontally(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                    label = "portal-probe-checking",
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MintProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(6.dp))
                    }
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = statusColor,
                )
            }
            val articleId = result.recommendedFaqArticleId
            val guideState =
                if (guideLabelRes != null && articleId != null) {
                    guideLabelRes to articleId
                } else {
                    null
                }
            var cachedGuideState by remember { mutableStateOf(guideState) }
            if (guideState != null) {
                cachedGuideState = guideState
            }
            val showGuide = guideState != null
            AnimatedVisibility(
                visible = showGuide,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                label = "portal-probe-guide",
            ) {
                val activeGuide = cachedGuideState
                if (activeGuide != null) {
                    val (labelResId, targetArticleId) = activeGuide
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier =
                            Modifier
                                .heightIn(min = 48.dp)
                                .mintClickable(role = Role.Button) {
                                    if (showGuide) onOpenFaqArticle(targetArticleId)
                                },
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = stringResource(labelResId),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OptionalCheckRow(
    title: String,
    desc: String,
    ready: Boolean,
    onAction: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            if (ready) Icons.Rounded.CheckCircle else Icons.Rounded.Info,
            null,
            Modifier.size(24.dp),
            tint = if (ready) MintTheme.colors.added else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f, fill = false))
                if (!ready) {
                    Text(
                        stringResource(R.string.reliability_status_not_set),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = onAction) {
            Text(
                stringResource(if (ready) R.string.reliability_status_ready else R.string.reliability_fix),
                color = if (ready) MintTheme.colors.added else MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun CheckRow(
    title: String,
    desc: String,
    ok: Boolean,
    fixLabel: String,
    onFix: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(
            if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
            null,
            Modifier.size(24.dp),
            tint = if (ok) MintTheme.colors.added else MintTheme.colors.removed,
        )
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!ok) TextButton(onClick = onFix) { Text(fixLabel) }
    }
}
