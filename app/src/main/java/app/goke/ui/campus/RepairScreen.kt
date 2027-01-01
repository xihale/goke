package app.goke.ui.campus

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.scale
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.core.net.HttpUrlConnectionHelpers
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
import app.goke.ui.OnJxfwAuthReturn
import app.goke.ui.Route
import app.goke.ui.components.AnimatedErrorBanner
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.components.CopyErrorButton
import app.goke.ui.components.DiscardChangesDialog
import app.goke.ui.components.EmptyState
import app.goke.ui.components.ErrorMessageMapper
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.FlatOptionGroup
import app.goke.ui.components.FlatOptionRow
import app.goke.ui.components.InlineTabItem
import app.goke.ui.components.InlineTabStrip
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintContentSwap
import app.goke.ui.components.MintErrorBanner
import app.goke.ui.components.MintLinearProgressIndicator
import app.goke.ui.components.MintProgressIndicator
import app.goke.ui.components.MintScreen
import app.goke.ui.components.MintSearchBar
import app.goke.ui.components.NavRow
import app.goke.ui.components.RepairProfileFormSnapshot
import app.goke.ui.components.SectionLabel
import app.goke.ui.components.TonalField
import app.goke.ui.components.expressiveItemShape
import app.goke.ui.components.isRepairProfileDraftDirty
import app.goke.ui.components.isRepairQuickSubmitDirty
import app.goke.ui.components.mintAnimateItem
import app.goke.ui.components.mintClickable
import app.goke.ui.theme.LocalThemeScope
import app.goke.ui.theme.MintTheme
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
private const val REMOTE_PHOTO_MAX_BYTES = 5 * 1024 * 1024
private const val REMOTE_PHOTO_MAX_EDGE_PX = 1080
private const val REMOTE_BITMAP_CACHE_MAX_BYTES = 4 * 1024 * 1024
private const val REPAIR_WEB_PORTAL_URL = "http://hqgl.gdut.edu.cn/wechat/"

private data class CachedRemoteBitmap(
    val image: ImageBitmap,
    val byteCount: Int,
)

private val remoteBitmapCache =
    object : LruCache<String, CachedRemoteBitmap>(REMOTE_BITMAP_CACHE_MAX_BYTES) {
        override fun sizeOf(
            key: String,
            value: CachedRemoteBitmap,
        ): Int = value.byteCount.coerceAtLeast(1)
    }

/** 清空报修远程照片内存缓存（供 `onTrimMemory` 等场景回收）。 */
fun clearRepairBitmapCache() {
    remoteBitmapCache.evictAll()
}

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

internal sealed interface RepairSheetLoadState {
    data object Idle : RepairSheetLoadState

    data object Loading : RepairSheetLoadState

    data object Ready : RepairSheetLoadState

    data class AuthRequired(
        val message: String? = null,
    ) : RepairSheetLoadState

    data class Error(
        val message: String,
    ) : RepairSheetLoadState
}

internal fun needsRepairSessionForProfileEdit(
    sessionAuthenticated: Boolean,
    cachedSchools: List<RepairSchool>,
    cachedBuildingsBySchool: Map<String, List<RepairBuilding>>,
    editingPreset: RepairLocationPreset?,
): Boolean {
    if (sessionAuthenticated) return false
    if (cachedSchools.isEmpty()) return true
    if (editingPreset != null && cachedBuildingsBySchool[editingPreset.schoolId].isNullOrEmpty()) {
        return true
    }
    return false
}

internal fun resolveRepairResourcePreloadState(
    hasCachedData: Boolean,
    sessionAuthenticated: Boolean,
    hasPendingConsent: Boolean,
): RepairSheetLoadState =
    when {
        hasCachedData -> RepairSheetLoadState.Ready
        sessionAuthenticated || hasPendingConsent -> RepairSheetLoadState.Loading
        else -> RepairSheetLoadState.AuthRequired()
    }

internal fun resolveRepairResourceFetchResult(
    succeeded: Boolean,
    sessionAuthenticated: Boolean,
    mappedErrorMessage: String = "",
    suggestsRelogin: Boolean = false,
): RepairSheetLoadState =
    when {
        succeeded -> {
            RepairSheetLoadState.Ready
        }

        !sessionAuthenticated || suggestsRelogin -> {
            RepairSheetLoadState.AuthRequired(message = mappedErrorMessage.ifBlank { null })
        }

        else -> {
            RepairSheetLoadState.Error(message = mappedErrorMessage)
        }
    }

internal suspend fun <T> loadRepairSheetResource(
    hasCachedData: Boolean,
    sessionAuthenticated: Boolean = false,
    isSessionAuthenticated: () -> Boolean,
    hasPendingConsent: Boolean,
    onStateChange: (RepairSheetLoadState) -> Unit,
    onSessionChanged: () -> Unit,
    fetch: suspend () -> Result<T>,
    mapError: (Throwable) -> String,
    onSuccessValue: (T) -> Unit = {},
) {
    val preload =
        resolveRepairResourcePreloadState(
            hasCachedData = hasCachedData,
            sessionAuthenticated = sessionAuthenticated || isSessionAuthenticated(),
            hasPendingConsent = hasPendingConsent,
        )
    onStateChange(preload)
    if (preload != RepairSheetLoadState.Loading) return
    fetch()
        .onSuccess { loaded ->
            onSuccessValue(loaded)
            onSessionChanged()
            onStateChange(RepairSheetLoadState.Ready)
        }.onFailure { err ->
            onSessionChanged()
            val mapped = mapError(err)
            onStateChange(
                resolveRepairResourceFetchResult(
                    succeeded = false,
                    sessionAuthenticated = isSessionAuthenticated(),
                    mappedErrorMessage = mapped,
                    suggestsRelogin = ErrorMessageMapper.suggestsRelogin(mapped),
                ),
            )
        }
}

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

private fun upsertRepairLocationPreset(
    current: RepairQuickDraftPrefs,
    schoolId: String,
    schoolName: String,
    buildingId: String,
    buildingName: String,
    address: String,
    acBrand: String,
    preserveExistingAcBrand: Boolean,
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
    val trimmedBrand = acBrand.trim()
    val effectiveBrand =
        if (preserveExistingAcBrand) {
            trimmedBrand.ifBlank { existing?.defaultAcBrand.orEmpty() }
        } else {
            trimmedBrand
        }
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
    return current.copy(
        presets = mergedPresets,
        activePresetId = nextPreset.id,
    )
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
    val updated =
        upsertRepairLocationPreset(
            current = current,
            schoolId = schoolId,
            schoolName = schoolName,
            buildingId = buildingId,
            buildingName = buildingName,
            address = address,
            acBrand = acBrand,
            preserveExistingAcBrand = true,
            presetLabel = presetLabel,
            editingPresetId = editingPresetId,
            nowMs = nowMs,
        )
    val mergedFaults =
        (listOf(faultId) + current.recentFaultIds.filterNot { it == faultId })
            .filter { it.isNotBlank() }
            .take(MAX_RECENT_FAULTS)
    return updated.copy(recentFaultIds = mergedFaults)
}

internal fun upsertRepairProfile(
    current: RepairQuickDraftPrefs,
    schoolId: String,
    schoolName: String,
    buildingId: String,
    buildingName: String,
    address: String,
    defaultAcBrand: String,
    presetLabel: String = "",
    editingPresetId: String? = null,
    nowMs: Long = System.currentTimeMillis(),
): RepairQuickDraftPrefs =
    upsertRepairLocationPreset(
        current = current,
        schoolId = schoolId,
        schoolName = schoolName,
        buildingId = buildingId,
        buildingName = buildingName,
        address = address,
        acBrand = defaultAcBrand,
        preserveExistingAcBrand = false,
        presetLabel = presetLabel,
        editingPresetId = editingPresetId,
        nowMs = nowMs,
    )

internal fun filterRepairBuildings(
    buildings: List<RepairBuilding>,
    query: String,
): List<RepairBuilding> {
    val q = query.trim()
    if (q.isEmpty()) return buildings
    return buildings.filter { it.name.contains(q, ignoreCase = true) }
}

internal fun filterRepairFaults(
    categories: List<RepairCategoryGroup>,
    query: String,
): List<RepairFaultType> {
    val q = query.trim()
    if (q.isEmpty()) return emptyList()
    return categories
        .asSequence()
        .flatMap { it.items.asSequence() }
        .filter { it.name.contains(q, ignoreCase = true) || it.largeName.contains(q, ignoreCase = true) }
        .toList()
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
                    rotated.scale(w, h).also {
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

internal fun fetchRemotePhotoBytes(
    urlString: String,
    maxBytes: Int = REMOTE_PHOTO_MAX_BYTES,
): ByteArray? =
    runCatching {
        val conn =
            (URL(urlString).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 10_000
            }
        var responseCode = -1
        var streamConsumed = false
        var shouldDisconnect = false
        try {
            responseCode = conn.responseCode
            if (responseCode !in 200..299) return@runCatching null
            val contentLength = conn.contentLengthLong
            if (contentLength > maxBytes) {
                shouldDisconnect = true
                return@runCatching null
            }
            conn.inputStream.use { stream ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val n = stream.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) {
                        shouldDisconnect = true
                        return@use null
                    }
                    out.write(buf, 0, n)
                }
                streamConsumed = true
                out.toByteArray()
            }
        } catch (e: Throwable) {
            shouldDisconnect = true
            throw e
        } finally {
            if (shouldDisconnect || (!streamConsumed && responseCode <= 0)) {
                conn.disconnect()
            } else if (!streamConsumed) {
                HttpUrlConnectionHelpers.drainAndClose(conn, responseCode)
            }
        }
    }.getOrNull()

