package app.goke.notify

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Resources
import android.os.PowerManager
import android.provider.Telephony
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import app.goke.R
import app.goke.core.change.Edits
import app.goke.core.model.Source
import app.goke.core.parcel.ParcelInfo
import app.goke.core.show.ShowInfo
import app.goke.core.show.ShowParser
import app.goke.gokeApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDateTime

/** 快递取件文本入库（通知监听、短信广播与短信收件箱兜底共用）：串行化解析、查重并生成待办与通知。 */
object ParcelCapture {
    private const val WAKE_LOCK_TAG = "goke:parcel_capture"
    private const val WAKE_LOCK_TIMEOUT_MS = 15_000L
    private const val SCAN_PREFS = "parcel_sms_scan"
    private const val KEY_LAST_SCAN_MS = "last_scan_ms"
    private const val KEY_SEEN_IDS = "seen_ids"
    private const val INITIAL_LOOKBACK_MS = 24L * 3600_000L
    private const val OVERLAP_MS = 60_000L
    internal const val FOREGROUND_RESUME_COOLDOWN_MS = 60_000L
    private const val MAX_SCAN_ROWS = 50
    private const val MAX_SEEN_IDS = 200

    private val mutex = Mutex()
    private val scanMutex = Mutex()
    private val _redactedDetected = MutableStateFlow(false)
    val redactedDetected: StateFlow<Boolean> = _redactedDetected.asStateFlow()

    @Volatile
    private var systemRedactedResolved: Boolean = false

    @Volatile
    private var cachedSystemRedactedMessage: String? = null

    private val systemRedactedLock = Any()

    @SuppressLint("DiscouragedApi")
    private val defaultSystemRedactedResolver: () -> String? = {
        runCatching {
            val sysRes = Resources.getSystem()
            val sysId = sysRes.getIdentifier("redacted_notification_message", "string", "android")
            if (sysId != 0) sysRes.getString(sysId).takeIf { it.isNotBlank() } else null
        }.getOrNull()
    }

    @Volatile
    private var systemRedactedResolver: () -> String? = defaultSystemRedactedResolver

    internal var onWakeLockEventForTest: ((acquired: Boolean) -> Unit)? = null

    @Volatile
    private var lastResumeScanAt: Long? = null

    @Volatile
    internal var clockForTest: (() -> Long)? = null

    private fun cooldownNowMs(): Long = clockForTest?.invoke() ?: System.currentTimeMillis()

    private fun isWithinResumeCooldown(): Boolean {
        val lastAt = lastResumeScanAt ?: return false
        val elapsed = cooldownNowMs() - lastAt
        return elapsed in 0 until FOREGROUND_RESUME_COOLDOWN_MS
    }

    internal fun resetResumeScanStateForTest() {
        lastResumeScanAt = null
        clockForTest = null
    }

    internal data class IngestResult(
        val captured: Boolean,
        val redactedDetected: Boolean,
    )

    fun hasReadSmsPermission(ctx: Context): Boolean = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    fun hasSmsPermissions(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED &&
            hasReadSmsPermission(ctx)

    internal fun acquireWakeLock(ctx: Context): PowerManager.WakeLock? =
        runCatching {
            val pm = ctx.getSystemService(PowerManager::class.java) ?: return@runCatching null
            pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
                onWakeLockEventForTest?.invoke(true)
            }
        }.getOrNull()

    internal fun releaseWakeLock(wl: PowerManager.WakeLock?) {
        runCatching {
            if (wl?.isHeld == true) {
                wl.release()
                onWakeLockEventForTest?.invoke(false)
            }
        }
    }

    private suspend inline fun <T> withWakeLock(
        ctx: Context,
        crossinline block: suspend () -> T,
    ): T {
        val wl = acquireWakeLock(ctx)
        return try {
            block()
        } finally {
            releaseWakeLock(wl)
        }
    }

    private fun getSystemRedactedMessage(): String? {
        if (systemRedactedResolved) return cachedSystemRedactedMessage
        return synchronized(systemRedactedLock) {
            if (!systemRedactedResolved) {
                cachedSystemRedactedMessage = systemRedactedResolver()
                systemRedactedResolved = true
            }
            cachedSystemRedactedMessage
        }
    }

    internal fun resetSystemRedactedMessageCacheForTest(customResolver: (() -> String?)? = null) {
        synchronized(systemRedactedLock) {
            systemRedactedResolved = false
            cachedSystemRedactedMessage = null
            systemRedactedResolver = customResolver ?: defaultSystemRedactedResolver
        }
    }

    fun isRedactedText(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        val sysText = getSystemRedactedMessage()
        if (!sysText.isNullOrBlank() && t.contains(sysText)) return true
        return t.contains("敏感通知内容") ||
            t.contains("Sensitive notification content", ignoreCase = true)
    }

    fun noteIfRedacted(text: String): Boolean {
        if (!isRedactedText(text)) return false
        _redactedDetected.value = true
        return true
    }

    suspend fun ingest(
        ctx: Context,
        text: String,
    ): Boolean = ingestCandidates(ctx, listOf(text))

