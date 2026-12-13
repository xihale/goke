package app.goke.ui.campus

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.repair.RepairBuilding
import app.goke.core.repair.RepairCategoryGroup
import app.goke.core.repair.RepairConstants
import app.goke.core.repair.RepairFaultType
import app.goke.core.repair.RepairLocationPreset
import app.goke.core.repair.RepairOrder
import app.goke.core.repair.RepairOrderDetail
import app.goke.core.repair.RepairPhase
import app.goke.core.repair.RepairQuickDraftPrefs
import app.goke.core.repair.RepairRating
import app.goke.core.repair.RepairSchool
import app.goke.core.repair.RepairSubmitRequest
import app.goke.core.util.Ids
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Route
import app.goke.ui.components.ChipChoice
import app.goke.ui.components.ChipPill
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.components.EmptyState
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintFab
import app.goke.ui.components.MintScreen
import app.goke.ui.components.SectionLabel
import app.goke.ui.components.TonalField
import app.goke.ui.components.mintClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.max
import kotlin.math.roundToInt
import app.goke.ui.icons.Image as ImageIcon

private const val MAX_SAVED_PRESETS = 5
private const val MAX_RECENT_FAULTS = 4
private const val QUICK_FAULT_CHIP_COUNT = 6
private const val PHOTO_MAX_EDGE_PX = 1280
private const val PHOTO_JPEG_QUALITY = 80

private data class UploadedRepairPhoto(
    val serverIndex: Int,
    val preview: ImageBitmap?,
)

private data class RepairSubmitSeed(
    val schoolName: String = "",
    val buildingName: String = "",
    val address: String = "",
    val phone: String = "",
    val faultName: String = "",
    val acBrand: String = "",
)

internal fun sniffAcBrandFromContent(content: String): String {
    val trimmed = content.trim()
    return RepairConstants.AC_BRANDS.firstOrNull { brand ->
        trimmed.startsWith("$brand:") || trimmed.startsWith("$brand：") || trimmed.contains(brand)
    } ?: ""
}

internal fun maskPhoneNumber(phone: String): String {
    val clean = phone.trim()
    return if (clean.length >= 7) {
        "${clean.take(3)}****${clean.takeLast(4)}"
    } else {
        clean
    }
}

internal fun upsertRepairPrefsOnSubmit(
    current: RepairQuickDraftPrefs,
    schoolId: String,
    schoolName: String,
    buildingId: String,
    buildingName: String,
    address: String,
    faultId: String,
    acBrand: String,
    presetLabel: String = "",
    editingPresetId: String? = null,
    nowMs: Long = System.currentTimeMillis(),
): RepairQuickDraftPrefs {
    val cleanAddress = address.trim()
    val cleanLabel =
        presetLabel.trim().ifBlank {
            listOf(buildingName.trim(), cleanAddress).filter { it.isNotBlank() }.joinToString(" · ")
        }
    val existing =
        current.presets.firstOrNull { it.id == editingPresetId }
            ?: current.presets.firstOrNull {
                it.schoolId == schoolId &&
                    it.buildingId == buildingId &&
                    it.address.equals(cleanAddress, ignoreCase = true)
            }
    val effectiveBrand = acBrand.trim().ifBlank { existing?.defaultAcBrand.orEmpty() }
    val nextPreset =
        RepairLocationPreset(
            id = existing?.id ?: Ids.next(),
            label = cleanLabel,
            schoolId = schoolId,
            schoolName = schoolName,
            buildingId = buildingId,
            buildingName = buildingName,
            address = cleanAddress,
            defaultAcBrand = effectiveBrand,
            lastUsedAt = nowMs,
        )
    val mergedPresets =
        (listOf(nextPreset) + current.presets.filterNot { it.id == nextPreset.id })
            .sortedByDescending { it.lastUsedAt }
            .take(MAX_SAVED_PRESETS)
    val mergedFaults =
        (listOf(faultId) + current.recentFaultIds.filterNot { it == faultId })
            .filter { it.isNotBlank() }
            .take(MAX_RECENT_FAULTS)
    return RepairQuickDraftPrefs(
        presets = mergedPresets,
        activePresetId = nextPreset.id,
        recentFaultIds = mergedFaults,
    )
}

internal fun pickQuickFaultTypes(
    categories: List<RepairCategoryGroup>,
    recentFaultIds: List<String>,
    hintKeywords: List<String>,
    limit: Int = QUICK_FAULT_CHIP_COUNT,
): List<RepairFaultType> {
    val all = categories.flatMap { it.items }
    if (all.isEmpty()) return emptyList()
    val byId = all.associateBy { it.id }
    val picked = LinkedHashMap<String, RepairFaultType>()
    recentFaultIds.forEach { id ->
        byId[id]?.let { picked[it.id] = it }
    }
    if (picked.size < limit) {
        byId[RepairConstants.AC_FAULT_TYPE_ID]?.let { picked.putIfAbsent(it.id, it) }
    }
    for (kw in hintKeywords) {
        if (picked.size >= limit) break
        val clean = kw.trim()
        if (clean.isEmpty()) continue
        val match = all.firstOrNull { it.id !in picked && it.name.contains(clean, ignoreCase = true) }
        if (match != null) picked[match.id] = match
    }
    for (item in all) {
        if (picked.size >= limit) break
        picked.putIfAbsent(item.id, item)
    }
    return picked.values.take(limit)
}

