package app.goke.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.hotwater.HotWaterErrorCode
import app.goke.hotwater.HotWaterPhase
import app.goke.hotwater.HotWaterSchedule
import app.goke.hotwater.HotWaterSupplyState
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.LocalNowClock
import app.goke.ui.LocalRecompositionCounter
import app.goke.ui.Route
import app.goke.ui.components.AnimatedErrorBanner
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.components.CopyErrorButton
import app.goke.ui.components.ErrorMessageMapper
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.ExpressiveHeroCard
import app.goke.ui.components.InlineTabStrip
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintContentSwap
import app.goke.ui.components.MintErrorBanner
import app.goke.ui.components.MintProgressIndicator
import app.goke.ui.components.MintScreen
import app.goke.ui.components.NavRow
import app.goke.ui.components.SegmentedPill
import app.goke.ui.components.SwitchRow
import app.goke.ui.components.Tag
import app.goke.ui.components.TonalField
import app.goke.ui.icons.History
import app.goke.ui.rememberNowGatedState
import app.goke.ui.rememberTodayGated
import app.goke.ui.theme.LocalThemeScope
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime

private enum class HotWaterBindMode {
    PASSWORD,
    SMS,
    USER_ID,
}

private enum class HotWaterBindAction {
    SEND_SMS,
    LOGIN_SMS,
    LOGIN_PASSWORD,
    BIND_USER_ID,
}

private fun HotWaterBindMode.submitAction(): HotWaterBindAction =
    when (this) {
        HotWaterBindMode.PASSWORD -> HotWaterBindAction.LOGIN_PASSWORD
        HotWaterBindMode.SMS -> HotWaterBindAction.LOGIN_SMS
        HotWaterBindMode.USER_ID -> HotWaterBindAction.BIND_USER_ID
    }

private enum class HotWaterValveButtonState {
    WORKING,
    OPEN,
    CLOSED,
}