    suspend fun ingestCandidates(
        ctx: Context,
        candidates: List<String>,
        smsDateMs: Long? = null,
    ): Boolean = ingestCandidatesInternal(ctx, candidates, smsDateMs, holdWakeLock = true).captured

    internal suspend fun ingestCandidatesWithResult(
        ctx: Context,
        candidates: List<String>,
        smsDateMs: Long? = null,
    ): IngestResult = ingestCandidatesInternal(ctx, candidates, smsDateMs, holdWakeLock = true)

    private suspend fun ingestCandidatesInternal(
        ctx: Context,
        candidates: List<String>,
        smsDateMs: Long?,
        holdWakeLock: Boolean,
    ): IngestResult =
        withContext(Dispatchers.Default) {
            val app = ctx.gokeApp
            val st = app.settings.value
            if (!st.smsCaptureEnabled || (!st.parcelEnabled && !st.showSmsEnabled)) {
                return@withContext IngestResult(captured = false, redactedDetected = false)
            }
            var info: ParcelInfo? = null
            var showInfo: ShowInfo? = null
            var sawRedacted = false
            val now = LocalDateTime.now()
            for (raw in candidates) {
                val t = raw.trim()
                if (t.isEmpty()) continue
                if (noteIfRedacted(t)) {
                    sawRedacted = true
                    continue
                }
                if (st.parcelEnabled && info == null) info = app.parcelRules.value.parse(t, now)
                if (st.showSmsEnabled && showInfo == null) showInfo = ShowParser.parse(t, now)
                if ((!st.parcelEnabled || info != null) && (!st.showSmsEnabled || showInfo != null)) break
            }
            if (info == null && showInfo == null) {
                return@withContext IngestResult(captured = false, redactedDetected = sawRedacted)
            }
            val persistBlock: suspend () -> Boolean = {
                app.repo.ready.first { it }
                mutex.withLock {
                    var captured = false
                    if (info != null) {
                        val rawSnap = app.repo.snapshot.value
                        val snap = rawSnap.live()
                        val dupLive =
                            snap.tasks.any {
                                it.source == Source.PARCEL &&
                                    it.extra["code"] == info.code &&
                                    it.extra["place"] == info.place &&
                                    !it.done
                            }
                        val dupHandledForSms =
                            smsDateMs != null &&
                                rawSnap.tasks.any {
                                    it.source == Source.PARCEL &&
                                        it.extra["code"] == info.code &&
                                        it.extra["place"] == info.place &&
                                        (!it.done || it.updatedAt >= smsDateMs - OVERLAP_MS)
                                }
                        if (!dupLive && !dupHandledForSms) {
                            val task = ParcelTasks.build(ctx, info)
                            val cs = Edits.save(snap, task, ctx.getString(R.string.parcel_op_desc), System.currentTimeMillis())
                            app.repo.commit(cs)
                            Notifications.postParcelCaptured(
                                ctx,
                                task.id,
                                info.code,
                                info.place.ifBlank { info.company },
                            )
                            captured = true
                        }
                    }
                    if (showInfo != null) {
                        val rawSnap = app.repo.snapshot.value
                        val snap = rawSnap.live()
                        val key = showInfo.dedupKey
                        val dupLive =
                            snap.tasks.any {
                                it.isShow &&
                                    (it.extra["showKey"] == key || (it.blockStart == showInfo.start && it.title == showInfo.title)) &&
                                    !it.done
                            }
                        val dupHandledForSms =
                            smsDateMs != null &&
                                rawSnap.tasks.any {
                                    it.isShow &&
                                        (it.extra["showKey"] == key || (it.blockStart == showInfo.start && it.title == showInfo.title)) &&
                                        (!it.done || it.updatedAt >= smsDateMs - OVERLAP_MS)
                                }
                        if (!dupLive && !dupHandledForSms) {
                            val task = ShowTasks.build(ctx, showInfo)
                            val cs = Edits.save(snap, task, ctx.getString(R.string.show_op_desc), System.currentTimeMillis())
                            app.repo.commit(cs)
                            Notifications.postShowCaptured(
                                ctx,
                                task.id,
                                showInfo.title,
                                ShowTasks.formatStart(showInfo),
                            )
                            captured = true
                        }
                    }
                    captured
                }
            }
            val captured = if (holdWakeLock) withWakeLock(ctx, persistBlock) else persistBlock()
            IngestResult(captured = captured, redactedDetected = sawRedacted)
        }

