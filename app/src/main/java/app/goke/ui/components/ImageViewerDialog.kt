package app.goke.ui.components

import android.content.Context
import android.content.Intent
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.core.model.Attachment
import app.goke.data.Attachments
import app.goke.sync.AttachmentDownloadResult
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalRecompositionCounter
import app.goke.ui.icons.DeleteOutline
import app.goke.ui.icons.Download
import app.goke.ui.icons.IosShare
import app.goke.ui.theme.LocalReduceMotion
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 全屏图片附件查看器：支持左右翻页、双指缩放/平移、双击放大、显隐控制栏，以及保存到相册、分享与删除。
 */
@Composable
internal fun ImageViewerDialog(
    images: List<Attachment>,
    initialIndex: Int,
    onDismiss: () -> Unit,
    onDelete: ((Attachment) -> Unit)? = null,
) {
    LocalRecompositionCounter.current?.invoke("ImageViewerDialog")
    var dismissing by remember { mutableStateOf(false) }
    var lastImages by remember { mutableStateOf(images) }
    if (images.isNotEmpty()) lastImages = images
    val displayImages =
        if (images.isNotEmpty()) {
            images
        } else if (dismissing) {
            lastImages
        } else {
            emptyList()
        }

    LaunchedEffect(displayImages.isEmpty()) {
        if (displayImages.isEmpty()) onDismiss()
    }
    if (displayImages.isEmpty()) return

    val ctx = LocalContext.current
    val density = LocalDensity.current
    val resources = LocalResources.current
    val app = LocalApp.current
    val actions = LocalActions.current
    val attachmentRevision by app.webDavSync.attachmentRevision.collectAsStateWithLifecycle()
    val pagerState =
        rememberPagerState(
            initialPage = initialIndex.coerceIn(0, displayImages.lastIndex),
            pageCount = { displayImages.size },
        )
    var showChrome by remember { mutableStateOf(true) }
    val pageScales = remember { mutableStateMapOf<String, Float>() }
    var resetTrigger by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }

    val currentImage = displayImages.getOrNull(pagerState.currentPage) ?: displayImages.first()
    val currentImageExists by produceState(false, currentImage.file, attachmentRevision) {
        value = withContext(Dispatchers.IO) { Attachments.exists(ctx, currentImage.file) }
    }

    val scope = rememberCoroutineScope()
    val reduce = LocalReduceMotion.current
    val currentReduce by rememberUpdatedState(reduce)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val progress = remember { Animatable(if (reduce) 1f else 0f) }
    val dragDismissY = remember { Animatable(0f) }
    val predictiveProgress = remember { Animatable(0f) }

    LaunchedEffect(reduce) {
        if (dismissing) return@LaunchedEffect
        if (reduce) {
            progress.snapTo(1f)
        } else {
            progress.animateTo(
                1f,
                MintTheme.overlayEnterSpec(reduce, visibilityThreshold = 0.001f),
            )
        }
    }

    fun requestDismiss(dragExitTargetY: Float? = null) {
        if (dismissing) return
        dismissing = true
        scope.launch {
            val r = currentReduce
            if (r) {
                progress.snapTo(0f)
                if (dragExitTargetY != null) dragDismissY.snapTo(dragExitTargetY)
            } else {
                coroutineScope {
                    launch {
                        progress.animateTo(
                            0f,
                            MintTheme.tuckExitSpec(r, visibilityThreshold = 0.002f),
                        )
                    }
                    if (dragExitTargetY != null) {
                        launch {
                            dragDismissY.animateTo(
                                dragExitTargetY,
                                MintTheme.tuckExitSpec(r, visibilityThreshold = 0.5f),
                            )
                        }
                    }
                }
            }
            currentOnDismiss()
        }
    }

    Dialog( // ui-lint-ok: full-screen edge-to-edge lightbox viewer with predictive back and pinch-to-zoom
        onDismissRequest = { requestDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        LocalRecompositionCounter.current?.invoke("ImageViewerDialogContent")
        val canVerticalDrag by
            remember(currentImage.file, dismissing) {
                derivedStateOf {
                    !dismissing && (pageScales[currentImage.file] ?: 1f) <= 1.02f
                }
            }
        val canPagerScroll by
            remember(currentImage.file, dismissing) {
                derivedStateOf {
                    !dismissing && (pageScales[currentImage.file] ?: 1f) <= 1.01f && abs(dragDismissY.value) < 4f
                }
            }
        PredictiveBackHandler(enabled = !dismissing) { backProgress ->
            try {
                backProgress.collect { event ->
                    if (currentReduce) {
                        if (predictiveProgress.value != 0f) predictiveProgress.snapTo(0f)
                    } else {
                        predictiveProgress.snapTo(event.progress.coerceIn(0f, 1f))
                    }
                }
                requestDismiss()
            } catch (e: CancellationException) {
                if (!dismissing) {
                    scope.launch {
                        if (predictiveProgress.value > 0f && !currentReduce) {
                            predictiveProgress.animateTo(
                                0f,
                                MintTheme.pressSpec(currentReduce, visibilityThreshold = 0.001f),
                            )
                        } else {
                            predictiveProgress.snapTo(0f)
                        }
                    }
                }
                throw e
            }
        }
        val dismissThresholdPx = with(density) { 110.dp.toPx() }
        val maxPullScalePx = with(density) { 360.dp.toPx() }
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        val p = progress.value.coerceIn(0f, 1f)
                        val dragFrac = (abs(dragDismissY.value) / maxPullScalePx).coerceIn(0f, 1f)
                        val pred = predictiveProgress.value.coerceIn(0f, 1f)
                        alpha = p * (1f - dragFrac * 0.65f) * (1f - pred * 0.45f)
                    }.background(Color.Black),
            )
            HorizontalPager(
                state = pagerState,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .pointerInput(canVerticalDrag) {
                            if (!canVerticalDrag) return@pointerInput
                            detectVerticalDragGestures(
                                onDragCancel = {
                                    if (dismissing) return@detectVerticalDragGestures
                                    scope.launch {
                                        if (currentReduce) {
                                            dragDismissY.snapTo(0f)
                                        } else {
                                            dragDismissY.animateTo(0f, MintTheme.gestureSettleSpec(currentReduce))
                                        }
                                    }
                                },
                                onDragEnd = {
                                    if (dismissing) return@detectVerticalDragGestures
                                    if (abs(dragDismissY.value) > dismissThresholdPx) {
                                        val exitY = if (dragDismissY.value >= 0f) maxPullScalePx else -maxPullScalePx
                                        requestDismiss(dragExitTargetY = exitY)
                                    } else {
                                        scope.launch {
                                            if (currentReduce) {
                                                dragDismissY.snapTo(0f)
                                            } else {
                                                dragDismissY.animateTo(0f, MintTheme.gestureSettleSpec(currentReduce))
                                            }
                                        }
                                    }
                                },
                            ) { _, dragAmount ->
                                if (!dismissing) {
                                    scope.launch { dragDismissY.snapTo(dragDismissY.value + dragAmount) }
                                }
                            }
                        }.graphicsLayer {
                            val p = progress.value.coerceIn(0f, 1f)
                            val dragFrac = (abs(dragDismissY.value) / maxPullScalePx).coerceIn(0f, 1f)
                            val pred = predictiveProgress.value.coerceIn(0f, 1f)
                            val sc = (0.92f + 0.08f * p) * (1f - dragFrac * 0.18f) * (1f - pred * 0.10f)
                            scaleX = sc
                            scaleY = sc
                            translationY = dragDismissY.value + 12.dp.toPx() * pred
                            alpha = (p * 1.4f).coerceIn(0f, 1f) * (1f - pred * 0.2f)
                        },
                userScrollEnabled = canPagerScroll,
                key = { idx -> displayImages[idx].file },
            ) { page ->
                val item = displayImages[page]
                val file = remember(item.file) { Attachments.path(ctx, item) }
                ZoomableImagePage(
                    file = file,
                    name = item.name,
                    attachmentRevision = attachmentRevision,
                    isCurrentPage = page == pagerState.currentPage,
                    resetTrigger = if (page == pagerState.currentPage) resetTrigger else 0,
                    onEnsureDownloaded = { app.webDavSync.ensureAttachmentDownloaded(item.file) },
                    onScaleChanged = { s -> pageScales[item.file] = s },
                    onTap = { showChrome = !showChrome },
                )
            }

            AnimatedVisibility(
                visible = showChrome && !dismissing,
                enter = fadeIn(MintTheme.fastEffects()),
                exit = fadeOut(MintTheme.fastEffects()),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.65f), Color.Transparent),
                            ),
                        ).statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                ) {
                    IconButton(
                        onClick = { requestDismiss() },
                        modifier = Modifier.align(Alignment.CenterStart),
                    ) {
                        Icon(Icons.Rounded.Close, stringResource(R.string.close), tint = Color.White)
                    }

                    Text(
                        text =
                            if (displayImages.size > 1) {
                                stringResource(
                                    R.string.attachment_page_counter,
                                    pagerState.currentPage + 1,
                                    displayImages.size,
                                )
                            } else {
                                currentImage.name
                            },
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier =
                            Modifier
                                .align(Alignment.Center)
                                .padding(horizontal = 72.dp),
                    )

                    ZoomResetBadge(
                        imageKey = currentImage.file,
                        scaleProvider = { pageScales[currentImage.file] ?: 1f },
                        onReset = { resetTrigger++ },
                        modifier = Modifier.align(Alignment.CenterEnd),
                    )
                }
            }

            AnimatedVisibility(
                visible = showChrome && !dismissing,
                enter = fadeIn(MintTheme.fastEffects()),
                exit = fadeOut(MintTheme.fastEffects()),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)),
                                ),
                            ).navigationBarsPadding()
                            .padding(horizontal = 24.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ViewerActionItem(
                        icon = Icons.Rounded.Download,
                        label = stringResource(R.string.attachment_save_gallery),
                        enabled = !saving && currentImageExists,
                    ) {
                        saving = true
                        actions.scope.launch {
                            val ok = Attachments.saveToGallery(ctx, currentImage)
                            saving = false
                            actions.toast(
                                resources.getString(
                                    if (ok) R.string.attachment_saved_gallery else R.string.attachment_save_failed,
                                ),
                            )
                        }
                    }

                    ViewerActionItem(
                        icon = Icons.Rounded.IosShare,
                        label = stringResource(R.string.attachment_share),
                        enabled = currentImageExists,
                    ) {
                        shareImage(ctx, currentImage, actions)
                    }

                    if (onDelete != null) {
                        ViewerActionItem(
                            icon = Icons.Rounded.DeleteOutline,
                            label = stringResource(R.string.delete),
                        ) {
                            val removingLast = displayImages.size <= 1
                            onDelete(currentImage)
                            if (removingLast) requestDismiss()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomResetBadge(
    imageKey: String,
    scaleProvider: () -> Float,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LocalRecompositionCounter.current?.invoke("ImageViewerZoomBadge")
    val zoomLabelScale by
        remember(imageKey, scaleProvider) {
            derivedStateOf {
                scaleProvider().takeIf { it > 1.05f }
            }
        }
    var lastZoomLabelScale by remember { mutableFloatStateOf(1f) }
    if (zoomLabelScale != null) lastZoomLabelScale = zoomLabelScale!!

    AnimatedVisibility(
        visible = zoomLabelScale != null,
        enter = fadeIn(MintTheme.fastEffects()),
        exit = fadeOut(MintTheme.fastEffects()),
        modifier = modifier,
    ) {
        val resetZoomDesc = stringResource(R.string.attachment_zoom_reset)
        Surface(
            color = Color.Black.copy(alpha = 0.55f),
            shape = RoundedCornerShape(999.dp),
            modifier =
                Modifier
                    .padding(end = 8.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .mintClickable(
                        pressedScale = 0.94f,
                        role = Role.Button,
                        onClick = onReset,
                    ).semantics { contentDescription = resetZoomDesc },
        ) {
            Text(
                text = String.format(Locale.US, "%.1f×", lastZoomLabelScale),
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = Color.White,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

internal data class ScaleDispatchKey(
    val canPagerScroll: Boolean,
    val canVerticalDrag: Boolean,
    val showZoomBadge: Boolean,
    val labelTenths: Int,
)

internal fun scaleDispatchKey(scale: Float): ScaleDispatchKey {
    val showZoomBadge = scale > 1.05f
    return ScaleDispatchKey(
        canPagerScroll = scale <= 1.01f,
        canVerticalDrag = scale <= 1.02f,
        showZoomBadge = showZoomBadge,
        labelTenths = if (showZoomBadge) (scale * 10f).roundToInt() else 0,
    )
}

@Composable
private fun ZoomableImagePage(
    file: File?,
    name: String,
    attachmentRevision: Long,
    isCurrentPage: Boolean,
    resetTrigger: Int,
    onEnsureDownloaded: suspend () -> AttachmentDownloadResult,
    onScaleChanged: (Float) -> Unit,
    onTap: () -> Unit,
) {
    val resources = LocalResources.current
    val onEnsureDownloadedRef by rememberUpdatedState(onEnsureDownloaded)
    var downloading by remember(file) { mutableStateOf(false) }
    var downloadError by remember(file) { mutableStateOf<String?>(null) }
    var retryNonce by remember(file) { mutableIntStateOf(0) }

    LaunchedEffect(file, isCurrentPage, attachmentRevision, retryNonce) {
        if (!isCurrentPage) return@LaunchedEffect
        val exists = withContext(Dispatchers.IO) { file?.isFile == true }
        if (exists) {
            downloading = false
            downloadError = null
            return@LaunchedEffect
        }
        downloading = true
        downloadError = null
        when (val result = onEnsureDownloadedRef()) {
            AttachmentDownloadResult.Success -> {
                downloading = false
                downloadError = null
            }

            else -> {
                downloading = false
                downloadError = attachmentDownloadErrorMessage(resources, result)
            }
        }
    }

    val decoded by produceState<DecodedImage?>(null, file, attachmentRevision) {
        value = if (file != null) withContext(Dispatchers.IO) { decodeImageWithMeta(file, 2560) } else null
    }
    val scope = rememberCoroutineScope()
    val scaleAnim = remember(file) { Animatable(1f) }
    val offsetAnim = remember(file) { Animatable(Offset.Zero, Offset.VectorConverter) }
    val onTapRef by rememberUpdatedState(onTap)
    val onScaleChangedRef by rememberUpdatedState(onScaleChanged)
    val scaleSpec by rememberUpdatedState(MintTheme.spec<Float>())
    val offsetSpec by rememberUpdatedState(MintTheme.spec<Offset>())

    LaunchedEffect(scaleAnim) {
        snapshotFlow { scaleAnim.value }
            .distinctUntilChanged { old, new -> scaleDispatchKey(old) == scaleDispatchKey(new) }
            .collect { scale -> onScaleChangedRef(scale) }
    }

    LaunchedEffect(resetTrigger) {
        if (resetTrigger > 0) {
            launch { scaleAnim.animateTo(1f, scaleSpec) }
            launch { offsetAnim.animateTo(Offset.Zero, offsetSpec) }
        }
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .pointerInput(file) {
                    detectTapGestures(
                        onTap = { onTapRef() },
                        onDoubleTap = { tap ->
                            scope.launch {
                                if (scaleAnim.value > 1.05f) {
                                    launch { scaleAnim.animateTo(1f, scaleSpec) }
                                    launch { offsetAnim.animateTo(Offset.Zero, offsetSpec) }
                                } else {
                                    val targetScale = 2.5f
                                    val center = Offset(size.width / 2f, size.height / 2f)
                                    val rawOffset = (center - tap) * (targetScale - 1f)
                                    val maxX = size.width * (targetScale - 1f) / 2f
                                    val maxY = size.height * (targetScale - 1f) / 2f
                                    val clamped =
                                        Offset(
                                            rawOffset.x.coerceIn(-maxX, maxX),
                                            rawOffset.y.coerceIn(-maxY, maxY),
                                        )
                                    launch { scaleAnim.animateTo(targetScale, scaleSpec) }
                                    launch { offsetAnim.animateTo(clamped, offsetSpec) }
                                }
                            }
                        },
                    )
                }.pointerInput(file) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent()
                            val canceled = event.changes.any { it.isConsumed }
                            val pressedCount = event.changes.count { it.pressed }
                            val currentScale = scaleAnim.value
                            if (!canceled && pressedCount >= 1 && (pressedCount >= 2 || currentScale > 1.01f)) {
                                val rawZoom = event.calculateZoom()
                                val zoomChange = if (rawZoom.isFinite() && rawZoom > 0f) rawZoom else 1f
                                val rawPan = event.calculatePan()
                                val panChange =
                                    if (rawPan.isSpecified && rawPan.x.isFinite() && rawPan.y.isFinite()) {
                                        rawPan
                                    } else {
                                        Offset.Zero
                                    }
                                val newScale = (currentScale * zoomChange).coerceIn(1f, 5f)
                                val zoomFactor = if (currentScale > 0f) newScale / currentScale else 1f
                                val center = Offset(size.width / 2f, size.height / 2f)
                                val centroid = event.calculateCentroid(useCurrent = true)
                                val maxX = (size.width * (newScale - 1f) / 2f).coerceAtLeast(0f)
                                val maxY = (size.height * (newScale - 1f) / 2f).coerceAtLeast(0f)
                                val currentOffset =
                                    offsetAnim.value.takeIf { it.isSpecified && it.x.isFinite() && it.y.isFinite() } ?: Offset.Zero
                                val nextOffset =
                                    if (newScale <= 1.01f) {
                                        Offset.Zero
                                    } else {
                                        val zoomOffset =
                                            if (
                                                zoomFactor != 1f &&
                                                centroid.isSpecified &&
                                                centroid.x.isFinite() &&
                                                centroid.y.isFinite()
                                            ) {
                                                (center - centroid) * (zoomFactor - 1f)
                                            } else {
                                                Offset.Zero
                                            }
                                        val candidate = currentOffset * zoomFactor + zoomOffset + panChange
                                        Offset(
                                            candidate.x.coerceIn(-maxX, maxX),
                                            candidate.y.coerceIn(-maxY, maxY),
                                        )
                                    }
                                if (newScale.isFinite() && nextOffset.x.isFinite() && nextOffset.y.isFinite()) {
                                    scope.launch {
                                        scaleAnim.snapTo(newScale)
                                        offsetAnim.snapTo(nextOffset)
                                    }
                                }
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } while (event.changes.any { it.pressed })

                        if (scaleAnim.value <= 1.03f && (scaleAnim.value != 1f || offsetAnim.value != Offset.Zero)) {
                            scope.launch {
                                launch { scaleAnim.animateTo(1f, scaleSpec) }
                                launch { offsetAnim.animateTo(Offset.Zero, offsetSpec) }
                            }
                        }
                    }
                },
        contentAlignment = Alignment.Center,
    ) {
        when {
            decoded != null -> {
                val img = decoded!!
                Image(
                    bitmap = img.bitmap,
                    contentDescription = name,
                    contentScale = ContentScale.Fit,
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val sx = scaleAnim.value.takeIf { it.isFinite() && it > 0f } ?: 1f
                                val tx = offsetAnim.value.x.takeIf { it.isFinite() } ?: 0f
                                val ty = offsetAnim.value.y.takeIf { it.isFinite() } ?: 0f
                                scaleX = sx
                                scaleY = sx
                                translationX = tx
                                translationY = ty
                            },
                )
            }

            downloading -> {
                val downloadingDesc = stringResource(R.string.attachment_downloading)
                CircularProgressIndicator(
                    color = Color.White,
                    modifier = Modifier.size(36.dp).semantics { contentDescription = downloadingDesc },
                    strokeWidth = 3.dp,
                )
            }

            downloadError != null -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(horizontal = 32.dp),
                ) {
                    Text(
                        text = downloadError.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.9f),
                        textAlign = TextAlign.Center,
                    )
                    FilledTonalButton(onClick = { retryNonce++ }) {
                        Text(stringResource(R.string.error_banner_retry))
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewerActionItem(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .mintClickable(
                    enabled = enabled,
                    pressedScale = 0.92f,
                    role = Role.Button,
                    onClick = onClick,
                ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (enabled) Color.White else Color.White.copy(alpha = 0.45f),
            modifier = Modifier.size(24.dp),
        )
    }
}

private fun shareImage(
    ctx: Context,
    a: Attachment,
    actions: Actions,
) {
    val file = Attachments.path(ctx, a)
    if (file == null || !file.exists()) {
        actions.toast(ctx.getString(R.string.attachment_missing))
        return
    }
    runCatching {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
        val mime = a.mime.takeIf { it.startsWith("image/") } ?: "image/*"
        val share =
            Intent(Intent.ACTION_SEND)
                .setType(mime)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(share, a.name))
    }.onFailure {
        actions.toast(ctx.getString(R.string.attachment_failed))
    }
}