@Composable
fun HotWaterScreen(onBack: () -> Unit) {
    LocalRecompositionCounter.current?.invoke("HotWaterScreen")
    val app = LocalApp.current
    val actions = LocalActions.current
    val nav = LocalNav.current
    val ctx = LocalContext.current
    val nowClock = LocalNowClock.current
    val scope = rememberCoroutineScope()
    val state by app.hotWater.state.collectAsStateWithLifecycle()
    val nowState = rememberNowGatedState()
    val supplyState = remember(nowState) { derivedStateOf { HotWaterSchedule.statusAt(nowState.value) } }

    var bindMode by remember { mutableStateOf(HotWaterBindMode.PASSWORD) }
    var phone by remember { mutableStateOf(state.config.phone) }
    var password by remember { mutableStateOf("") }
    var smsCode by remember { mutableStateOf("") }
    var smsSent by remember { mutableStateOf(false) }
    var lastBindAction by remember { mutableStateOf<HotWaterBindAction?>(null) }
    var suppressBindError by remember { mutableStateOf(false) }
    var userIdInput by remember { mutableStateOf("") }
    var uuidInput by remember { mutableStateOf("") }
    var confirmUnbind by remember { mutableStateOf(false) }
    var offHoursConfirmSupply by remember { mutableStateOf<HotWaterSupplyState?>(null) }
    var hasBlePerm by remember { mutableStateOf(checkBlePermissions(ctx)) }
    var autoProbed by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { app.hotWater.ensureHydrated() }
    }

    LaunchedEffect(state.config.phone) {
        if (phone.isEmpty() && state.config.phone.isNotEmpty()) {
            phone = state.config.phone
        }
    }

    LaunchedEffect(state.isBound, state.phase, hasBlePerm) {
        if (state.isBound && state.phase == HotWaterPhase.VALVE_OPEN && hasBlePerm && !autoProbed && !state.busy) {
            autoProbed = true
            app.hotWater.refreshStatusAndCheckArrears(probeBle = true)
        }
    }

    val permLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            hasBlePerm = checkBlePermissions(ctx)
        }
    val askNotif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    val isWorking = state.phase == HotWaterPhase.WORKING || state.busy
    val onRefreshStatus: () -> Unit = {
        app.scope.launch {
            if (app.hotWater.refreshStatusAndCheckArrears(probeBle = true).ok) {
                actions.feedback(FeedbackEvent.SUCCESS)
            }
        }
    }

    MintScreen(
        title = stringResource(R.string.hotwater_title),
        onBack = onBack,
        onRefresh = if (state.isBound && app.hotWater.isSupported) onRefreshStatus else null,
        isRefreshing = isWorking,
        refreshContentDescription = stringResource(R.string.hotwater_refresh_status),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().widthIn(max = 680.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!state.isBound) {
                if (!app.hotWater.isSupported) {
                    item(key = "adapter_unavailable") {
                        MintCard(
                            modifier =
                                Modifier.animateItem(
                                    fadeInSpec = MintTheme.effects(),
                                    placementSpec = MintTheme.spec(),
                                    fadeOutSpec = MintTheme.fastEffects(),
                                ),
                        ) {
                            Text(
                                stringResource(R.string.adapter_unavailable_banner),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                item(key = "bind_card") {
                    val modeOptions =
                        listOf(
                            HotWaterBindMode.PASSWORD to stringResource(R.string.hotwater_mode_password),
                            HotWaterBindMode.SMS to stringResource(R.string.hotwater_mode_sms),
                            HotWaterBindMode.USER_ID to stringResource(R.string.hotwater_mode_userid),
                        )
                    val canSubmit =
                        when (bindMode) {
                            HotWaterBindMode.PASSWORD -> phone.isNotBlank() && password.isNotBlank()
                            HotWaterBindMode.SMS -> phone.isNotBlank() && smsCode.isNotBlank()
                            HotWaterBindMode.USER_ID -> userIdInput.isNotBlank()
                        }
                    val runBindAction: (HotWaterBindAction) -> Unit = { action ->
                        lastBindAction = action
                        suppressBindError = false
                        scope.launch {
                            when (action) {
                                HotWaterBindAction.SEND_SMS -> {
                                    val res = app.hotWater.sendSmsCode(phone.trim())
                                    if (res.ok) smsSent = true
                                }

                                HotWaterBindAction.LOGIN_PASSWORD -> {
                                    val res = app.hotWater.loginWithPassword(phone.trim(), password)
                                    if (res.ok) actions.feedback(FeedbackEvent.SUCCESS)
                                }

                                HotWaterBindAction.LOGIN_SMS -> {
                                    val res = app.hotWater.loginWithSms(phone.trim(), smsCode.trim())
                                    if (res.ok) actions.feedback(FeedbackEvent.SUCCESS)
                                }

                                HotWaterBindAction.BIND_USER_ID -> {
                                    val res = app.hotWater.bindWithUserId(userIdInput.trim(), uuidInput.trim())
                                    if (res.ok) actions.feedback(FeedbackEvent.SUCCESS)
                                }
                            }
                        }
                    }
                    MintCard(
                        modifier =
                            Modifier.animateItem(
                                fadeInSpec = MintTheme.effects(),
                                placementSpec = MintTheme.spec(),
                                fadeOutSpec = MintTheme.fastEffects(),
                            ),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            SegmentedPill(
                                options = modeOptions,
                                selected = bindMode,
                                onSelect = { selected ->
                                    if (selected != bindMode) {
                                        bindMode = selected
                                        lastBindAction = null
                                        suppressBindError = true
                                    }
                                },
                            )
                            MintContentSwap(
                                targetState = bindMode,
                                animateSize = true,
                                label = "hotwater-bind-mode",
                            ) { activeBindMode ->
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    when (activeBindMode) {
                                        HotWaterBindMode.PASSWORD -> {
                                            TonalField(
                                                label = stringResource(R.string.hotwater_phone_label),
                                                value = phone,
                                                onChange = {
                                                    if (it != phone) {
                                                        phone = it
                                                        smsSent = false
                                                    }
                                                },
                                                number = true,
                                                placeholder = stringResource(R.string.hotwater_phone_placeholder),
                                            )
                                            TonalField(
                                                label = stringResource(R.string.hotwater_password_label),
                                                value = password,
                                                onChange = { password = it },
                                                secret = true,
                                                placeholder = stringResource(R.string.hotwater_password_placeholder),
                                            )
                                        }

                                        HotWaterBindMode.SMS -> {
                                            TonalField(
                                                label = stringResource(R.string.hotwater_phone_label),
                                                value = phone,
                                                onChange = {
                                                    if (it != phone) {
                                                        phone = it
                                                        smsSent = false
                                                    }
                                                },
                                                number = true,
                                                placeholder = stringResource(R.string.hotwater_phone_placeholder),
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.Bottom,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Box(Modifier.weight(1f)) {
                                                    TonalField(
                                                        label = stringResource(R.string.hotwater_sms_code_label),
                                                        value = smsCode,
                                                        onChange = { smsCode = it },
                                                        number = true,
                                                        placeholder = stringResource(R.string.hotwater_sms_code_placeholder),
                                                    )
                                                }
                                                FilledTonalButton(
                                                    onClick = { runBindAction(HotWaterBindAction.SEND_SMS) },
                                                    enabled = !state.busy && phone.isNotBlank(),
                                                    modifier = Modifier.padding(bottom = 4.dp),
                                                ) {
                                                    Text(
                                                        stringResource(
                                                            if (smsSent) R.string.hotwater_sms_sent else R.string.hotwater_send_sms,
                                                        ),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }

                                        HotWaterBindMode.USER_ID -> {
                                            TonalField(
                                                label = stringResource(R.string.hotwater_userid_label),
                                                value = userIdInput,
                                                onChange = { userIdInput = it },
                                                placeholder = stringResource(R.string.hotwater_userid_placeholder),
                                            )
                                            TonalField(
                                                label = stringResource(R.string.hotwater_uuid_label),
                                                value = uuidInput,
                                                onChange = { uuidInput = it },
                                                placeholder = stringResource(R.string.hotwater_uuid_placeholder),
                                            )
                                        }
                                    }
                                }
                            }

                            val bindError =
                                if (state.errorCode != HotWaterErrorCode.NONE && !suppressBindError) {
                                    state.errorCode to state.errorDetail
                                } else {
                                    null
                                }
                            AnimatedErrorBanner(
                                error = bindError,
                                label = "hotwater-bind-error",
                            ) { (activeErrorCode, activeErrorDetail) ->
                                val errMsg = hotWaterErrorMessage(activeErrorCode, activeErrorDetail)
                                val showDiagnostics =
                                    activeErrorCode == HotWaterErrorCode.NETWORK_ERROR ||
                                        activeErrorCode == HotWaterErrorCode.BLE_ERROR
                                val extraContext =
                                    remember(bindMode, activeErrorCode, state.phase, activeErrorDetail) {
                                        buildMap {
                                            put("source", "HotWater")
                                            put("stage", "bind")
                                            put("bindMode", bindMode.name)
                                            put("code", activeErrorCode.name)
                                            put("phase", state.phase.name)
                                            if (activeErrorDetail.isNotBlank()) put("raw", activeErrorDetail)
                                        }
                                    }
                                val retryAction = lastBindAction ?: bindMode.submitAction()
                                val canRetry =
                                    when (retryAction) {
                                        HotWaterBindAction.SEND_SMS -> phone.isNotBlank()

                                        HotWaterBindAction.LOGIN_PASSWORD,
                                        HotWaterBindAction.LOGIN_SMS,
                                        HotWaterBindAction.BIND_USER_ID,
                                        -> canSubmit
                                    }
                                MintErrorBanner(
                                    message = errMsg,
                                    primaryActionLabel = stringResource(R.string.error_banner_retry),
                                    onPrimaryAction = { runBindAction(retryAction) },
                                    primaryActionEnabled = !state.busy && canRetry,
                                    trailingAction =
                                        if (showDiagnostics) {
                                            {
                                                CopyErrorButton(
                                                    errorSummary = activeErrorDetail.ifBlank { errMsg },
                                                    extraContext = extraContext,
                                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                                )
                                            }
                                        } else {
                                            null
                                        },
                                )
                            }

                            Button(
                                onClick = { runBindAction(bindMode.submitAction()) },
                                enabled = !state.busy && canSubmit,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                MintContentSwap(
                                    targetState = state.busy,
                                    contentAlignment = Alignment.Center,
                                    label = "hotwater-bind-action",
                                ) { isBusy ->
                                    if (isBusy) {
                                        MintProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                        )
                                    } else {
                                        Text(
                                            stringResource(R.string.hotwater_bind_submit),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }

                            Text(
                                text = stringResource(R.string.hotwater_bind_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            HotWaterScheduleSummaryText(
                                nowState = nowState,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                item(key = "control_card") {
                    val scheme = MaterialTheme.colorScheme
                    val phaseLabel =
                        when (state.phase) {
                            HotWaterPhase.UNBOUND -> stringResource(R.string.hotwater_status_unbound)
                            HotWaterPhase.IDLE -> stringResource(R.string.hotwater_status_idle)
                            HotWaterPhase.WORKING -> stringResource(R.string.hotwater_status_working)
                            HotWaterPhase.VALVE_OPEN -> stringResource(R.string.hotwater_status_open)
                            HotWaterPhase.ERROR -> stringResource(R.string.hotwater_status_error)
                        }
                    val phaseBg =
                        when (state.phase) {
                            HotWaterPhase.VALVE_OPEN -> scheme.primaryContainer
                            HotWaterPhase.ERROR -> scheme.errorContainer
                            else -> scheme.surfaceContainerHighest
                        }
                    val phaseFg =
                        when (state.phase) {
                            HotWaterPhase.VALVE_OPEN -> scheme.onPrimaryContainer
                            HotWaterPhase.ERROR -> scheme.error
                            else -> scheme.onSurfaceVariant
                        }
                    val animatedPhaseBg by animateColorAsState(
                        targetValue = phaseBg,
                        animationSpec = MintTheme.effects(),
                        label = "hotwater-phase-bg",
                    )
                    val animatedPhaseFg by animateColorAsState(
                        targetValue = phaseFg,
                        animationSpec = MintTheme.effects(),
                        label = "hotwater-phase-fg",
                    )

                    val campusTheme = LocalThemeScope.current.campus
                    val heroBg = if (campusTheme) scheme.primaryContainer else scheme.surfaceContainerHigh
                    val heroFg = if (campusTheme) scheme.onPrimaryContainer else scheme.onSurface
                    val heroSubFg = if (campusTheme) scheme.onPrimaryContainer.copy(alpha = 0.78f) else scheme.onSurfaceVariant
                    ExpressiveHeroCard(
                        modifier =
                            Modifier.animateItem(
                                fadeInSpec = MintTheme.effects(),
                                placementSpec = MintTheme.spec(),
                                fadeOutSpec = MintTheme.fastEffects(),
                            ),
                        containerColor = heroBg,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = state.config.dormLabel.ifBlank { stringResource(R.string.hotwater_title) },
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = heroFg,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text =
                                            if (state.config.machineSn.isNotBlank()) {
                                                stringResource(R.string.hotwater_meter_sn, state.config.machineSn)
                                            } else {
                                                stringResource(R.string.hotwater_no_meter)
                                            },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = heroSubFg,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                MintContentSwap(
                                    targetState = phaseLabel,
                                    contentAlignment = Alignment.CenterEnd,
                                    label = "hotwater-phase-tag",
                                ) { label ->
                                    Tag(text = label, bg = animatedPhaseBg, fg = animatedPhaseFg)
                                }
                            }

                            val balanceYuan = state.canUseAmount / 100.0
                            val (balanceBg, balanceFg) =
                                when {
                                    state.isArrearage || balanceYuan <= 3.0 -> scheme.errorContainer to scheme.onErrorContainer
                                    balanceYuan < 10.0 -> scheme.secondaryContainer to scheme.onSecondaryContainer
                                    else -> scheme.surfaceContainerHigh to scheme.onSurface
                                }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Tag(
                                    text = stringResource(R.string.hotwater_can_use_amount, balanceYuan),
                                    bg = balanceBg,
                                    fg = balanceFg,
                                )
                                HotWaterSupplyStatusTag(supplyState = supplyState)
                            }
                            HotWaterScheduleSummaryText(
                                nowState = nowState,
                                color = heroSubFg,
                            )

                            AnimatedVisibility(
                                visible = !hasBlePerm,
                                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                            ) {
                                MintErrorBanner(
                                    message = stringResource(R.string.hotwater_ble_perm_title),
                                    primaryActionLabel = stringResource(R.string.hotwater_ble_perm_grant),
                                    onPrimaryAction = { permLauncher.launch(requiredBlePermissions()) },
                                )
                            }

                            val showControlError =
                                state.errorCode != HotWaterErrorCode.NONE &&
                                    !(!hasBlePerm && state.errorCode == HotWaterErrorCode.NO_BLE_PERMISSION)
                            var lastControlError by remember { mutableStateOf<Pair<HotWaterErrorCode, String>?>(null) }
                            if (showControlError) {
                                lastControlError = state.errorCode to state.errorDetail
                            }
                            AnimatedVisibility(
                                visible = showControlError,
                                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                            ) {
                                val (activeErrorCode, activeErrorDetail) = lastControlError ?: return@AnimatedVisibility
                                val errMsg = hotWaterErrorMessage(activeErrorCode, activeErrorDetail)
                                val showDiagnostics =
                                    activeErrorCode == HotWaterErrorCode.NETWORK_ERROR ||
                                        activeErrorCode == HotWaterErrorCode.BLE_ERROR
                                val extraContext =
                                    remember(activeErrorCode, state.phase, hasBlePerm, activeErrorDetail) {
                                        buildMap {
                                            put("source", "HotWater")
                                            put("stage", "control")
                                            put("code", activeErrorCode.name)
                                            put("phase", state.phase.name)
                                            put("hasBlePerm", hasBlePerm.toString())
                                            if (activeErrorDetail.isNotBlank()) put("raw", activeErrorDetail)
                                        }
                                    }
                                val needsBlePerm = activeErrorCode == HotWaterErrorCode.NO_BLE_PERMISSION
                                MintErrorBanner(
                                    message = errMsg,
                                    primaryActionLabel =
                                        stringResource(
                                            if (needsBlePerm) R.string.hotwater_ble_perm_grant else R.string.error_banner_retry,
                                        ),
                                    onPrimaryAction = {
                                        if (needsBlePerm) {
                                            permLauncher.launch(requiredBlePermissions())
                                        } else {
                                            app.scope.launch {
                                                if (app.hotWater.refreshStatusAndCheckArrears(probeBle = true).ok) {
                                                    actions.feedback(FeedbackEvent.SUCCESS)
                                                }
                                            }
                                        }
                                    },
                                    primaryActionEnabled = needsBlePerm || !isWorking,
                                    trailingAction =
                                        if (showDiagnostics) {
                                            {
                                                CopyErrorButton(
                                                    errorSummary = activeErrorDetail.ifBlank { errMsg },
                                                    extraContext = extraContext,
                                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                                )
                                            }
                                        } else {
                                            null
                                        },
                                )
                            }

                            val valveBtnState =
                                when {
                                    isWorking -> HotWaterValveButtonState.WORKING
                                    state.phase == HotWaterPhase.VALVE_OPEN -> HotWaterValveButtonState.OPEN
                                    else -> HotWaterValveButtonState.CLOSED
                                }
                            Button(
                                onClick = {
                                    val freshSupply = HotWaterSchedule.statusAt(nowClock())
                                    if (state.phase != HotWaterPhase.VALVE_OPEN && !freshSupply.isSupplying) {
                                        offHoursConfirmSupply = freshSupply
                                    } else {
                                        app.scope.launch {
                                            if (app.hotWater.toggleValve().ok) {
                                                actions.feedback(FeedbackEvent.SUCCESS)
                                            }
                                        }
                                    }
                                },
                                enabled = !isWorking,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                MintContentSwap(
                                    targetState = valveBtnState,
                                    contentAlignment = Alignment.Center,
                                    label = "hotwater-valve-btn",
                                ) { btnState ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center,
                                    ) {
                                        when (btnState) {
                                            HotWaterValveButtonState.WORKING -> {
                                                MintProgressIndicator(
                                                    modifier = Modifier.size(18.dp),
                                                    strokeWidth = 2.dp,
                                                    color = scheme.onPrimary,
                                                )
                                                Spacer(Modifier.size(8.dp))
                                                Text(
                                                    stringResource(R.string.hotwater_valve_working_btn),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }

                                            HotWaterValveButtonState.OPEN -> {
                                                Text(
                                                    stringResource(R.string.hotwater_valve_close_btn),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }

                                            HotWaterValveButtonState.CLOSED -> {
                                                Text(
                                                    stringResource(R.string.hotwater_valve_open_btn),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            FilledTonalButton(
                                onClick = onRefreshStatus,
                                enabled = !isWorking,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    stringResource(R.string.hotwater_refresh_status),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            AnimatedVisibility(
                                visible = state.phase == HotWaterPhase.VALVE_OPEN && !isWorking,
                                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                            ) {
                                TextButton(
                                    onClick = {
                                        app.hotWater.resetValveState()
                                        actions.feedback(FeedbackEvent.SUCCESS)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        stringResource(R.string.hotwater_reset_valve_state),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "bills_card") {
                    ExpressiveGroup {
                        item {
                            NavRow(
                                title = stringResource(R.string.hotwater_bills_title),
                                subtitle = stringResource(R.string.hotwater_bills_entry_desc),
                                icon = Icons.Rounded.History,
                            ) {
                                nav.push(Route.HotWaterBills)
                            }
                        }
                    }
                }

                item(key = "arrears_card") {
                    val thresholdChoices =
                        listOf(3, 5, 8, 10).map { yuan ->
                            yuan to stringResource(R.string.hotwater_arrears_threshold_yuan, yuan)
                        }
                    ExpressiveGroup(title = stringResource(R.string.hotwater_arrears_section)) {
                        item {
                            SwitchRow(
                                title = stringResource(R.string.hotwater_arrears_enable),
                                subtitle = stringResource(R.string.hotwater_arrears_enable_desc),
                                checked = state.config.arrearsTodoEnabled,
                                onChange = { enabled ->
                                    app.hotWater.updateArrearsConfig(enabled, state.config.arrearsThresholdYuan)
                                },
                            )
                        }
                        item {
                            Column(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.hotwater_arrears_threshold),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                InlineTabStrip(
                                    options = thresholdChoices,
                                    selected = state.config.arrearsThresholdYuan,
                                    onSelect = { yuan ->
                                        app.hotWater.updateArrearsConfig(state.config.arrearsTodoEnabled, yuan)
                                    },
                                    contentPadding = PaddingValues(0.dp),
                                )
                            }
                        }
                        item {
                            SwitchRow(
                                title = stringResource(R.string.hotwater_notify_enable),
                                subtitle = stringResource(R.string.hotwater_notify_enable_desc),
                                checked = state.config.showerSummaryNotifyEnabled,
                                onChange = { enabled ->
                                    app.hotWater.updateShowerNotifyEnabled(enabled)
                                    if (enabled &&
                                        Build.VERSION.SDK_INT >= 33 &&
                                        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
                                        PackageManager.PERMISSION_GRANTED
                                    ) {
                                        askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                },
                            )
                        }
                    }
                }

                item(key = "account_card") {
                    ExpressiveGroup(title = stringResource(R.string.hotwater_account_section)) {
                        item {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = stringResource(R.string.hotwater_account_userid, state.userIdMasked),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { confirmUnbind = true }) {
                                    Text(
                                        stringResource(R.string.hotwater_unbind),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "bottom_spacer") {
                Spacer(Modifier.navigationBarsPadding().height(16.dp))
            }
        }
    }

    offHoursConfirmSupply?.let { dialogSupply ->
        ConfirmDialog(
            title = stringResource(R.string.hotwater_off_hours_title),
            text =
                stringResource(
                    R.string.hotwater_off_hours_body,
                    dialogSupply.nextWindow.startLabel,
                    dialogSupply.nextWindow.rangeLabel,
                ),
            confirm = stringResource(R.string.hotwater_off_hours_force_open),
            onConfirm = {
                app.scope.launch {
                    if (app.hotWater.toggleValve().ok) {
                        actions.feedback(FeedbackEvent.SUCCESS)
                    }
                }
            },
            onDismiss = { offHoursConfirmSupply = null },
        )
    }

    if (confirmUnbind) {
        ConfirmDialog(
            title = stringResource(R.string.hotwater_unbind_confirm_title),
            text = stringResource(R.string.hotwater_unbind_confirm_body),
            confirm = stringResource(R.string.hotwater_unbind_confirm_action),
            danger = true,
            onConfirm = {
                app.hotWater.unbind()
                app.hotWaterBillsCache.clear()
            },
            onDismiss = { confirmUnbind = false },
        )
    }
}

@Composable
private fun HotWaterSupplyStatusTag(supplyState: State<HotWaterSupplyState>) {
    LocalRecompositionCounter.current?.invoke("HotWaterSupplyStatusTag")
    val scheme = MaterialTheme.colorScheme
    val supply = supplyState.value
    val (supplyBg, supplyFg) =
        when {
            supply.isEndingSoon -> scheme.errorContainer to scheme.onErrorContainer
            supply.isSupplying -> scheme.secondaryContainer to scheme.onSecondaryContainer
            else -> scheme.surfaceContainerHigh to scheme.onSurfaceVariant
        }
    Tag(
        text = hotWaterSupplyStatusLabel(supply),
        bg = supplyBg,
        fg = supplyFg,
    )
}

@Composable
private fun HotWaterScheduleSummaryText(
    nowState: State<LocalDateTime>,
    color: Color,
) {
    LocalRecompositionCounter.current?.invoke("HotWaterScheduleSummaryText")
    val today by rememberTodayGated(nowState)
    val isWinter = remember(today) { HotWaterSchedule.isWinterDate(today) }
    val ranges = remember(today) { HotWaterSchedule.windowsForDate(today).joinToString(" · ") { it.rangeLabel } }
    Text(
        text =
            stringResource(
                if (isWinter) R.string.hotwater_supply_schedule_winter_line else R.string.hotwater_supply_schedule_line,
                ranges,
            ),
        style = MaterialTheme.typography.bodySmall,
        color = color,
    )
}

@Composable
private fun hotWaterSupplyStatusLabel(supply: HotWaterSupplyState): String {
    if (!supply.isSupplying) {
        return stringResource(R.string.hotwater_supply_off_next, supply.nextWindow.startLabel)
    }
    val remain = (supply.minutesUntilEnd ?: 0).coerceAtLeast(1)
    if (supply.isEndingSoon) {
        return stringResource(R.string.hotwater_supply_ending_soon, remain)
    }
    val hours = remain / 60
    val mins = remain % 60
    return when {
        hours > 0 && mins > 0 -> stringResource(R.string.hotwater_supply_on_hour_min, hours, mins)
        hours > 0 -> stringResource(R.string.hotwater_supply_on_hour, hours)
        else -> stringResource(R.string.hotwater_supply_on_min, mins)
    }
}

@Composable
private fun hotWaterErrorMessage(
    code: HotWaterErrorCode,
    detail: String = "",
): String {
    if (code == HotWaterErrorCode.NONE) return ""
    if (code == HotWaterErrorCode.AUTH_FAILED && detail.isNotBlank() && !ErrorMessageMapper.looksTechnical(detail)) {
        return detail.trim()
    }
    return stringResource(code.errorStringRes())
}

internal fun HotWaterErrorCode.errorStringRes(): Int =
    when (this) {
        HotWaterErrorCode.NONE -> R.string.hotwater_status_error
        HotWaterErrorCode.NOT_BOUND -> R.string.hotwater_err_not_bound
        HotWaterErrorCode.NO_METER_INFO -> R.string.hotwater_err_no_meter
        HotWaterErrorCode.NO_BLE_PERMISSION -> R.string.hotwater_err_no_ble_perm
        HotWaterErrorCode.BLUETOOTH_DISABLED -> R.string.hotwater_err_bt_disabled
        HotWaterErrorCode.DEVICE_NOT_FOUND -> R.string.hotwater_err_device_not_found
        HotWaterErrorCode.DEVICE_DISABLED -> R.string.hotwater_err_device_disabled
        HotWaterErrorCode.INSUFFICIENT_BALANCE -> R.string.hotwater_err_insufficient_balance
        HotWaterErrorCode.AUTH_FAILED -> R.string.hotwater_err_auth_failed
        HotWaterErrorCode.NETWORK_ERROR -> R.string.hotwater_err_network
        HotWaterErrorCode.BLE_ERROR -> R.string.hotwater_err_ble
        HotWaterErrorCode.BUSY -> R.string.hotwater_err_busy
        HotWaterErrorCode.UNSUPPORTED -> R.string.hotwater_err_unsupported
    }

private fun requiredBlePermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

private fun checkBlePermissions(ctx: Context): Boolean =
    requiredBlePermissions().all {
        ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED
    }