private suspend fun compressUriToJpeg(
    context: Context,
    uri: Uri,
): Pair<ByteArray, ImageBitmap?>? =
    withContext(Dispatchers.IO) {
        runCatching {
            val bounds =
                BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            var sampleSize = 1
            val maxDim = max(bounds.outWidth, bounds.outHeight)
            while (maxDim / sampleSize > PHOTO_MAX_EDGE_PX * 2) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded =
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, decodeOpts)
                } ?: return@runCatching null

            val rotation =
                context.contentResolver.openInputStream(uri)?.use { input ->
                    when (ExifInterface(input).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                        else -> 0f
                    }
                } ?: 0f

            val rotated =
                if (rotation != 0f) {
                    val m = Matrix().apply { postRotate(rotation) }
                    Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true).also {
                        if (it !== decoded) decoded.recycle()
                    }
                } else {
                    decoded
                }

            val edge = max(rotated.width, rotated.height)
            val scaled =
                if (edge > PHOTO_MAX_EDGE_PX) {
                    val ratio = PHOTO_MAX_EDGE_PX.toFloat() / edge.toFloat()
                    val w = (rotated.width * ratio).roundToInt().coerceAtLeast(1)
                    val h = (rotated.height * ratio).roundToInt().coerceAtLeast(1)
                    Bitmap.createScaledBitmap(rotated, w, h, true).also {
                        if (it !== rotated) rotated.recycle()
                    }
                } else {
                    rotated
                }

            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, PHOTO_JPEG_QUALITY, out)
            out.toByteArray() to scaled.asImageBitmap()
        }.getOrNull()
    }