private suspend fun fetchRemoteBitmap(urlString: String): ImageBitmap? =
    withContext(Dispatchers.IO) {
        remoteBitmapCache.get(urlString)?.image?.let { return@withContext it }
        val bytes = fetchRemotePhotoBytes(urlString) ?: return@withContext null
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            var sampleSize = 1
            val longest = max(bounds.outWidth, bounds.outHeight)
            while (longest / (sampleSize * 2) > REMOTE_PHOTO_MAX_EDGE_PX) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return@runCatching null
            val image = bitmap.asImageBitmap()
            val entry = CachedRemoteBitmap(image = image, byteCount = bitmap.allocationByteCount)
            if (entry.byteCount <= REMOTE_BITMAP_CACHE_MAX_BYTES) {
                remoteBitmapCache.put(urlString, entry)
            }
            image
        }.getOrNull()
    }

private fun dialPhone(
    context: Context,
    phone: String,
) {
    val clean = phone.trim()
    if (clean.isEmpty()) return
    val intent = Intent(Intent.ACTION_DIAL, "tel:$clean".toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

private fun openRepairWebPortal(context: Context) {
    val intent = Intent(Intent.ACTION_VIEW, REPAIR_WEB_PORTAL_URL.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

/** 总务报修（极速自动记忆报修 + 我的报修单 + 时间线 + 取消/评价）页面。仅在前台主动进入时请求后勤系统。 */
@Composable
fun RepairScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val app = LocalApp.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()

    val jxfwState by app.jxfw.state.collectAsStateWithLifecycle()
    val repairState by app.repair.state.collectAsStateWithLifecycle()
    val settings by app.settings.flow.collectAsStateWithLifecycle()

    var showSubmitSheet by remember { mutableStateOf(false) }
    var showProfilesSheet by remember { mutableStateOf(false) }
    var showProfileEditor by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<RepairLocationPreset?>(null) }
    var pendingDeleteProfile by remember { mutableStateOf<RepairLocationPreset?>(null) }
    var returnToSubmitAfterProfile by remember { mutableStateOf(false) }
    var submitSeed by remember { mutableStateOf<RepairSubmitSeed?>(null) }
    var detailOrder by remember { mutableStateOf<RepairOrder?>(null) }
    var cancelTarget by remember { mutableStateOf<RepairOrder?>(null) }
    var rateTarget by remember { mutableStateOf<RepairOrder?>(null) }
    var showCleartextConsentDialog by remember { mutableStateOf(false) }
    var pendingConsentedAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var sessionAuthenticated by remember { mutableStateOf(app.repair.isSessionAuthenticated) }
    var hasPendingCleartextConsent by remember { mutableStateOf(false) }

    val isBusy = repairState.phase == RepairPhase.LOADING || repairState.phase == RepairPhase.SUBMITTING
    val locallyCompletedIds = settings.repairDraftPrefs.locallyCompletedOrderIds

    fun syncSessionState() {
        sessionAuthenticated = app.repair.isSessionAuthenticated
        hasPendingCleartextConsent = false
    }

    LaunchedEffect(repairState.phase, repairState.lastSyncAt, repairState.message) {
        sessionAuthenticated = app.repair.isSessionAuthenticated
    }

    fun requireCleartextSessionThen(action: () -> Unit) {
        if (app.repair.isSessionAuthenticated) {
            sessionAuthenticated = true
            action()
        } else {
            pendingConsentedAction = action
            showCleartextConsentDialog = true
        }
    }

    fun openNewRepairFlow() {
        submitSeed = null
        if (settings.repairDraftPrefs.presets.isEmpty()) {
            editingProfile = null
            returnToSubmitAfterProfile = true
            showProfileEditor = true
        } else {
            showSubmitSheet = true
        }
    }

    fun setOrderLocallyCompleted(
        orderId: Int,
        completed: Boolean,
    ) {
        val key = orderId.toString()
        app.settings.update { cur ->
            val prev = cur.repairDraftPrefs.locallyCompletedOrderIds
            val next = if (completed) prev + key else prev - key
            cur.copy(repairDraftPrefs = cur.repairDraftPrefs.copy(locallyCompletedOrderIds = next))
        }
        actions.feedback(FeedbackEvent.SUCCESS)
        actions.toast(
            resources.getString(
                if (completed) R.string.repair_marked_complete_toast else R.string.repair_restored_active_toast,
            ),
        )
    }

    fun refreshNow(showToast: Boolean) {
        if (!app.repair.isSupported) return
        scope.launch {
            app.repair.clearError()
            app.repair
                .refreshOrders()
                .onSuccess {
                    syncSessionState()
                    if (showToast) {
                        actions.feedback(FeedbackEvent.SUCCESS)
                        actions.toast(resources.getString(R.string.repair_refreshed_toast))
                    }
                }.onFailure {
                    syncSessionState()
                }
        }
    }

    // 仅从本地缓存恢复历史工单，严禁打开页面时静默发起明文 HTTP 登录
    OnJxfwAuthReturn(nav = nav) {
        if (app.repair.isSupported && !isBusy) {
            requireCleartextSessionThen { refreshNow(showToast = false) }
        }
    }

    LaunchedEffect(app.repair.isSupported) {
        if (!app.repair.isSupported) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            app.repair.hydrate()
            app.jxfw.hydrate()
        }
        sessionAuthenticated = app.repair.isSessionAuthenticated
    }

    val activeOrders =
        remember(repairState.orders, locallyCompletedIds) {
            repairState.orders.filter { it.isEffectivelyActive(locallyCompletedIds) }
        }
    val historyOrders =
        remember(repairState.orders, locallyCompletedIds) {
            repairState.orders.filterNot { it.isEffectivelyActive(locallyCompletedIds) }
        }

    MintScreen(
        title = stringResource(R.string.repair_title),
        onBack = onBack,
        actions = {
            if (app.repair.isSupported && jxfwState.loggedIn) {
                IconButton(
                    onClick = { requireCleartextSessionThen { openNewRepairFlow() } },
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.repair_new_action))
                }
            }
        },
        onRefresh =
            if (app.repair.isSupported && jxfwState.loggedIn) {
                { requireCleartextSessionThen { refreshNow(showToast = true) } }
            } else {
                null
            },
        isRefreshing = isBusy,
        refreshContentDescription = stringResource(R.string.repair_refresh_action),
    ) {
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp)
                        .navigationBarsPadding(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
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
                            onAction = { nav.push(Route.Jxfw(returnToCaller = true)) },
                        )
                    }
                } else {
                    item(key = "http_notice") {
                        Text(
                            text = stringResource(R.string.repair_http_notice),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    if (jxfwState.loggedIn) {
                        item(key = "saved_profiles") {
                            val prefs = settings.repairDraftPrefs
                            val activePreset =
                                prefs.presets.firstOrNull { it.id == prefs.activePresetId }
                                    ?: prefs.presets.firstOrNull()
                            val profileTrailing =
                                activePreset?.label?.takeIf { it.isNotBlank() }
                                    ?: activePreset?.address?.takeIf { it.isNotBlank() }
                                    ?: ""
                            ExpressiveGroup(modifier = Modifier.padding(bottom = 8.dp)) {
                                item {
                                    NavRow(
                                        title = stringResource(R.string.repair_profiles_action),
                                        icon = Icons.Rounded.Person,
                                        trailing = profileTrailing,
                                    ) {
                                        returnToSubmitAfterProfile = false
                                        showProfilesSheet = true
                                    }
                                }
                            }
                        }
                    }
                    if (jxfwState.loggedIn && !sessionAuthenticated) {
                        item(key = "cleartext_gate") {
                            MintCard(
                                modifier = mintAnimateItem().padding(bottom = 8.dp),
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = stringResource(R.string.repair_cleartext_offline_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilledTonalButton(
                                            enabled = !isBusy,
                                            onClick = { requireCleartextSessionThen { refreshNow(showToast = true) } },
                                        ) {
                                            Text(stringResource(R.string.repair_connect_action))
                                        }
                                        TextButton(
                                            onClick = { openRepairWebPortal(ctx) },
                                        ) {
                                            Text(stringResource(R.string.repair_open_portal_action))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item(key = "loading") {
                        AnimatedVisibility(
                            visible = isBusy,
                            enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                            exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                            label = "repair-list-loading",
                        ) {
                            MintLinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(CircleShape),
                            )
                        }
                    }
                    item(key = "error") {
                        AnimatedErrorBanner(
                            error = repairState.message?.takeIf { it.isNotBlank() },
                            label = "repair-error-banner",
                        ) { msg ->
                            val mappedMessage = ErrorMessageMapper.mapMessage(msg)
                            val needsRelogin = ErrorMessageMapper.suggestsRelogin(msg)
                            val suggestsSelfCheck = ErrorMessageMapper.suggestsPortalSelfCheck(msg)
                            val showDiagnostics = ErrorMessageMapper.looksTechnical(msg)
                            val extraContext =
                                remember(msg) {
                                    mapOf(
                                        "source" to "Repair",
                                        "raw" to msg,
                                    )
                                }
                            MintErrorBanner(
                                message = mappedMessage,
                                modifier = Modifier.padding(bottom = 8.dp),
                                primaryActionLabel = stringResource(R.string.error_banner_retry),
                                onPrimaryAction = { requireCleartextSessionThen { refreshNow(showToast = true) } },
                                primaryActionEnabled = !isBusy,
                                secondaryActionLabel = if (needsRelogin) stringResource(R.string.error_banner_relogin) else null,
                                onSecondaryAction = if (needsRelogin) ({ nav.push(Route.Jxfw(returnToCaller = true)) }) else null,
                                onPortalSelfCheck =
                                    if (suggestsSelfCheck) {
                                        {
                                            app.portalChecker.requestAutoCheckOnNextOpen()
                                            nav.push(Route.Reliability)
                                        }
                                    } else {
                                        null
                                    },
                                trailingAction =
                                    if (showDiagnostics) {
                                        {
                                            CopyErrorButton(
                                                errorSummary = msg,
                                                extraContext = extraContext,
                                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                            )
                                        }
                                    } else {
                                        null
                                    },
                            )
                        }
                    }
                    if (repairState.orders.isEmpty() && !isBusy) {
                        item(key = "empty") {
                            EmptyState(
                                title = stringResource(R.string.repair_empty_title),
                                hint = stringResource(R.string.repair_empty_hint),
                                icon = Icons.Rounded.Build,
                                actionLabel =
                                    stringResource(
                                        if (sessionAuthenticated) R.string.repair_new_action else R.string.repair_connect_action,
                                    ),
                                onAction = {
                                    if (sessionAuthenticated) {
                                        openNewRepairFlow()
                                    } else {
                                        requireCleartextSessionThen { refreshNow(showToast = true) }
                                    }
                                },
                            )
                        }
                    } else {
                        if (activeOrders.isNotEmpty()) {
                            item(key = "sec_active") {
                                SectionLabel(
                                    stringResource(R.string.repair_section_active),
                                    modifier = Modifier.padding(top = 6.dp, bottom = 4.dp),
                                )
                            }
                            itemsIndexed(activeOrders, key = { _, it -> "order-${it.id}" }) { idx, order ->
                                RepairOrderCard(
                                    order = order,
                                    effectivelyActive = true,
                                    isManuallyCompleted = false,
                                    isAutoCompleted = false,
                                    shape = expressiveItemShape(idx, activeOrders.size),
                                    modifier =
                                        Modifier.animateItem(
                                            fadeInSpec = MintTheme.effects(),
                                            placementSpec = MintTheme.spec(),
                                            fadeOutSpec = MintTheme.fastEffects(),
                                        ),
                                    onClick = { detailOrder = order },
                                    onDial = { dialPhone(ctx, order.workerPhone) },
                                    onMarkComplete = { setOrderLocallyCompleted(order.id, completed = true) },
                                    onCancel = { requireCleartextSessionThen { cancelTarget = order } },
                                    onRate = { requireCleartextSessionThen { rateTarget = order } },
                                )
                            }
                        }
                        if (historyOrders.isNotEmpty()) {
                            item(key = "sec_history") {
                                SectionLabel(
                                    stringResource(R.string.repair_section_history),
                                    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                                )
                            }
                            itemsIndexed(historyOrders, key = { _, it -> "order-${it.id}" }) { idx, order ->
                                val manualDone = order.isActive && order.id.toString() in locallyCompletedIds
                                val autoDone = !manualDone && order.isAutoCompletedByAge()
                                RepairOrderCard(
                                    order = order,
                                    effectivelyActive = false,
                                    isManuallyCompleted = manualDone,
                                    isAutoCompleted = autoDone,
                                    shape = expressiveItemShape(idx, historyOrders.size),
                                    modifier =
                                        Modifier.animateItem(
                                            fadeInSpec = MintTheme.effects(),
                                            placementSpec = MintTheme.spec(),
                                            fadeOutSpec = MintTheme.fastEffects(),
                                        ),
                                    onClick = { detailOrder = order },
                                    onDial = { dialPhone(ctx, order.workerPhone) },
                                    onMarkComplete = null,
                                    onCancel = { requireCleartextSessionThen { cancelTarget = order } },
                                    onRate = { requireCleartextSessionThen { rateTarget = order } },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showProfilesSheet) {
        RepairProfilesSheet(
            prefs = settings.repairDraftPrefs,
            savedPhone = app.secrets.repairPhone().orEmpty(),
            onDismiss = {
                showProfilesSheet = false
                if (returnToSubmitAfterProfile && settings.repairDraftPrefs.presets.isNotEmpty()) {
                    returnToSubmitAfterProfile = false
                    showSubmitSheet = true
                } else {
                    returnToSubmitAfterProfile = false
                }
            },
            onSelectProfile = { preset ->
                app.settings.update { cur ->
                    cur.copy(repairDraftPrefs = cur.repairDraftPrefs.copy(activePresetId = preset.id))
                }
                showProfilesSheet = false
                if (returnToSubmitAfterProfile) {
                    returnToSubmitAfterProfile = false
                    submitSeed = null
                    showSubmitSheet = true
                }
            },
            onAddProfile = {
                val openEditor = {
                    showProfilesSheet = false
                    editingProfile = null
                    showProfileEditor = true
                }
                if (
                    needsRepairSessionForProfileEdit(
                        sessionAuthenticated = app.repair.isSessionAuthenticated,
                        cachedSchools = repairState.schools,
                        cachedBuildingsBySchool = repairState.buildingsBySchool,
                        editingPreset = null,
                    )
                ) {
                    requireCleartextSessionThen(openEditor)
                } else {
                    openEditor()
                }
            },
            onEditProfile = { preset ->
                val openEditor = {
                    showProfilesSheet = false
                    editingProfile = preset
                    showProfileEditor = true
                }
                if (
                    needsRepairSessionForProfileEdit(
                        sessionAuthenticated = app.repair.isSessionAuthenticated,
                        cachedSchools = repairState.schools,
                        cachedBuildingsBySchool = repairState.buildingsBySchool,
                        editingPreset = preset,
                    )
                ) {
                    requireCleartextSessionThen(openEditor)
                } else {
                    openEditor()
                }
            },
            onDeleteProfile = { preset ->
                pendingDeleteProfile = preset
            },
        )
    }

    pendingDeleteProfile?.let { preset ->
        val presetLabel =
            preset.label
                .ifBlank { "${preset.buildingName} ${preset.address}".trim() }
                .ifBlank { preset.schoolName }
        ConfirmDialog(
            title = stringResource(R.string.repair_preset_delete_confirm_title),
            text = stringResource(R.string.repair_preset_delete_confirm_body, presetLabel),
            confirm = stringResource(R.string.repair_preset_delete_confirm_action),
            danger = true,
            onConfirm = {
                actions.feedback(FeedbackEvent.DELETE)
                app.settings.update { cur ->
                    val remaining = cur.repairDraftPrefs.presets.filterNot { it.id == preset.id }
                    val nextActive =
                        if (cur.repairDraftPrefs.activePresetId == preset.id) {
                            remaining.firstOrNull()?.id
                        } else {
                            cur.repairDraftPrefs.activePresetId
                        }
                    cur.copy(
                        repairDraftPrefs = cur.repairDraftPrefs.copy(presets = remaining, activePresetId = nextActive),
                    )
                }
                actions.toast(resources.getString(R.string.repair_profile_deleted_toast))
            },
            onDismiss = { pendingDeleteProfile = null },
        )
    }

    if (showProfileEditor) {
        RepairProfileEditorSheet(
            prefs = settings.repairDraftPrefs,
            editingPreset = editingProfile,
            savedPhone = app.secrets.repairPhone().orEmpty(),
            orders = repairState.orders,
            schools = repairState.schools,
            buildingsBySchool = repairState.buildingsBySchool,
            sessionAuthenticated = sessionAuthenticated,
            hasPendingCleartextConsent = hasPendingCleartextConsent,
            onRequestConnect = { onConsented -> requireCleartextSessionThen(onConsented) },
            onSessionChanged = ::syncSessionState,
            onDismiss = {
                showProfileEditor = false
                editingProfile = null
                returnToSubmitAfterProfile = false
            },
            onSaved = { nextPrefs, phone ->
                app.settings.update { it.copy(repairDraftPrefs = nextPrefs) }
                if (phone.isNotBlank()) app.secrets.setRepairPhone(phone.trim())
                showProfileEditor = false
                editingProfile = null
                actions.feedback(FeedbackEvent.SUCCESS)
                actions.toast(resources.getString(R.string.repair_profile_saved_toast))
                if (returnToSubmitAfterProfile) {
                    returnToSubmitAfterProfile = false
                    submitSeed = null
                    showSubmitSheet = true
                }
            },
        )
    }

    if (showSubmitSheet) {
        RepairQuickSubmitSheet(
            prefs = settings.repairDraftPrefs,
            savedPhone = app.secrets.repairPhone().orEmpty(),
            schools = repairState.schools,
            buildingsBySchool = repairState.buildingsBySchool,
            faultCategories = repairState.faultCategories,
            seed = submitSeed,
            sessionAuthenticated = sessionAuthenticated,
            hasPendingCleartextConsent = hasPendingCleartextConsent,
            onRequestConnect = { onConsented -> requireCleartextSessionThen(onConsented) },
            onSessionChanged = ::syncSessionState,
            onDismiss = {
                app.repair.resetPendingPhotos()
                showSubmitSheet = false
                submitSeed = null
            },
            onManageProfiles = {
                showSubmitSheet = false
                returnToSubmitAfterProfile = true
                showProfilesSheet = true
            },
            onSavePrefs = { nextPrefs, phone ->
                app.settings.update { it.copy(repairDraftPrefs = nextPrefs) }
                if (phone.isNotBlank()) app.secrets.setRepairPhone(phone.trim())
            },
            onSubmitted = { message ->
                showSubmitSheet = false
                submitSeed = null
                actions.feedback(FeedbackEvent.SUCCESS)
                actions.toast(message.ifBlank { resources.getString(R.string.repair_submit_success) })
            },
        )
    }

    detailOrder?.let { order ->
        val effectivelyActive = order.isEffectivelyActive(locallyCompletedIds)
        val manualDone = order.isActive && order.id.toString() in locallyCompletedIds
        val autoDone = !manualDone && order.isAutoCompletedByAge()
        RepairOrderDetailSheet(
            order = order,
            effectivelyActive = effectivelyActive,
            isManuallyCompleted = manualDone,
            isAutoCompleted = autoDone,
            sessionAuthenticated = sessionAuthenticated,
            hasPendingCleartextConsent = hasPendingCleartextConsent,
            onRequestConnect = { onConsented -> requireCleartextSessionThen(onConsented) },
            onSessionChanged = ::syncSessionState,
            onDismiss = { detailOrder = null },
            onDial = { dialPhone(ctx, order.workerPhone) },
            onMarkComplete = {
                setOrderLocallyCompleted(order.id, completed = true)
            },
            onRestoreActive = {
                setOrderLocallyCompleted(order.id, completed = false)
            },
            onRepeat = {
                detailOrder = null
                requireCleartextSessionThen {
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
                }
            },
            onCancel = {
                detailOrder = null
                requireCleartextSessionThen { cancelTarget = order }
            },
            onRate = {
                detailOrder = null
                requireCleartextSessionThen { rateTarget = order }
            },
        )
    }

    if (showCleartextConsentDialog) {
        ConfirmDialog(
            title = stringResource(R.string.repair_cleartext_consent_title),
            text = stringResource(R.string.repair_cleartext_consent_body),
            confirm = stringResource(R.string.repair_cleartext_consent_confirm),
            onConfirm = {
                val action = pendingConsentedAction
                pendingConsentedAction = null
                app.repair.grantCleartextLoginConsent()
                hasPendingCleartextConsent = true
                action?.invoke()
            },
            neutral = stringResource(R.string.repair_open_portal_action),
            onNeutral = {
                pendingConsentedAction = null
                openRepairWebPortal(ctx)
            },
            onDismiss = {
                showCleartextConsentDialog = false
                pendingConsentedAction = null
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
                            syncSessionState()
                            actions.feedback(FeedbackEvent.SUCCESS)
                            actions.toast(resources.getString(R.string.repair_cancel_success))
                        }.onFailure { err ->
                            syncSessionState()
                            actions.toast(ErrorMessageMapper.mapMessage(ctx, err, R.string.repair_action_failed))
                        }
                }
            },
            onDismiss = { cancelTarget = null },
        )
    }

    rateTarget?.let { order ->
        RepairRatingSheet(
            order = order,
            onSessionChanged = ::syncSessionState,
            onDismiss = { rateTarget = null },
            onSubmitted = { msg ->
                rateTarget = null
                actions.feedback(FeedbackEvent.SUCCESS)
                actions.toast(msg.ifBlank { resources.getString(R.string.repair_rate_success) })
            },
        )
    }
}

@Composable
private fun RepairOrderCard(
    order: RepairOrder,
    effectivelyActive: Boolean,
    isManuallyCompleted: Boolean,
    isAutoCompleted: Boolean,
    shape: Shape = MaterialTheme.shapes.large,
    onClick: () -> Unit,
    onDial: () -> Unit,
    onMarkComplete: (() -> Unit)?,
    onCancel: () -> Unit,
    onRate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val highlighted = effectivelyActive && LocalThemeScope.current.campus
    val heroBg = if (highlighted) scheme.primaryContainer else scheme.surfaceContainerLow
    val heroFg = if (highlighted) scheme.onPrimaryContainer else scheme.onSurface
    val heroSubFg = if (highlighted) scheme.onPrimaryContainer.copy(alpha = 0.78f) else scheme.onSurfaceVariant
    val badgeText =
        if (isManuallyCompleted || isAutoCompleted) {
            stringResource(R.string.repair_status_completed)
        } else {
            order.statusName
        }
    MintCard(
        modifier = modifier,
        color = heroBg,
        shape = shape,
        onClick = onClick,
        contentPadding = PaddingValues(16.dp),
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
                    color = heroFg,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (badgeText.isNotBlank()) {
                    RepairStatusBadge(text = badgeText, active = effectivelyActive, onPrimaryContainer = highlighted)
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
                    color = heroSubFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (order.content.isNotBlank()) {
                Text(
                    text = order.content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = heroFg,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (order.dateCreated.isNotBlank()) {
                Text(
                    text = order.dateCreated,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = heroSubFg,
                )
            }
            val hasWorker = order.workerName.isNotBlank() || order.workerPhone.isNotBlank()
            val showCancel = effectivelyActive && order.canCancel
            val showMarkComplete = effectivelyActive && onMarkComplete != null
            if (hasWorker) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text =
                            listOf(order.workerName, order.workerPhone)
                                .filter { it.isNotBlank() }
                                .joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium,
                        color = heroSubFg,
                        modifier = Modifier.weight(1f, fill = false),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (order.workerPhone.isNotBlank()) {
                        IconButton(
                            onClick = onDial,
                        ) {
                            Icon(
                                Icons.Rounded.Call,
                                contentDescription = stringResource(R.string.repair_dial_worker),
                                tint = heroFg,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
            if (showCancel || showMarkComplete || order.canRate) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    if (showCancel) {
                        TextButton(
                            onClick = onCancel,
                            colors =
                                ButtonDefaults.textButtonColors(
                                    contentColor = if (highlighted) heroSubFg else scheme.error,
                                ),
                        ) {
                            Text(stringResource(R.string.repair_cancel_action))
                        }
                    }
                    if (order.canRate) {
                        TextButton(
                            onClick = onRate,
                            colors = ButtonDefaults.textButtonColors(contentColor = heroFg),
                        ) {
                            Text(stringResource(R.string.repair_rate_action))
                        }
                    }
                    if (showMarkComplete) {
                        FilledTonalButton(
                            onClick = onMarkComplete,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            colors =
                                ButtonDefaults.filledTonalButtonColors(
                                    containerColor = scheme.surfaceContainerHigh,
                                    contentColor = scheme.onSurface,
                                ),
                        ) {
                            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(4.dp))
                            Text(stringResource(R.string.repair_mark_complete_action))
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
    onPrimaryContainer: Boolean = false,
) {
    val bg =
        when {
            active && onPrimaryContainer -> MaterialTheme.colorScheme.surfaceContainerHigh
            active -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHighest
        }
    val fg =
        when {
            active && onPrimaryContainer -> MaterialTheme.colorScheme.onSurface
            active -> MaterialTheme.colorScheme.onPrimaryContainer
            else -> MaterialTheme.colorScheme.onSurfaceVariant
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
private fun RepairSheetStatusCard(
    message: String,
    actionLabel: String,
    isError: Boolean,
    onAction: () -> Unit,
) {
    if (isError) {
        MintErrorBanner(
            message = message,
            primaryActionLabel = actionLabel,
            onPrimaryAction = onAction,
        )
    } else {
        MintCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(onClick = onAction) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
private fun RepairOrderDetailSheet(
    order: RepairOrder,
    effectivelyActive: Boolean,
    isManuallyCompleted: Boolean,
    isAutoCompleted: Boolean,
    sessionAuthenticated: Boolean,
    hasPendingCleartextConsent: Boolean,
    onRequestConnect: (onConsented: () -> Unit) -> Unit,
    onSessionChanged: () -> Unit,
    onDismiss: () -> Unit,
    onDial: () -> Unit,
    onMarkComplete: () -> Unit,
    onRestoreActive: () -> Unit,
    onRepeat: () -> Unit,
    onCancel: () -> Unit,
    onRate: () -> Unit,
) {
    val ctx = LocalContext.current
    val app = LocalApp.current
    var detail by remember(order.id) { mutableStateOf<RepairOrderDetail?>(null) }
    var detailLoadState by remember(order.id) { mutableStateOf<RepairSheetLoadState>(RepairSheetLoadState.Idle) }
    var reloadNonce by remember(order.id) { mutableIntStateOf(0) }

    LaunchedEffect(order.id, sessionAuthenticated, reloadNonce) {
        loadRepairSheetResource(
            hasCachedData = detail != null,
            sessionAuthenticated = sessionAuthenticated,
            isSessionAuthenticated = { app.repair.isSessionAuthenticated },
            hasPendingConsent = hasPendingCleartextConsent,
            onStateChange = { detailLoadState = it },
            onSessionChanged = onSessionChanged,
            fetch = { app.repair.fetchOrderDetail(order.id) },
            mapError = { ErrorMessageMapper.mapMessage(ctx, it, R.string.repair_detail_load_failed) },
            onSuccessValue = { detail = it },
        )
    }

    val badgeText =
        if (isManuallyCompleted || isAutoCompleted) {
            stringResource(R.string.repair_status_completed)
        } else {
            order.statusName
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
                if (badgeText.isNotBlank()) {
                    RepairStatusBadge(text = badgeText, active = effectivelyActive)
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

            when (val loadState = detailLoadState) {
                RepairSheetLoadState.Loading -> {
                    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                        MintProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    }
                }

                is RepairSheetLoadState.AuthRequired -> {
                    RepairSheetStatusCard(
                        message = loadState.message ?: stringResource(R.string.repair_detail_connect_hint),
                        actionLabel = stringResource(R.string.repair_sheet_connect_action),
                        isError = loadState.message != null,
                        onAction = { onRequestConnect { reloadNonce++ } },
                    )
                }

                is RepairSheetLoadState.Error -> {
                    RepairSheetStatusCard(
                        message = loadState.message,
                        actionLabel = stringResource(R.string.error_banner_retry),
                        isError = true,
                        onAction = { reloadNonce++ },
                    )
                }

                RepairSheetLoadState.Idle, RepairSheetLoadState.Ready -> {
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
                        Spacer(Modifier.height(4.dp))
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
            }

            Spacer(Modifier.height(4.dp))
            if (effectivelyActive) {
                Button(
                    onClick = onMarkComplete,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.repair_mark_complete_action))
                }
            } else if (isManuallyCompleted) {
                FilledTonalButton(
                    onClick = onRestoreActive,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.repair_restore_active_action))
                }
            }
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
                if (effectivelyActive && order.canCancel) {
                    TextButton(
                        onClick = onCancel,
                        modifier = Modifier.heightIn(min = 48.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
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
    onSessionChanged: () -> Unit,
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
        if (!app.repair.isSessionAuthenticated) return@LaunchedEffect
        existingRatings = app.repair.fetchRatings(order.id).getOrDefault(emptyList())
        onSessionChanged()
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
                MintErrorBanner(message = err)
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
                                onSessionChanged()
                                onSubmitted(msg)
                            }.onFailure { err ->
                                onSessionChanged()
                                errorMsg = ErrorMessageMapper.mapMessage(ctx, err, R.string.repair_action_failed)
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
internal fun RepairProfilesSheet(
    prefs: RepairQuickDraftPrefs,
    savedPhone: String,
    onDismiss: () -> Unit,
    onSelectProfile: (RepairLocationPreset) -> Unit,
    onAddProfile: () -> Unit,
    onEditProfile: (RepairLocationPreset) -> Unit,
    onDeleteProfile: (RepairLocationPreset) -> Unit,
) {
    val activeId = prefs.activePresetId ?: prefs.presets.firstOrNull()?.id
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
                text = stringResource(R.string.repair_profiles_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            if (prefs.presets.isEmpty()) {
                EmptyState(
                    title = stringResource(R.string.repair_profiles_empty_title),
                    hint = stringResource(R.string.repair_profiles_empty_hint),
                    icon = Icons.Rounded.Place,
                    actionLabel = stringResource(R.string.repair_profile_add),
                    onAction = onAddProfile,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    prefs.presets.forEachIndexed { idx, preset ->
                        val isActive = preset.id == activeId
                        MintCard(
                            shape = expressiveItemShape(idx, prefs.presets.size),
                            color =
                                if (isActive) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                            onClick = { onSelectProfile(preset) },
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
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = preset.label.ifBlank { "${preset.buildingName} ${preset.address}".trim() },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (isActive) {
                                            RepairStatusBadge(
                                                text = stringResource(R.string.repair_profile_active_badge),
                                                active = true,
                                            )
                                        }
                                    }
                                    Text(
                                        text =
                                            listOf(preset.schoolName, preset.buildingName, preset.address)
                                                .filter { it.isNotBlank() }
                                                .joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val subMeta =
                                        listOf(
                                            maskPhoneNumber(savedPhone),
                                            preset.defaultAcBrand,
                                        ).filter { it.isNotBlank() }.joinToString(" · ")
                                    if (subMeta.isNotBlank()) {
                                        Text(
                                            text = subMeta,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                IconButton(onClick = { onEditProfile(preset) }) {
                                    Icon(
                                        Icons.Rounded.Edit,
                                        contentDescription = stringResource(R.string.repair_edit_location),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                IconButton(onClick = { onDeleteProfile(preset) }) {
                                    Icon(
                                        Icons.Rounded.Delete,
                                        contentDescription = stringResource(R.string.repair_preset_delete),
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                Button(
                    onClick = onAddProfile,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.repair_profile_add))
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun RepairProfileEditorSheet(
    prefs: RepairQuickDraftPrefs,
    editingPreset: RepairLocationPreset?,
    savedPhone: String,
    orders: List<RepairOrder>,
    schools: List<RepairSchool>,
    buildingsBySchool: Map<String, List<RepairBuilding>>,
    sessionAuthenticated: Boolean,
    hasPendingCleartextConsent: Boolean,
    onRequestConnect: (onConsented: () -> Unit) -> Unit,
    onSessionChanged: () -> Unit,
    onDismiss: () -> Unit,
    onSaved: (RepairQuickDraftPrefs, String) -> Unit,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val app = LocalApp.current

    var presetLabel by remember(editingPreset?.id) { mutableStateOf(editingPreset?.label.orEmpty()) }
    var schoolId by remember(editingPreset?.id) { mutableStateOf(editingPreset?.schoolId.orEmpty()) }
    var schoolName by remember(editingPreset?.id) { mutableStateOf(editingPreset?.schoolName.orEmpty()) }
    var buildingId by remember(editingPreset?.id) { mutableStateOf(editingPreset?.buildingId.orEmpty()) }
    var buildingName by remember(editingPreset?.id) { mutableStateOf(editingPreset?.buildingName.orEmpty()) }
    var buildingQuery by remember(editingPreset?.id) { mutableStateOf("") }
    var address by remember(editingPreset?.id) { mutableStateOf(editingPreset?.address.orEmpty()) }
    var phone by remember(editingPreset?.id) { mutableStateOf(savedPhone) }
    var acBrand by remember(editingPreset?.id) { mutableStateOf(editingPreset?.defaultAcBrand.orEmpty()) }
    var baseline by remember(editingPreset?.id) {
        mutableStateOf(
            RepairProfileFormSnapshot(
                presetLabel = editingPreset?.label.orEmpty(),
                schoolId = editingPreset?.schoolId.orEmpty(),
                schoolName = editingPreset?.schoolName.orEmpty(),
                buildingId = editingPreset?.buildingId.orEmpty(),
                buildingName = editingPreset?.buildingName.orEmpty(),
                address = editingPreset?.address.orEmpty(),
                phone = savedPhone,
                acBrand = editingPreset?.defaultAcBrand.orEmpty(),
            ),
        )
    }
    var showDiscardConfirm by remember(editingPreset?.id) { mutableStateOf(false) }
    var schoolsLoadState by remember {
        mutableStateOf<RepairSheetLoadState>(
            if (schools.isNotEmpty()) RepairSheetLoadState.Ready else RepairSheetLoadState.Idle,
        )
    }
    var buildingsLoadState by remember(editingPreset?.id) {
        mutableStateOf<RepairSheetLoadState>(RepairSheetLoadState.Idle)
    }
    var schoolsReloadNonce by remember { mutableIntStateOf(0) }
    var buildingsReloadNonce by remember { mutableIntStateOf(0) }
    var coldBackfilled by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val buildings = remember(buildingsBySchool, schoolId) { buildingsBySchool[schoolId].orEmpty() }
    val filteredBuildings = remember(buildings, buildingQuery) { filterRepairBuildings(buildings, buildingQuery) }

    LaunchedEffect(schoolsReloadNonce) {
        loadRepairSheetResource(
            hasCachedData = schools.isNotEmpty(),
            sessionAuthenticated = sessionAuthenticated,
            isSessionAuthenticated = { app.repair.isSessionAuthenticated },
            hasPendingConsent = hasPendingCleartextConsent,
            onStateChange = { schoolsLoadState = it },
            onSessionChanged = onSessionChanged,
            fetch = { app.repair.fetchSchools(forceRefresh = schoolsReloadNonce > 0) },
            mapError = { ErrorMessageMapper.mapMessage(ctx, it, R.string.repair_schools_load_failed) },
        )
    }

    LaunchedEffect(schoolId, schoolsLoadState, buildingsReloadNonce) {
        if (schoolId.isBlank()) {
            buildingsLoadState = RepairSheetLoadState.Idle
            return@LaunchedEffect
        }
        if (schoolsLoadState == RepairSheetLoadState.Loading) return@LaunchedEffect
        val cachedBuildings = buildingsBySchool[schoolId].orEmpty()
        loadRepairSheetResource(
            hasCachedData = cachedBuildings.isNotEmpty(),
            sessionAuthenticated = sessionAuthenticated,
            isSessionAuthenticated = { app.repair.isSessionAuthenticated },
            hasPendingConsent = hasPendingCleartextConsent,
            onStateChange = { buildingsLoadState = it },
            onSessionChanged = onSessionChanged,
            fetch = { app.repair.fetchBuildings(schoolId, forceRefresh = buildingsReloadNonce > 0) },
            mapError = { ErrorMessageMapper.mapMessage(ctx, it, R.string.repair_buildings_load_failed) },
        )
    }

    // 冷启动无档案时从最新历史报修单自动回填
    LaunchedEffect(schools, orders, editingPreset) {
        if (coldBackfilled || editingPreset != null || prefs.presets.isNotEmpty()) return@LaunchedEffect
        val sourceOrder =
            orders.firstOrNull { it.schoolName.isNotBlank() || it.buildingName.isNotBlank() || it.address.isNotBlank() }
                ?: return@LaunchedEffect
        if (address.isBlank() && sourceOrder.address.isNotBlank()) {
            address = sourceOrder.address
            baseline = baseline.copy(address = sourceOrder.address)
        }
        if (phone.isBlank() && sourceOrder.phone.isNotBlank()) {
            phone = sourceOrder.phone
            baseline = baseline.copy(phone = sourceOrder.phone)
        }
        if (acBrand.isBlank()) {
            val sniffed = sniffAcBrandFromContent(sourceOrder.content)
            acBrand = sniffed
            baseline = baseline.copy(acBrand = sniffed)
        }
        if (schoolId.isBlank() && sourceOrder.schoolName.isNotBlank() && schools.isNotEmpty()) {
            val matchedSchool =
                schools.firstOrNull { it.name == sourceOrder.schoolName }
                    ?: schools.firstOrNull { it.name.contains(sourceOrder.schoolName) || sourceOrder.schoolName.contains(it.name) }
            if (matchedSchool != null) {
                schoolId = matchedSchool.id
                schoolName = matchedSchool.name
                baseline = baseline.copy(schoolId = matchedSchool.id, schoolName = matchedSchool.name)
            }
        }
        if (buildingName.isBlank() && sourceOrder.buildingName.isNotBlank()) {
            buildingName = sourceOrder.buildingName
            baseline = baseline.copy(buildingName = sourceOrder.buildingName)
        }
        if (schools.isNotEmpty()) coldBackfilled = true
    }

    LaunchedEffect(buildings, buildingName) {
        if (buildingId.isBlank() && buildingName.isNotBlank() && buildings.isNotEmpty()) {
            val matched =
                buildings.firstOrNull { it.name == buildingName }
                    ?: buildings.firstOrNull { it.name.contains(buildingName) || buildingName.contains(it.name) }
            if (matched != null) {
                val previousName = buildingName
                buildingId = matched.id
                buildingName = matched.name
                if (baseline.buildingId.isBlank() && baseline.buildingName == previousName) {
                    baseline = baseline.copy(buildingId = matched.id, buildingName = matched.name)
                }
            }
        }
    }

    val isDirty =
        isRepairProfileDraftDirty(
            current =
                RepairProfileFormSnapshot(
                    presetLabel = presetLabel,
                    schoolId = schoolId,
                    schoolName = schoolName,
                    buildingId = buildingId,
                    buildingName = buildingName,
                    address = address,
                    phone = phone,
                    acBrand = acBrand,
                ),
            baseline = baseline,
        )

    MintBottomSheet(
        onDismissRequest = onDismiss,
        needsConfirmOnDismiss = isDirty,
        onDismissConfirmRequest = { showDiscardConfirm = true },
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text =
                    stringResource(
                        if (editingPreset != null) R.string.repair_profile_edit_title else R.string.repair_profile_create_title,
                    ),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            AnimatedVisibility(
                visible = schoolsLoadState == RepairSheetLoadState.Loading || buildingsLoadState == RepairSheetLoadState.Loading,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                label = "repair-profile-sheet-loading",
            ) {
                MintLinearProgressIndicator(modifier = Modifier.fillMaxWidth().clip(CircleShape))
            }

            SectionLabel(stringResource(R.string.repair_location_section))

            TonalField(
                label = stringResource(R.string.repair_preset_name_label),
                value = presetLabel,
                onChange = { presetLabel = it.take(24) },
                placeholder = stringResource(R.string.repair_preset_name_placeholder),
            )

            Text(
                stringResource(R.string.repair_school_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (schools.isNotEmpty()) {
                InlineTabStrip(
                    options = schools.map { it.id to it.name },
                    selected = schoolId,
                    onSelect = { nextId ->
                        if (nextId != schoolId) {
                            schoolId = nextId
                            schoolName = schools.firstOrNull { it.id == nextId }?.name.orEmpty()
                            buildingId = ""
                            buildingName = ""
                            buildingQuery = ""
                        }
                    },
                    contentPadding = PaddingValues(0.dp),
                )
            } else {
                when (val state = schoolsLoadState) {
                    RepairSheetLoadState.Loading -> {
                        Text(
                            stringResource(R.string.repair_loading_schools),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    is RepairSheetLoadState.AuthRequired -> {
                        RepairSheetStatusCard(
                            message = state.message ?: stringResource(R.string.repair_sheet_connect_hint),
                            actionLabel = stringResource(R.string.repair_sheet_connect_action),
                            isError = state.message != null,
                            onAction = { onRequestConnect { schoolsReloadNonce++ } },
                        )
                    }

                    is RepairSheetLoadState.Error -> {
                        RepairSheetStatusCard(
                            message = state.message,
                            actionLabel = stringResource(R.string.error_banner_retry),
                            isError = true,
                            onAction = { schoolsReloadNonce++ },
                        )
                    }

                    RepairSheetLoadState.Ready -> {
                        RepairSheetStatusCard(
                            message = stringResource(R.string.repair_schools_empty),
                            actionLabel = stringResource(R.string.error_banner_retry),
                            isError = false,
                            onAction = { schoolsReloadNonce++ },
                        )
                    }

                    RepairSheetLoadState.Idle -> {}
                }
            }

            if (schoolId.isNotBlank()) {
                Text(
                    stringResource(R.string.repair_building_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (buildings.isNotEmpty()) {
                    MintSearchBar(
                        value = buildingQuery,
                        onValueChange = { buildingQuery = it.take(30) },
                        placeholder = stringResource(R.string.repair_building_search_placeholder),
                        clearContentDescription = stringResource(R.string.settings_search_clear_cd),
                    )
                    if (filteredBuildings.isEmpty()) {
                        Text(
                            stringResource(R.string.repair_building_search_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        FlatOptionGroup(
                            options = filteredBuildings.map { it.id to it.name },
                            selected = buildingId,
                            onSelect = { nextId ->
                                buildingId = nextId
                                buildingName = buildings.firstOrNull { it.id == nextId }?.name.orEmpty()
                            },
                        )
                    }
                } else {
                    when (val state = buildingsLoadState) {
                        RepairSheetLoadState.Loading -> {
                            Text(
                                stringResource(R.string.repair_loading_buildings),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        is RepairSheetLoadState.AuthRequired -> {
                            RepairSheetStatusCard(
                                message = state.message ?: stringResource(R.string.repair_sheet_connect_hint),
                                actionLabel = stringResource(R.string.repair_sheet_connect_action),
                                isError = state.message != null,
                                onAction = { onRequestConnect { buildingsReloadNonce++ } },
                            )
                        }

                        is RepairSheetLoadState.Error -> {
                            RepairSheetStatusCard(
                                message = state.message,
                                actionLabel = stringResource(R.string.error_banner_retry),
                                isError = true,
                                onAction = { buildingsReloadNonce++ },
                            )
                        }

                        RepairSheetLoadState.Ready -> {
                            RepairSheetStatusCard(
                                message = stringResource(R.string.repair_buildings_empty),
                                actionLabel = stringResource(R.string.error_banner_retry),
                                isError = false,
                                onAction = { buildingsReloadNonce++ },
                            )
                        }

                        RepairSheetLoadState.Idle -> {}
                    }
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

            Text(
                stringResource(R.string.repair_profile_ac_brand_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            InlineTabStrip(
                options = RepairConstants.AC_BRANDS.map { it to it },
                selected = acBrand,
                onSelect = { next -> acBrand = if (acBrand == next) "" else next },
                contentPadding = PaddingValues(0.dp),
            )

            errorMsg?.let { err ->
                MintErrorBanner(message = err)
            }

            Button(
                onClick = {
                    val cleanAddress = address.trim()
                    val cleanPhone = phone.trim()
                    when {
                        schoolId.isBlank() || buildingId.isBlank() || cleanAddress.isBlank() -> {
                            errorMsg = resources.getString(R.string.repair_err_location_required)
                        }

                        cleanPhone.isBlank() -> {
                            errorMsg = resources.getString(R.string.repair_err_phone_required)
                        }

                        else -> {
                            val nextPrefs =
                                upsertRepairProfile(
                                    current = prefs,
                                    schoolId = schoolId,
                                    schoolName = schoolName,
                                    buildingId = buildingId,
                                    buildingName = buildingName,
                                    address = cleanAddress,
                                    defaultAcBrand = acBrand,
                                    presetLabel = presetLabel,
                                    editingPresetId = editingPreset?.id,
                                )
                            onSaved(nextPrefs, cleanPhone)
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.repair_profile_save))
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    if (showDiscardConfirm) {
        DiscardChangesDialog(
            onConfirm = onDismiss,
            onDismiss = { showDiscardConfirm = false },
        )
    }
}

@Composable
private fun RepairQuickSubmitSheet(
    prefs: RepairQuickDraftPrefs,
    savedPhone: String,
    schools: List<RepairSchool>,
    buildingsBySchool: Map<String, List<RepairBuilding>>,
    faultCategories: List<RepairCategoryGroup>,
    seed: RepairSubmitSeed?,
    sessionAuthenticated: Boolean,
    hasPendingCleartextConsent: Boolean,
    onRequestConnect: (onConsented: () -> Unit) -> Unit,
    onSessionChanged: () -> Unit,
    onDismiss: () -> Unit,
    onManageProfiles: () -> Unit,
    onSavePrefs: (RepairQuickDraftPrefs, String) -> Unit,
    onSubmitted: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val app = LocalApp.current
    val scope = rememberCoroutineScope()

    val activePreset =
        remember(prefs) {
            prefs.presets.firstOrNull { it.id == prefs.activePresetId } ?: prefs.presets.firstOrNull()
        }

    var selectedPresetId by remember(activePreset?.id, seed) { mutableStateOf(if (seed != null) null else activePreset?.id) }
    var schoolId by remember(activePreset?.id, seed) { mutableStateOf(if (seed != null) "" else activePreset?.schoolId.orEmpty()) }
    var schoolName by remember(activePreset?.id, seed) { mutableStateOf(seed?.schoolName ?: activePreset?.schoolName.orEmpty()) }
    var buildingId by remember(activePreset?.id, seed) { mutableStateOf(if (seed != null) "" else activePreset?.buildingId.orEmpty()) }
    var buildingName by remember(activePreset?.id, seed) { mutableStateOf(seed?.buildingName ?: activePreset?.buildingName.orEmpty()) }
    var address by remember(activePreset?.id, seed) { mutableStateOf(seed?.address ?: activePreset?.address.orEmpty()) }
    var phone by remember(activePreset?.id, seed, savedPhone) { mutableStateOf(seed?.phone?.ifBlank { savedPhone } ?: savedPhone) }
    var presetLabel by remember(activePreset?.id, seed) { mutableStateOf(if (seed != null) "" else activePreset?.label.orEmpty()) }
    val baselineAcBrand =
        remember(activePreset?.id, seed) {
            seed?.acBrand?.ifBlank { activePreset?.defaultAcBrand.orEmpty() } ?: activePreset?.defaultAcBrand.orEmpty()
        }
    var acBrand by remember(activePreset?.id, seed) { mutableStateOf(baselineAcBrand) }

    var selectedFaultId by remember { mutableStateOf("") }
    var baselineFaultId by remember(activePreset?.id, seed) { mutableStateOf("") }
    var faultQuery by remember { mutableStateOf("") }
    var showAllFaults by remember { mutableStateOf(false) }
    var selectedCategoryName by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    var onTime by remember { mutableStateOf("") }
    var showDiscardConfirm by remember { mutableStateOf(false) }

    val uploadedPhotos = remember { mutableStateListOf<UploadedRepairPhoto>() }
    var deletingPhotoIndices by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var uploadingPhoto by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var schoolsLoadState by remember {
        mutableStateOf<RepairSheetLoadState>(
            if (schools.isNotEmpty()) RepairSheetLoadState.Ready else RepairSheetLoadState.Idle,
        )
    }
    var faultsLoadState by remember {
        mutableStateOf<RepairSheetLoadState>(
            if (faultCategories.isNotEmpty()) RepairSheetLoadState.Ready else RepairSheetLoadState.Idle,
        )
    }
    var buildingsLoadState by remember { mutableStateOf<RepairSheetLoadState>(RepairSheetLoadState.Idle) }
    var metaReloadNonce by remember { mutableIntStateOf(0) }
    var buildingsReloadNonce by remember { mutableIntStateOf(0) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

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
    val searchedFaults = remember(faultCategories, faultQuery) { filterRepairFaults(faultCategories, faultQuery) }
    val selectedFault = remember(allFaults, selectedFaultId) { allFaults.firstOrNull { it.id == selectedFaultId } }
    val buildings = remember(buildingsBySchool, schoolId) { buildingsBySchool[schoolId].orEmpty() }
    val loadingMeta =
        schoolsLoadState == RepairSheetLoadState.Loading ||
            faultsLoadState == RepairSheetLoadState.Loading ||
            buildingsLoadState == RepairSheetLoadState.Loading

    DisposableEffect(Unit) {
        onDispose { app.repair.resetPendingPhotos() }
    }

    LaunchedEffect(metaReloadNonce) {
        loadRepairSheetResource(
            hasCachedData = schools.isNotEmpty(),
            sessionAuthenticated = sessionAuthenticated,
            isSessionAuthenticated = { app.repair.isSessionAuthenticated },
            hasPendingConsent = hasPendingCleartextConsent,
            onStateChange = { schoolsLoadState = it },
            onSessionChanged = onSessionChanged,
            fetch = { app.repair.fetchSchools(forceRefresh = metaReloadNonce > 0) },
            mapError = { ErrorMessageMapper.mapMessage(ctx, it, R.string.repair_schools_load_failed) },
        )

        loadRepairSheetResource(
            hasCachedData = faultCategories.isNotEmpty(),
            sessionAuthenticated = sessionAuthenticated,
            isSessionAuthenticated = { app.repair.isSessionAuthenticated },
            hasPendingConsent = hasPendingCleartextConsent,
            onStateChange = { faultsLoadState = it },
            onSessionChanged = onSessionChanged,
            fetch = { app.repair.fetchFaultTypes(forceRefresh = metaReloadNonce > 0) },
            mapError = { ErrorMessageMapper.mapMessage(ctx, it, R.string.repair_faults_load_failed) },
        )
    }

    LaunchedEffect(schoolId, schoolsLoadState, faultsLoadState, buildingsReloadNonce) {
        if (schoolId.isBlank()) {
            buildingsLoadState = RepairSheetLoadState.Idle
            return@LaunchedEffect
        }
        if (schoolsLoadState == RepairSheetLoadState.Loading || faultsLoadState == RepairSheetLoadState.Loading) {
            return@LaunchedEffect
        }
        val cachedBuildings = buildingsBySchool[schoolId].orEmpty()
        loadRepairSheetResource(
            hasCachedData = cachedBuildings.isNotEmpty(),
            sessionAuthenticated = sessionAuthenticated,
            isSessionAuthenticated = { app.repair.isSessionAuthenticated },
            hasPendingConsent = hasPendingCleartextConsent,
            onStateChange = { buildingsLoadState = it },
            onSessionChanged = onSessionChanged,
            fetch = { app.repair.fetchBuildings(schoolId, forceRefresh = buildingsReloadNonce > 0) },
            mapError = { ErrorMessageMapper.mapMessage(ctx, it, R.string.repair_buildings_load_failed) },
        )
    }

    // 再次报修时自动反查 schoolId / buildingId
    LaunchedEffect(schools, seed) {
        val targetSchoolName = seed?.schoolName?.ifBlank { null } ?: return@LaunchedEffect
        if (schoolId.isBlank() && schools.isNotEmpty()) {
            val matched =
                schools.firstOrNull { it.name == targetSchoolName }
                    ?: schools.firstOrNull { it.name.contains(targetSchoolName) || targetSchoolName.contains(it.name) }
            if (matched != null) {
                schoolId = matched.id
                schoolName = matched.name
            }
        }
    }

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
            if (matched != null) {
                selectedFaultId = matched.id
                baselineFaultId = matched.id
            }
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
                    errorMsg = resources.getString(R.string.repair_photo_read_failed)
                } else {
                    val (bytes, preview) = compressed
                    app.repair
                        .uploadPhoto(bytes)
                        .onSuccess { serverIndex ->
                            onSessionChanged()
                            uploadedPhotos.add(UploadedRepairPhoto(serverIndex = serverIndex, preview = preview))
                        }.onFailure { err ->
                            onSessionChanged()
                            errorMsg = ErrorMessageMapper.mapMessage(ctx, err, R.string.repair_photo_upload_failed)
                        }
                }
                uploadingPhoto = false
            }
        }

    val isDirty =
        isRepairQuickSubmitDirty(
            selectedFaultId = selectedFaultId,
            baselineFaultId = baselineFaultId,
            acBrand = acBrand,
            baselineAcBrand = baselineAcBrand,
            content = content,
            onTime = onTime,
            uploadedPhotoCount = uploadedPhotos.size,
            uploadingPhoto = uploadingPhoto,
            submitting = submitting,
        )

    MintBottomSheet(
        onDismissRequest = onDismiss,
        needsConfirmOnDismiss = isDirty,
        onDismissConfirmRequest = { showDiscardConfirm = true },
    ) {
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

            AnimatedVisibility(
                visible = loadingMeta,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                label = "repair-submit-sheet-loading",
            ) {
                MintLinearProgressIndicator(modifier = Modifier.fillMaxWidth().clip(CircleShape))
            }

            // 1. 当前报修档案摘要卡（点击切换/管理档案）
            MintCard(
                modifier = Modifier.mintClickable(role = Role.Button, onClick = onManageProfiles),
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
                        val titleLine =
                            presetLabel
                                .ifBlank {
                                    listOf(buildingName, address).filter { it.isNotBlank() }.joinToString(" · ")
                                }.ifBlank { stringResource(R.string.repair_profiles_empty_title) }
                        Text(
                            text = titleLine,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val detailLine =
                            listOf(schoolName, buildingName, address, maskPhoneNumber(phone))
                                .filter { it.isNotBlank() }
                                .distinct()
                                .joinToString(" · ")
                        if (detailLine.isNotBlank()) {
                            Text(
                                text = detailLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    TextButton(onClick = onManageProfiles) {
                        Text(stringResource(R.string.repair_profile_switch_action))
                    }
                }
            }

            when (val locationMetaState = schoolsLoadState) {
                is RepairSheetLoadState.AuthRequired -> {
                    RepairSheetStatusCard(
                        message = locationMetaState.message ?: stringResource(R.string.repair_sheet_connect_hint),
                        actionLabel = stringResource(R.string.repair_sheet_connect_action),
                        isError = locationMetaState.message != null,
                        onAction = { onRequestConnect { metaReloadNonce++ } },
                    )
                }

                is RepairSheetLoadState.Error -> {
                    RepairSheetStatusCard(
                        message = locationMetaState.message,
                        actionLabel = stringResource(R.string.error_banner_retry),
                        isError = true,
                        onAction = { metaReloadNonce++ },
                    )
                }

                else -> {
                    when (val buildingState = buildingsLoadState) {
                        is RepairSheetLoadState.AuthRequired -> {
                            RepairSheetStatusCard(
                                message = buildingState.message ?: stringResource(R.string.repair_sheet_connect_hint),
                                actionLabel = stringResource(R.string.repair_sheet_connect_action),
                                isError = buildingState.message != null,
                                onAction = { onRequestConnect { buildingsReloadNonce++ } },
                            )
                        }

                        is RepairSheetLoadState.Error -> {
                            RepairSheetStatusCard(
                                message = buildingState.message,
                                actionLabel = stringResource(R.string.error_banner_retry),
                                isError = true,
                                onAction = { buildingsReloadNonce++ },
                            )
                        }

                        else -> {}
                    }
                }
            }

            // 2. 故障类型：可搜索 + 快捷胶囊 + 全部两级分类
            SectionLabel(stringResource(R.string.repair_fault_section))
            if (faultCategories.isEmpty()) {
                when (val faultState = faultsLoadState) {
                    RepairSheetLoadState.Loading -> {
                        Text(
                            text = stringResource(R.string.repair_loading_faults),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    is RepairSheetLoadState.AuthRequired -> {
                        RepairSheetStatusCard(
                            message = faultState.message ?: stringResource(R.string.repair_sheet_connect_hint),
                            actionLabel = stringResource(R.string.repair_sheet_connect_action),
                            isError = faultState.message != null,
                            onAction = { onRequestConnect { metaReloadNonce++ } },
                        )
                    }

                    is RepairSheetLoadState.Error -> {
                        RepairSheetStatusCard(
                            message = faultState.message,
                            actionLabel = stringResource(R.string.error_banner_retry),
                            isError = true,
                            onAction = { metaReloadNonce++ },
                        )
                    }

                    RepairSheetLoadState.Ready -> {
                        RepairSheetStatusCard(
                            message = stringResource(R.string.repair_faults_empty),
                            actionLabel = stringResource(R.string.error_banner_retry),
                            isError = false,
                            onAction = { metaReloadNonce++ },
                        )
                    }

                    RepairSheetLoadState.Idle -> {}
                }
            } else {
                MintSearchBar(
                    value = faultQuery,
                    onValueChange = { faultQuery = it.take(30) },
                    placeholder = stringResource(R.string.repair_fault_search_placeholder),
                    clearContentDescription = stringResource(R.string.settings_search_clear_cd),
                )

                if (faultQuery.isNotBlank()) {
                    if (searchedFaults.isEmpty()) {
                        Text(
                            text = stringResource(R.string.repair_fault_search_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Column(Modifier.fillMaxWidth()) {
                            searchedFaults.forEach { fault ->
                                FlatOptionRow(
                                    label = "${fault.largeName} · ${fault.name}",
                                    selected = selectedFaultId == fault.id,
                                    onClick = {
                                        selectedFaultId = fault.id
                                        faultQuery = ""
                                    },
                                )
                            }
                        }
                    }
                } else if (quickFaults.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        quickFaults.forEach { fault ->
                            InlineTabItem(
                                label = fault.name,
                                selected = selectedFaultId == fault.id,
                                onClick = { selectedFaultId = fault.id },
                            )
                        }
                        InlineTabItem(
                            label =
                                stringResource(
                                    if (showAllFaults) R.string.repair_fault_collapse_all else R.string.repair_fault_show_all,
                                ),
                            selected = null,
                            onClick = {
                                showAllFaults = !showAllFaults
                                if (showAllFaults && selectedCategoryName.isBlank()) {
                                    selectedCategoryName = faultCategories.firstOrNull()?.largeName.orEmpty()
                                }
                            },
                        )
                    }
                }
            }

            if (selectedFault != null && (faultQuery.isNotBlank() || quickFaults.none { it.id == selectedFault.id })) {
                Text(
                    text = stringResource(R.string.repair_selected_fault_hint, selectedFault.largeName, selectedFault.name),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            val cachedFaultCategoriesState = remember { mutableStateOf(faultCategories) }
            SideEffect { if (faultCategories.isNotEmpty()) cachedFaultCategoriesState.value = faultCategories }
            val shownFaultCategories = faultCategories.ifEmpty { cachedFaultCategoriesState.value }
            AnimatedVisibility(
                visible = faultQuery.isBlank() && showAllFaults && faultCategories.isNotEmpty(),
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
            ) {
                if (shownFaultCategories.isNotEmpty()) {
                    MintCard {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            InlineTabStrip(
                                options = shownFaultCategories.map { it.largeName to it.largeName },
                                selected = selectedCategoryName,
                                onSelect = { selectedCategoryName = it },
                                contentPadding = PaddingValues(0.dp),
                            )
                            val group =
                                shownFaultCategories.firstOrNull { it.largeName == selectedCategoryName }
                                    ?: shownFaultCategories.first()
                            FlatOptionGroup(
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
            }

            // 3. 空调故障（lbs323）自动联动空调品牌
            AnimatedVisibility(
                visible = selectedFault?.requiresAcBrand == true,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel(stringResource(R.string.repair_ac_brand_label))
                    InlineTabStrip(
                        options = RepairConstants.AC_BRANDS.map { it to it },
                        selected = acBrand,
                        onSelect = { acBrand = it },
                        contentPadding = PaddingValues(0.dp),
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
            val cachedUploadedPhotosState = remember { mutableStateOf<List<UploadedRepairPhoto>>(emptyList()) }
            val currentUploadedPhotos = uploadedPhotos.toList()
            SideEffect { if (currentUploadedPhotos.isNotEmpty()) cachedUploadedPhotosState.value = currentUploadedPhotos }
            val shownUploadedPhotos = currentUploadedPhotos.ifEmpty { cachedUploadedPhotosState.value }
            val isPhotoStripExiting = currentUploadedPhotos.isEmpty()
            AnimatedVisibility(
                visible = uploadedPhotos.isNotEmpty(),
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                label = "repair-photo-strip",
            ) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(shownUploadedPhotos, key = { it.serverIndex }) { item ->
                        Box(
                            modifier =
                                Modifier
                                    .animateItem(
                                        fadeInSpec = MintTheme.effects(),
                                        placementSpec = MintTheme.spec(),
                                        fadeOutSpec = MintTheme.fastEffects(),
                                    ).size(76.dp)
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
                            val isDeleting = item.serverIndex in deletingPhotoIndices
                            Box(
                                modifier =
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .mintClickable(enabled = !isPhotoStripExiting && !isDeleting && !submitting, role = Role.Button) {
                                            if (item.serverIndex in deletingPhotoIndices) return@mintClickable
                                            scope.launch {
                                                deletingPhotoIndices = deletingPhotoIndices + item.serverIndex
                                                errorMsg = null
                                                app.repair
                                                    .deletePhoto(item.serverIndex)
                                                    .onSuccess {
                                                        uploadedPhotos.removeAll { it.serverIndex == item.serverIndex }
                                                    }.onFailure { err ->
                                                        errorMsg =
                                                            ErrorMessageMapper.mapMessage(
                                                                ctx,
                                                                err,
                                                                R.string.repair_photo_delete_failed,
                                                            )
                                                    }
                                                onSessionChanged()
                                                deletingPhotoIndices = deletingPhotoIndices - item.serverIndex
                                            }
                                        },
                                contentAlignment = Alignment.TopEnd,
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .padding(4.dp)
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    MintContentSwap(
                                        targetState = isDeleting,
                                        contentAlignment = Alignment.Center,
                                        label = "repair-photo-delete",
                                    ) { deleting ->
                                        if (deleting) {
                                            MintProgressIndicator(
                                                modifier = Modifier.size(12.dp),
                                                strokeWidth = 1.5.dp,
                                            )
                                        } else {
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
                    }
                }
            }

            AnimatedErrorBanner(
                error = errorMsg,
                label = "repair-submit-error",
            ) { err ->
                MintErrorBanner(message = err)
            }

            val needAcBrand = selectedFault?.requiresAcBrand == true
            Button(
                enabled = !submitting && !uploadingPhoto && deletingPhotoIndices.isEmpty(),
                onClick = {
                    val cleanAddress = address.trim()
                    val cleanPhone = phone.trim()
                    val cleanContent = content.trim()
                    when {
                        schoolId.isBlank() || buildingId.isBlank() || cleanAddress.isBlank() -> {
                            errorMsg = resources.getString(R.string.repair_err_location_required)
                        }

                        cleanPhone.isBlank() -> {
                            errorMsg = resources.getString(R.string.repair_err_phone_required)
                        }

                        selectedFaultId.isBlank() -> {
                            errorMsg = resources.getString(R.string.repair_err_fault_required)
                        }

                        needAcBrand && acBrand.isBlank() -> {
                            errorMsg = resources.getString(R.string.repair_err_ac_brand_required)
                        }

                        cleanContent.isBlank() -> {
                            errorMsg = resources.getString(R.string.repair_err_content_required)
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
                                        onSessionChanged()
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
                                        onSessionChanged()
                                        errorMsg = ErrorMessageMapper.mapMessage(ctx, err, R.string.repair_action_failed)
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

    if (showDiscardConfirm) {
        DiscardChangesDialog(
            onConfirm = onDismiss,
            onDismiss = { showDiscardConfirm = false },
        )
    }
}