    /**
     * 兜底扫描最近收件箱短信：解决息屏锁屏隐藏通知内容、Android 15+ 敏感通知脱敏，
     * 或部分系统在息屏/后台延迟/拦截广播时漏读取件短信的问题。
     */
    suspend fun scanRecentSmsInbox(
        ctx: Context,
        respectResumeCooldown: Boolean = false,
        holdWakeLock: Boolean = true,
    ): Int {
        val appCtx = ctx.applicationContext
        val app = appCtx.gokeApp
        if (!app.settings.value.smsCaptureEnabled || !hasReadSmsPermission(appCtx)) return 0
        if (respectResumeCooldown && isWithinResumeCooldown()) return 0
        app.repo.ready.first { it }
        return scanMutex.withLock {
            if (!app.settings.value.smsCaptureEnabled || !hasReadSmsPermission(appCtx)) return@withLock 0
            if (respectResumeCooldown && isWithinResumeCooldown()) return@withLock 0
            val scanBlock: suspend () -> Int = {
                withContext(Dispatchers.IO) {
                    val sp = appCtx.getSharedPreferences(SCAN_PREFS, Context.MODE_PRIVATE)
                    val lastScanMs = sp.getLong(KEY_LAST_SCAN_MS, 0L)
                    val seenIds =
                        sp
                            .getString(KEY_SEEN_IDS, "")
                            .orEmpty()
                            .split(',')
                            .mapNotNull { it.toLongOrNull() }
                            .toMutableList()
                    val seenSet = seenIds.toHashSet()
                    val nowMs = System.currentTimeMillis()
                    val sinceMs =
                        if (lastScanMs > 0L) {
                            maxOf(lastScanMs - OVERLAP_MS, nowMs - INITIAL_LOOKBACK_MS)
                        } else {
                            nowMs - INITIAL_LOOKBACK_MS
                        }
                    val rows = mutableListOf<Triple<Long, String, Long>>()
                    var maxDate = lastScanMs
                    val queried =
                        runCatching {
                            appCtx.contentResolver
                                .query(
                                    Telephony.Sms.Inbox.CONTENT_URI,
                                    arrayOf(Telephony.Sms._ID, Telephony.Sms.BODY, Telephony.Sms.DATE),
                                    "${Telephony.Sms.DATE} >= ?",
                                    arrayOf(sinceMs.toString()),
                                    "${Telephony.Sms.DATE} ASC",
                                )?.use { cursor ->
                                    val idCol = cursor.getColumnIndex(Telephony.Sms._ID)
                                    val bodyCol = cursor.getColumnIndex(Telephony.Sms.BODY)
                                    val dateCol = cursor.getColumnIndex(Telephony.Sms.DATE)
                                    if (idCol >= 0 && bodyCol >= 0 && dateCol >= 0) {
                                        while (cursor.moveToNext() && rows.size < MAX_SCAN_ROWS) {
                                            val id = cursor.getLong(idCol)
                                            val body = cursor.getString(bodyCol).orEmpty()
                                            val date = cursor.getLong(dateCol)
                                            if (date > maxDate) maxDate = date
                                            if (id !in seenSet && body.isNotBlank()) {
                                                rows += Triple(id, body, date)
                                            }
                                        }
                                    }
                                    true
                                } ?: false
                        }.getOrDefault(false)

                    var captured = 0
                    for ((id, body, date) in rows) {
                        if (ingestCandidatesInternal(appCtx, listOf(body), smsDateMs = date, holdWakeLock = false).captured) {
                            captured++
                        }
                        if (seenSet.add(id)) seenIds += id
                    }
                    val shouldPersistCursor = rows.isNotEmpty() || (lastScanMs == 0L && queried)
                    if (shouldPersistCursor) {
                        val trimmedIds =
                            if (seenIds.size > MAX_SEEN_IDS) {
                                seenIds.takeLast(MAX_SEEN_IDS)
                            } else {
                                seenIds
                            }
                        val nextScanMs = if (queried) maxOf(maxDate, nowMs) else maxDate
                        sp.edit {
                            putLong(KEY_LAST_SCAN_MS, nextScanMs)
                            putString(KEY_SEEN_IDS, trimmedIds.joinToString(","))
                        }
                    }
                    captured
                }
            }
            val shouldHoldWakeLock = holdWakeLock && !app.uiActive.value
            val captured = if (shouldHoldWakeLock) withWakeLock(appCtx, scanBlock) else scanBlock()
            lastResumeScanAt = cooldownNowMs()
            captured
        }
    }

    @Volatile
    private var pendingCatchUpJob: Job? = null

    fun scheduleInboxCatchUp(
        ctx: Context,
        retryDelayMs: Long = 0L,
    ) {
        launchInboxCatchUp(ctx, retryDelayMs)
    }

    internal fun launchInboxCatchUp(
        ctx: Context,
        retryDelayMs: Long = 0L,
    ): Job? {
        val appCtx = ctx.applicationContext
        val app = appCtx.gokeApp
        if (!app.settings.value.smsCaptureEnabled || !hasReadSmsPermission(appCtx)) return null
        pendingCatchUpJob?.cancel()
        val job =
            app.scope.launch {
                val first = scanRecentSmsInbox(appCtx)
                if (first == 0 && retryDelayMs > 0L) {
                    delay(retryDelayMs)
                    scanRecentSmsInbox(appCtx)
                }
            }
        pendingCatchUpJob = job
        return job
    }

    internal fun cancelPendingCatchUpForTest() {
        pendingCatchUpJob?.cancel()
        pendingCatchUpJob = null
    }
}