private suspend fun fetchRemoteBitmap(urlString: String): ImageBitmap? =
    withContext(Dispatchers.IO) {
        runCatching {
            val conn =
                (URL(urlString).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8_000
                    readTimeout = 10_000
                }
            try {
                if (conn.responseCode in 200..299) {
                    conn.inputStream.use { stream ->
                        BitmapFactory.decodeStream(stream)?.asImageBitmap()
                    }
                } else {
                    null
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

private fun dialPhone(
    context: Context,
    phone: String,
) {
    val clean = phone.trim()
    if (clean.isEmpty()) return
    val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$clean")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

/** 总务报修（极速自动记忆报修 + 我的报修单 + 时间线 + 取消/评价）页面。仅在前台主动进入时请求后勤系统。 */
@Composable
fun RepairScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = LocalApp.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()

    val jxfwState by app.jxfw.state.collectAsState()
    val repairState by app.repair.state.collectAsState()
    val settings by app.settings.flow.collectAsState()

    var showSubmitSheet by remember { mutableStateOf(false) }
    var submitSeed by remember { mutableStateOf<RepairSubmitSeed?>(null) }
    var detailOrder by remember { mutableStateOf<RepairOrder?>(null) }
    var cancelTarget by remember { mutableStateOf<RepairOrder?>(null) }
    var rateTarget by remember { mutableStateOf<RepairOrder?>(null) }

    val isBusy = repairState.phase == RepairPhase.LOADING || repairState.phase == RepairPhase.SUBMITTING

    fun refreshNow(showToast: Boolean) {
        if (!app.repair.isSupported) return
        scope.launch {
            app.repair.clearError()
            app.repair.refreshOrders().onSuccess {
                if (showToast) {
                    actions.feedback(FeedbackEvent.SUCCESS)
                    actions.toast(ctx.getString(R.string.repair_refreshed_toast))
                }
            }
        }
    }

    // 前台按需加载：仅用户进入本页面时拉取报修单，绝不后台静默登录明文 HTTP
    LaunchedEffect(app.repair.isSupported, jxfwState.loggedIn) {
        if (!app.repair.isSupported) return@LaunchedEffect
        app.repair.hydrate()
        if (jxfwState.loggedIn) {
            refreshNow(showToast = false)
        }
    }

    val activeOrders = remember(repairState.orders) { repairState.orders.filter { it.isActive } }
    val historyOrders = remember(repairState.orders) { repairState.orders.filterNot { it.isActive } }

    MintScreen(
        title = stringResource(R.string.repair_title),
        onBack = onBack,
        actions = {
            if (app.repair.isSupported && jxfwState.loggedIn) {
                IconButton(
                    enabled = !isBusy,
                    onClick = { refreshNow(showToast = true) },
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.repair_refresh_action))
                }
            }
        },
    ) {
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp)
                        .navigationBarsPadding(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 92.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!app.repair.isSupported) {
                    item(key = "unavailable") {
                        Text(
                            stringResource(R.string.adapter_unavailable_banner),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else if (!jxfwState.loggedIn && repairState.orders.isEmpty()) {
                    item(key = "need_login") {
                        EmptyState(
                            title = stringResource(R.string.repair_need_login_title),
                            hint = stringResource(R.string.repair_need_login_hint),
                            icon = Icons.Rounded.Build,
                            actionLabel = stringResource(R.string.erke_bind_jxfw_action),
                            onAction = { nav.push(Route.Jxfw) },
                        )
                    }
                } else {
                    item(key = "http_notice") {
                        Text(
                            text = stringResource(R.string.repair_http_notice),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (isBusy) {
                        item(key = "loading") {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth().clip(CircleShape),
                            )
                        }
                    }
                    repairState.message?.takeIf { it.isNotBlank() }?.let { msg ->
                        item(key = "error") {
                            MintCard(color = MaterialTheme.colorScheme.errorContainer) {
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }
                    if (repairState.orders.isEmpty() && !isBusy) {
                        item(key = "empty") {
                            EmptyState(
                                title = stringResource(R.string.repair_empty_title),
                                hint = stringResource(R.string.repair_empty_hint),
                                icon = Icons.Rounded.Build,
                                actionLabel = stringResource(R.string.repair_new_action),
                                onAction = {
                                    submitSeed = null
                                    showSubmitSheet = true
                                },
                            )
                        }
                    } else {
                        if (activeOrders.isNotEmpty()) {
                            item(key = "sec_active") {
                                SectionLabel(stringResource(R.string.repair_section_active))
                            }
                            items(activeOrders, key = { "act-${it.id}" }) { order ->
                                RepairOrderCard(
                                    order = order,
                                    onClick = { detailOrder = order },
                                    onDial = { dialPhone(ctx, order.workerPhone) },
                                    onCancel = { cancelTarget = order },
                                    onRate = { rateTarget = order },
                                )
                            }
                        }
                        if (historyOrders.isNotEmpty()) {
                            item(key = "sec_history") {
                                SectionLabel(stringResource(R.string.repair_section_history))
                            }
                            items(historyOrders, key = { "his-${it.id}" }) { order ->
                                RepairOrderCard(
                                    order = order,
                                    onClick = { detailOrder = order },
                                    onDial = { dialPhone(ctx, order.workerPhone) },
                                    onCancel = { cancelTarget = order },
                                    onRate = { rateTarget = order },
                                )
                            }
                        }
                    }
                }
            }

            MintFab(
                visible = app.repair.isSupported && jxfwState.loggedIn,
                onClick = {
                    submitSeed = null
                    showSubmitSheet = true
                },
                description = stringResource(R.string.repair_new_action),
                modifier =
                    Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 20.dp, bottom = 20.dp),
            )
        }
    }

    if (showSubmitSheet) {
        RepairQuickSubmitSheet(
            prefs = settings.repairDraftPrefs,
            savedPhone = app.secrets.repairPhone().orEmpty(),
            orders = repairState.orders,
            schools = repairState.schools,
            buildingsBySchool = repairState.buildingsBySchool,
            faultCategories = repairState.faultCategories,
            seed = submitSeed,
            onDismiss = {
                app.repair.resetPendingPhotos()
                showSubmitSheet = false
                submitSeed = null
            },
            onSavePrefs = { nextPrefs, phone ->
                app.settings.update { it.copy(repairDraftPrefs = nextPrefs) }
                if (phone.isNotBlank()) app.secrets.setRepairPhone(phone.trim())
            },
            onSubmitted = { message ->
                showSubmitSheet = false
                submitSeed = null
                actions.feedback(FeedbackEvent.SUCCESS)
                actions.toast(message.ifBlank { ctx.getString(R.string.repair_submit_success) })
            },
        )
    }

    detailOrder?.let { order ->
        RepairOrderDetailSheet(
            order = order,
            onDismiss = { detailOrder = null },
            onDial = { dialPhone(ctx, order.workerPhone) },
            onRepeat = {
                detailOrder = null
                submitSeed =
                    RepairSubmitSeed(
                        schoolName = order.schoolName,
                        buildingName = order.buildingName,
                        address = order.address,
                        phone = order.phone,
                        faultName = order.smallName,
                        acBrand = sniffAcBrandFromContent(order.content),
                    )
                showSubmitSheet = true
            },
            onCancel = {
                detailOrder = null
                cancelTarget = order
            },
            onRate = {
                detailOrder = null
                rateTarget = order
            },
        )
    }

    cancelTarget?.let { order ->
        ConfirmDialog(
            title = stringResource(R.string.repair_cancel_confirm_title),
            text = stringResource(R.string.repair_cancel_confirm_body, order.smallName),
            confirm = stringResource(R.string.repair_cancel_action),
            danger = true,
            onConfirm = {
                cancelTarget = null
                scope.launch {
                    app.repair
                        .cancelOrder(order.id)
                        .onSuccess {
                            actions.feedback(FeedbackEvent.SUCCESS)
                            actions.toast(ctx.getString(R.string.repair_cancel_success))
                        }.onFailure { err ->
                            actions.toast(err.message ?: ctx.getString(R.string.repair_action_failed))
                        }
                }
            },
            onDismiss = { cancelTarget = null },
        )
    }

    rateTarget?.let { order ->
        RepairRatingSheet(
            order = order,
            onDismiss = { rateTarget = null },
            onSubmitted = { msg ->
                rateTarget = null
                actions.feedback(FeedbackEvent.SUCCESS)
                actions.toast(msg.ifBlank { ctx.getString(R.string.repair_rate_success) })
            },
        )
    }
}

@Composable
private fun RepairOrderCard(
    order: RepairOrder,
    onClick: () -> Unit,
    onDial: () -> Unit,
    onCancel: () -> Unit,
    onRate: () -> Unit,
) {
    MintCard(
        modifier = Modifier.mintClickable(role = Role.Button, onClick = onClick),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = order.smallName.ifBlank { stringResource(R.string.repair_title) },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (order.statusName.isNotBlank()) {
                    RepairStatusBadge(text = order.statusName, active = order.isActive)
                }
            }
            val loc =
                listOf(order.buildingName, order.address)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
            if (loc.isNotBlank()) {
                Text(
                    text = loc,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (order.content.isNotBlank()) {
                Text(
                    text = order.content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (order.dateCreated.isNotBlank()) {
                Text(
                    text = order.dateCreated,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val hasWorker = order.workerName.isNotBlank() || order.workerPhone.isNotBlank()
            if (hasWorker || order.canCancel || order.canRate) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (hasWorker) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text =
                                    listOf(order.workerName, order.workerPhone)
                                        .filter { it.isNotBlank() }
                                        .joinToString(" · "),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f, fill = false),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (order.workerPhone.isNotBlank()) {
                                IconButton(
                                    onClick = onDial,
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.Call,
                                        contentDescription = stringResource(R.string.repair_dial_worker),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    if (order.canCancel) {
                        TextButton(onClick = onCancel) {
                            Text(stringResource(R.string.repair_cancel_action))
                        }
                    }
                    if (order.canRate) {
                        TextButton(onClick = onRate) {
                            Text(stringResource(R.string.repair_rate_action))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RepairStatusBadge(
    text: String,
    active: Boolean,
) {
    val bg =
        if (active) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        }
    val fg =
        if (active) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
    Box(
        modifier =
            Modifier
                .clip(CircleShape)
                .background(bg)
                .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun RepairOrderDetailSheet(
    order: RepairOrder,
    onDismiss: () -> Unit,
    onDial: () -> Unit,
    onRepeat: () -> Unit,
    onCancel: () -> Unit,
    onRate: () -> Unit,
) {
    val app = LocalApp.current
    var detail by remember(order.id) { mutableStateOf<RepairOrderDetail?>(null) }
    var loading by remember(order.id) { mutableStateOf(true) }

    LaunchedEffect(order.id) {
        loading = true
        detail = app.repair.fetchOrderDetail(order.id).getOrNull()
        loading = false
    }

    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = detail?.repairProject?.ifBlank { order.smallName } ?: order.smallName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (order.statusName.isNotBlank()) {
                    RepairStatusBadge(text = order.statusName, active = order.isActive)
                }
            }

            val addressText =
                detail?.repairAddress?.takeIf { it.isNotBlank() }
                    ?: listOf(order.schoolName, order.buildingName, order.address)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
            if (addressText.isNotBlank()) {
                RepairDetailRow(stringResource(R.string.repair_detail_address), addressText)
            }
            val timeText = detail?.repairTime?.takeIf { it.isNotBlank() } ?: order.dateCreated
            if (timeText.isNotBlank()) {
                RepairDetailRow(stringResource(R.string.repair_detail_time), timeText)
            }
            val phoneText = detail?.repairPhone?.takeIf { it.isNotBlank() } ?: order.phone
            if (phoneText.isNotBlank()) {
                RepairDetailRow(stringResource(R.string.repair_detail_phone), phoneText)
            }
            val contentText = detail?.repairContent?.takeIf { it.isNotBlank() } ?: order.content
            if (contentText.isNotBlank()) {
                RepairDetailRow(stringResource(R.string.repair_detail_content), contentText)
            }
            if (order.workerName.isNotBlank() || order.workerPhone.isNotBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.repair_detail_worker),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text =
                            listOf(order.workerName, order.workerPhone)
                                .filter { it.isNotBlank() }
                                .joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    if (order.workerPhone.isNotBlank()) {
                        FilledTonalButton(onClick = onDial) {
                            Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(4.dp))
                            Text(stringResource(R.string.repair_dial_worker))
                        }
                    }
                }
            }

            if (loading) {
                Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                }
            } else {
                val photos = detail?.photoUrls.orEmpty()
                if (photos.isNotEmpty()) {
                    SectionLabel(stringResource(R.string.repair_detail_photos))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(photos, key = { it }) { url ->
                            RemotePhotoThumb(url)
                        }
                    }
                }
                val timeline = detail?.timeline.orEmpty()
                if (timeline.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    SectionLabel(stringResource(R.string.repair_detail_timeline))
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        timeline.forEachIndexed { idx, node ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .padding(top = 6.dp)
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (idx == 0) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.outlineVariant
                                                },
                                            ),
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = node.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (idx == 0) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                    if (node.time.isNotBlank()) {
                                        Text(
                                            text = node.time,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    node.details.forEach { field ->
                                        Text(
                                            text = "${field.label}: ${field.value}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onRepeat,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.repair_repeat_action))
                }
                if (order.canCancel) {
                    TextButton(
                        onClick = onCancel,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.repair_cancel_action))
                    }
                }
                if (order.canRate) {
                    Button(
                        onClick = onRate,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.repair_rate_action))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun RemotePhotoThumb(url: String) {
    val bmp by produceState<ImageBitmap?>(initialValue = null, url) {
        value = fetchRemoteBitmap(url)
    }
    Box(
        modifier =
            Modifier
                .size(84.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp!!,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                Icons.Rounded.ImageIcon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@Composable
private fun RepairDetailRow(
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun RepairRatingSheet(
    order: RepairOrder,
    onDismiss: () -> Unit,
    onSubmitted: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val app = LocalApp.current
    val scope = rememberCoroutineScope()

    var stars by remember(order.id) { mutableIntStateOf(5) }
    var memo by remember(order.id) { mutableStateOf("") }
    var existingRatings by remember(order.id) { mutableStateOf<List<RepairRating>>(emptyList()) }
    var submitting by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(order.id) {
        existingRatings = app.repair.fetchRatings(order.id).getOrDefault(emptyList())
    }

    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.repair_rate_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (existingRatings.isNotEmpty()) {
                val first = existingRatings.first()
                MintCard {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.repair_rate_existing_stars, first.stars),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        if (first.content.isNotBlank()) {
                            Text(
                                text = first.content,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                (1..5).forEach { value ->
                    IconButton(onClick = { stars = value }) {
                        Icon(
                            Icons.Rounded.Star,
                            contentDescription = stringResource(R.string.repair_rate_star_desc, value),
                            tint =
                                if (value <= stars) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                },
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }
            }
            TonalField(
                label = stringResource(R.string.repair_rate_memo_label),
                value = memo,
                onChange = { memo = it.take(RepairConstants.MAX_RATING_MEMO_LENGTH) },
                singleLine = false,
                minLines = 3,
                placeholder = stringResource(R.string.repair_rate_memo_placeholder),
            )
            errorMsg?.let { err ->
                Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Button(
                enabled = !submitting,
                onClick = {
                    scope.launch {
                        submitting = true
                        errorMsg = null
                        app.repair
                            .submitRating(
                                orderId = order.id,
                                num = order.num,
                                stars = stars,
                                memo = memo.trim(),
                            ).onSuccess { msg ->
                                onSubmitted(msg)
                            }.onFailure { err ->
                                errorMsg = err.message ?: ctx.getString(R.string.repair_action_failed)
                            }
                        submitting = false
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(
                    stringResource(
                        if (submitting) R.string.repair_submitting else R.string.repair_rate_submit,
                    ),
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun RepairQuickSubmitSheet(
    prefs: RepairQuickDraftPrefs,
    savedPhone: String,
    orders: List<RepairOrder>,
    schools: List<RepairSchool>,
    buildingsBySchool: Map<String, List<RepairBuilding>>,
    faultCategories: List<RepairCategoryGroup>,
    seed: RepairSubmitSeed?,
    onDismiss: () -> Unit,
    onSavePrefs: (RepairQuickDraftPrefs, String) -> Unit,
    onSubmitted: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val app = LocalApp.current
    val scope = rememberCoroutineScope()

    val activePreset =
        remember(prefs) {
            prefs.presets.firstOrNull { it.id == prefs.activePresetId } ?: prefs.presets.firstOrNull()
        }

    var selectedPresetId by remember { mutableStateOf(if (seed != null) null else activePreset?.id) }
    var editingLocation by remember { mutableStateOf(activePreset == null || seed != null) }

    var schoolId by remember { mutableStateOf(if (seed != null) "" else activePreset?.schoolId.orEmpty()) }
    var schoolName by remember { mutableStateOf(seed?.schoolName ?: activePreset?.schoolName.orEmpty()) }
    var buildingId by remember { mutableStateOf(if (seed != null) "" else activePreset?.buildingId.orEmpty()) }
    var buildingName by remember { mutableStateOf(seed?.buildingName ?: activePreset?.buildingName.orEmpty()) }
    var address by remember { mutableStateOf(seed?.address ?: activePreset?.address.orEmpty()) }
    var phone by remember { mutableStateOf(seed?.phone?.ifBlank { savedPhone } ?: savedPhone) }
    var presetLabel by remember { mutableStateOf(if (seed != null) "" else activePreset?.label.orEmpty()) }
    var acBrand by remember { mutableStateOf(seed?.acBrand?.ifBlank { activePreset?.defaultAcBrand.orEmpty() } ?: activePreset?.defaultAcBrand.orEmpty()) }

    var selectedFaultId by remember { mutableStateOf("") }
    var showAllFaults by remember { mutableStateOf(false) }
    var selectedCategoryName by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    var onTime by remember { mutableStateOf("") }

    val uploadedPhotos = remember { mutableStateListOf<UploadedRepairPhoto>() }
    var uploadingPhoto by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var loadingMeta by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var coldBackfilled by remember { mutableStateOf(false) }

    val quickFaultHints =
        stringResource(R.string.repair_quick_fault_hints)
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    val quickFaults =
        remember(faultCategories, prefs.recentFaultIds, quickFaultHints) {
            pickQuickFaultTypes(faultCategories, prefs.recentFaultIds, quickFaultHints)
        }
    val allFaults = remember(faultCategories) { faultCategories.flatMap { it.items } }
    val selectedFault = remember(allFaults, selectedFaultId) { allFaults.firstOrNull { it.id == selectedFaultId } }
    val buildings = remember(buildingsBySchool, schoolId) { buildingsBySchool[schoolId].orEmpty() }

    DisposableEffect(Unit) {
        onDispose { app.repair.resetPendingPhotos() }
    }

    // 拉取校区与故障类别字典
    LaunchedEffect(Unit) {
        loadingMeta = true
        app.repair.fetchSchools()
        app.repair.fetchFaultTypes()
        loadingMeta = false
    }

    // 选中校区后拉取该校区楼宇
    LaunchedEffect(schoolId) {
        if (schoolId.isNotBlank() && buildingsBySchool[schoolId].isNullOrEmpty()) {
            app.repair.fetchBuildings(schoolId)
        }
    }

    // 首次冷启动自动回填：无本地预设时从最新历史报修单自动带出地点、手机号与空调品牌
    LaunchedEffect(schools, orders, seed) {
        if (coldBackfilled) return@LaunchedEffect
        val sourceOrder =
            if (seed == null && prefs.presets.isEmpty()) {
                orders.firstOrNull { it.schoolName.isNotBlank() || it.buildingName.isNotBlank() || it.address.isNotBlank() }
            } else {
                null
            }
        val targetSchoolName = seed?.schoolName?.ifBlank { null } ?: sourceOrder?.schoolName?.ifBlank { null }
        val targetBuildingName = seed?.buildingName?.ifBlank { null } ?: sourceOrder?.buildingName?.ifBlank { null }
        val targetAddress = seed?.address?.ifBlank { null } ?: sourceOrder?.address?.ifBlank { null }
        val targetPhone = seed?.phone?.ifBlank { null } ?: sourceOrder?.phone?.ifBlank { null }

        if (sourceOrder != null || seed != null) {
            if (address.isBlank() && !targetAddress.isNullOrBlank()) address = targetAddress
            if (phone.isBlank() && !targetPhone.isNullOrBlank()) phone = targetPhone
            if (acBrand.isBlank() && sourceOrder != null) {
                acBrand = sniffAcBrandFromContent(sourceOrder.content)
            }
            if (schoolId.isBlank() && !targetSchoolName.isNullOrBlank() && schools.isNotEmpty()) {
                val matchedSchool =
                    schools.firstOrNull { it.name == targetSchoolName }
                        ?: schools.firstOrNull { it.name.contains(targetSchoolName) || targetSchoolName.contains(it.name) }
                if (matchedSchool != null) {
                    schoolId = matchedSchool.id
                    schoolName = matchedSchool.name
                }
            }
            if (buildingName.isBlank() && !targetBuildingName.isNullOrBlank()) {
                buildingName = targetBuildingName
            }
            if (schools.isNotEmpty()) {
                coldBackfilled = true
            }
        }
    }

    // 当楼宇字典加载完成后，若仅有 buildingName（冷启动回填或再次报修），自动反查 buildingId
    LaunchedEffect(buildings, buildingName) {
        if (buildingId.isBlank() && buildingName.isNotBlank() && buildings.isNotEmpty()) {
            val matched =
                buildings.firstOrNull { it.name == buildingName }
                    ?: buildings.firstOrNull { it.name.contains(buildingName) || buildingName.contains(it.name) }
            if (matched != null) {
                buildingId = matched.id
                buildingName = matched.name
            }
        }
    }

    // 再次报修时自动按 smallName 匹配故障小类
    LaunchedEffect(allFaults, seed) {
        val targetFaultName = seed?.faultName?.trim().orEmpty()
        if (selectedFaultId.isBlank() && targetFaultName.isNotBlank() && allFaults.isNotEmpty()) {
            val matched =
                allFaults.firstOrNull { it.name == targetFaultName }
                    ?: allFaults.firstOrNull { it.name.contains(targetFaultName) || targetFaultName.contains(it.name) }
            if (matched != null) selectedFaultId = matched.id
        }
    }

    val photoPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri == null || uploadedPhotos.size >= RepairConstants.MAX_PHOTOS) return@rememberLauncherForActivityResult
            scope.launch {
                uploadingPhoto = true
                errorMsg = null
                val compressed = compressUriToJpeg(ctx, uri)
                if (compressed == null) {
                    errorMsg = ctx.getString(R.string.repair_photo_read_failed)
                } else {
                    val (bytes, preview) = compressed
                    app.repair
                        .uploadPhoto(bytes)
                        .onSuccess { serverIndex ->
                            uploadedPhotos.add(UploadedRepairPhoto(serverIndex = serverIndex, preview = preview))
                        }.onFailure { err ->
                            errorMsg = err.message ?: ctx.getString(R.string.repair_photo_upload_failed)
                        }
                }
                uploadingPhoto = false
            }
        }

    fun applyPreset(preset: RepairLocationPreset) {
        selectedPresetId = preset.id
        schoolId = preset.schoolId
        schoolName = preset.schoolName
        buildingId = preset.buildingId
        buildingName = preset.buildingName
        address = preset.address
        presetLabel = preset.label
        if (preset.defaultAcBrand.isNotBlank()) {
            acBrand = preset.defaultAcBrand
        }
        editingLocation = false
    }

    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.repair_submit_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            if (loadingMeta) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().clip(CircleShape))
            }

            // 1. 多地点预设胶囊 + 可折叠地点摘要卡
            if (prefs.presets.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    prefs.presets.forEach { preset ->
                        ChipPill(
                            label = preset.label.ifBlank { "${preset.buildingName} ${preset.address}".trim() },
                            on = selectedPresetId == preset.id,
                            onClick = { applyPreset(preset) },
                        )
                    }
                    ChipPill(
                        label = stringResource(R.string.repair_preset_add),
                        on = null,
                        onClick = {
                            selectedPresetId = null
                            schoolId = ""
                            schoolName = ""
                            buildingId = ""
                            buildingName = ""
                            address = ""
                            presetLabel = ""
                            editingLocation = true
                        },
                    )
                }
            }

            val hasReadyLocation = schoolId.isNotBlank() && buildingId.isNotBlank() && address.isNotBlank() && phone.isNotBlank()
            if (hasReadyLocation && !editingLocation) {
                MintCard(
                    modifier = Modifier.mintClickable(role = Role.Button) { editingLocation = true },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Place,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = listOf(buildingName, address).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = listOf(schoolName, maskPhoneNumber(phone)).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            Icons.Rounded.Edit,
                            contentDescription = stringResource(R.string.repair_edit_location),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            AnimatedVisibility(visible = editingLocation || !hasReadyLocation) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        SectionLabel(stringResource(R.string.repair_location_section))
                        val deletingPreset = prefs.presets.firstOrNull { it.id == selectedPresetId }
                        if (deletingPreset != null) {
                            TextButton(
                                onClick = {
                                    val remaining = prefs.presets.filterNot { it.id == deletingPreset.id }
                                    val nextActive = remaining.firstOrNull()
                                    onSavePrefs(
                                        prefs.copy(presets = remaining, activePresetId = nextActive?.id),
                                        phone,
                                    )
                                    if (nextActive != null) {
                                        applyPreset(nextActive)
                                    } else {
                                        selectedPresetId = null
                                        schoolId = ""
                                        schoolName = ""
                                        buildingId = ""
                                        buildingName = ""
                                        address = ""
                                        presetLabel = ""
                                    }
                                },
                            ) {
                                Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(4.dp))
                                Text(stringResource(R.string.repair_preset_delete))
                            }
                        }
                    }

                    if (schools.isNotEmpty()) {
                        Text(
                            stringResource(R.string.repair_school_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        ChipChoice(
                            options = schools.map { it.id to it.name },
                            selected = schoolId,
                            onSelect = { nextId ->
                                if (nextId != schoolId) {
                                    schoolId = nextId
                                    schoolName = schools.firstOrNull { it.id == nextId }?.name.orEmpty()
                                    buildingId = ""
                                    buildingName = ""
                                }
                            },
                        )
                    }

                    if (schoolId.isNotBlank()) {
                        Text(
                            stringResource(R.string.repair_building_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (buildings.isEmpty()) {
                            Text(
                                stringResource(R.string.repair_loading_buildings),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            ChipChoice(
                                options = buildings.map { it.id to it.name },
                                selected = buildingId,
                                onSelect = { nextId ->
                                    buildingId = nextId
                                    buildingName = buildings.firstOrNull { it.id == nextId }?.name.orEmpty()
                                },
                            )
                        }
                    }

                    TonalField(
                        label = stringResource(R.string.repair_address_label),
                        value = address,
                        onChange = { address = it.take(RepairConstants.MAX_ADDRESS_LENGTH) },
                        placeholder = stringResource(R.string.repair_address_placeholder),
                    )
                    TonalField(
                        label = stringResource(R.string.repair_phone_label),
                        value = phone,
                        onChange = { phone = it.take(RepairConstants.MAX_PHONE_LENGTH) },
                        number = true,
                        placeholder = stringResource(R.string.repair_phone_placeholder),
                    )
                    TonalField(
                        label = stringResource(R.string.repair_preset_name_label),
                        value = presetLabel,
                        onChange = { presetLabel = it.take(24) },
                        placeholder = stringResource(R.string.repair_preset_name_placeholder),
                    )
                }
            }

            // 2. 故障类型：6 个高频快捷胶囊 + 全部两级选择
            SectionLabel(stringResource(R.string.repair_fault_section))
            if (quickFaults.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    quickFaults.forEach { fault ->
                        ChipPill(
                            label = fault.name,
                            on = selectedFaultId == fault.id,
                            onClick = { selectedFaultId = fault.id },
                        )
                    }
                    ChipPill(
                        label =
                            stringResource(
                                if (showAllFaults) R.string.repair_fault_collapse_all else R.string.repair_fault_show_all,
                            ),
                        on = null,
                        onClick = {
                            showAllFaults = !showAllFaults
                            if (showAllFaults && selectedCategoryName.isBlank()) {
                                selectedCategoryName = faultCategories.firstOrNull()?.largeName.orEmpty()
                            }
                        },
                    )
                }
            }

            if (selectedFault != null && quickFaults.none { it.id == selectedFault.id }) {
                Text(
                    text = stringResource(R.string.repair_selected_fault_hint, selectedFault.largeName, selectedFault.name),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            AnimatedVisibility(visible = showAllFaults && faultCategories.isNotEmpty()) {
                MintCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ChipChoice(
                            options = faultCategories.map { it.largeName to it.largeName },
                            selected = selectedCategoryName,
                            onSelect = { selectedCategoryName = it },
                        )
                        val group = faultCategories.firstOrNull { it.largeName == selectedCategoryName } ?: faultCategories.first()
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        ChipChoice(
                            options = group.items.map { it.id to it.name },
                            selected = selectedFaultId,
                            onSelect = { nextId ->
                                selectedFaultId = nextId
                                showAllFaults = false
                            },
                        )
                    }
                }
            }

            // 3. 空调故障（lbs323）自动联动空调品牌
            AnimatedVisibility(visible = selectedFault?.requiresAcBrand == true) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel(stringResource(R.string.repair_ac_brand_label))
                    ChipChoice(
                        options = RepairConstants.AC_BRANDS.map { it to it },
                        selected = acBrand,
                        onSelect = { acBrand = it },
                    )
                }
            }

            // 4. 故障描述 + 预约上门时间（可选）
            TonalField(
                label = stringResource(R.string.repair_content_label),
                value = content,
                onChange = { content = it.take(RepairConstants.MAX_CONTENT_LENGTH) },
                singleLine = false,
                minLines = 3,
                placeholder = stringResource(R.string.repair_content_placeholder),
            )
            TonalField(
                label = stringResource(R.string.repair_ontime_label),
                value = onTime,
                onChange = { onTime = it.take(40) },
                placeholder = stringResource(R.string.repair_ontime_placeholder),
            )

            // 5. 可选故障附图（最多 6 张）
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                SectionLabel(
                    stringResource(R.string.repair_photos_section, uploadedPhotos.size, RepairConstants.MAX_PHOTOS),
                )
                if (uploadedPhotos.size < RepairConstants.MAX_PHOTOS) {
                    TextButton(
                        enabled = !uploadingPhoto && !submitting,
                        onClick = {
                            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text(
                            stringResource(
                                if (uploadingPhoto) R.string.repair_photo_uploading else R.string.repair_photo_add,
                            ),
                        )
                    }
                }
            }
            if (uploadedPhotos.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(uploadedPhotos, key = { it.serverIndex }) { item ->
                        Box(
                            modifier =
                                Modifier
                                    .size(76.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                        ) {
                            if (item.preview != null) {
                                Image(
                                    bitmap = item.preview,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Box(
                                modifier =
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f))
                                        .mintClickable(role = Role.Button) {
                                            scope.launch {
                                                app.repair.deletePhoto(item.serverIndex).onSuccess {
                                                    uploadedPhotos.removeAll { it.serverIndex == item.serverIndex }
                                                }
                                            }
                                        },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.repair_photo_remove),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                }
            }

            errorMsg?.let { err ->
                Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            val needAcBrand = selectedFault?.requiresAcBrand == true
            Button(
                enabled = !submitting && !uploadingPhoto,
                onClick = {
                    val cleanAddress = address.trim()
                    val cleanPhone = phone.trim()
                    val cleanContent = content.trim()
                    when {
                        schoolId.isBlank() || buildingId.isBlank() || cleanAddress.isBlank() -> {
                            editingLocation = true
                            errorMsg = ctx.getString(R.string.repair_err_location_required)
                        }

                        cleanPhone.isBlank() -> {
                            editingLocation = true
                            errorMsg = ctx.getString(R.string.repair_err_phone_required)
                        }

                        selectedFaultId.isBlank() -> {
                            errorMsg = ctx.getString(R.string.repair_err_fault_required)
                        }

                        needAcBrand && acBrand.isBlank() -> {
                            errorMsg = ctx.getString(R.string.repair_err_ac_brand_required)
                        }

                        cleanContent.isBlank() -> {
                            errorMsg = ctx.getString(R.string.repair_err_content_required)
                        }

                        else -> {
                            scope.launch {
                                submitting = true
                                errorMsg = null
                                val req =
                                    RepairSubmitRequest(
                                        schoolId = schoolId,
                                        buildingId = buildingId,
                                        wxType = selectedFaultId,
                                        address = cleanAddress,
                                        phone = cleanPhone,
                                        content = cleanContent,
                                        ktBrand = if (needAcBrand) acBrand else "",
                                        onTime = onTime.trim(),
                                    )
                                app.repair
                                    .submitRepair(req)
                                    .onSuccess { msg ->
                                        val nextPrefs =
                                            upsertRepairPrefsOnSubmit(
                                                current = prefs,
                                                schoolId = schoolId,
                                                schoolName = schoolName,
                                                buildingId = buildingId,
                                                buildingName = buildingName,
                                                address = cleanAddress,
                                                faultId = selectedFaultId,
                                                acBrand = if (needAcBrand) acBrand else "",
                                                presetLabel = presetLabel,
                                                editingPresetId = selectedPresetId,
                                            )
                                        onSavePrefs(nextPrefs, cleanPhone)
                                        uploadedPhotos.clear()
                                        app.repair.resetPendingPhotos()
                                        onSubmitted(msg)
                                    }.onFailure { err ->
                                        errorMsg = err.message ?: ctx.getString(R.string.repair_action_failed)
                                    }
                                submitting = false
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(
                    stringResource(
                        if (submitting) R.string.repair_submitting else R.string.repair_submit_action,
                    ),
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
