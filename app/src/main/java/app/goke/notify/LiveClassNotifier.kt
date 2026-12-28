package app.goke.notify

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import androidx.core.app.AlarmManagerCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.goke.DeepLinks
import app.goke.GokeApp
import app.goke.MainActivity
import app.goke.R
import app.goke.core.model.Snapshot
import app.goke.core.recurrence.CourseExpander
import app.goke.core.recurrence.CourseOccurrence
import app.goke.core.todo.TaskLogic
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.ceil

enum class LiveClassPhase {
    UPCOMING,
    IN_PROGRESS,
}

data class LiveClassState(
    val phase: LiveClassPhase,
    val courseId: String,
    val courseName: String,
    val room: String,
    val teacher: String,
    val startPeriod: Int,
    val endPeriod: Int,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val isExam: Boolean,
    val remainingMinutes: Int,
    val elapsedMinutes: Int,
    val totalMinutes: Int,
    val nextCourseName: String? = null,
    val nextCourseRoom: String? = null,
    val pendingTaskCount: Int = 0,
    val leadWindowMinutes: Int = LiveClassNotifier.DEFAULT_LEAD_WINDOW_MINUTES,
) {
    /** 进度条最大值：上课中为课程总时长（分钟），课前倒计时为提前提醒窗口时长（分钟）。 */
    internal val progressMax: Int
        get() =
            if (phase == LiveClassPhase.IN_PROGRESS) {
                totalMinutes.coerceAtLeast(1)
            } else {
                leadWindowMinutes.coerceAtLeast(1)
            }

    /** 当前进度值：上课中正向累计（0 → 总时长），课前倒计时反向递减（窗口时长 → 0）。 */
    internal val progressValue: Int
        get() =
            if (phase == LiveClassPhase.IN_PROGRESS) {
                elapsedMinutes.coerceIn(0, progressMax)
            } else {
                remainingMinutes.coerceIn(0, progressMax)
            }

    /** 当前进度百分比（0–100）：上课中正向推进（0 → 100），课前倒计时反向递减（100 → 0）。 */
    internal val progressPercent: Int
        get() = ((progressValue * 100) / progressMax).coerceIn(0, 100)
}

/**
 * 实时课程通知（Android 16 Promoted Ongoing Notification / Live Updates，API 26–35 降级为常驻进度倒计时通知）。
 * 自动识别当前进行中或 30 分钟内即将开始的课程，无课或关闭开关时自动撤回。
 */
object LiveClassNotifier {
    const val CHANNEL_LIVE_CLASS = "live_class"
    const val NOTIFY_LIVE_CLASS_ID = 9004
    internal const val PROGRESS_ALARM_REQUEST_CODE = NOTIFY_LIVE_CLASS_ID + 1
    const val DEFAULT_LEAD_WINDOW_MINUTES = 30
    const val ACTION_REFRESH = "app.goke.action.REFRESH_LIVE_CLASS"
    internal const val ACTION_REFRESH_PROGRESS = "app.goke.action.REFRESH_LIVE_CLASS_PROGRESS"
    internal const val MIN_TIMEOUT_MILLIS = 1_000L
    internal const val PROGRESS_BUCKET_SIZE = 10
    internal const val MIN_PROGRESS_STEP_SECONDS = 5L * 60L
    private const val PHASE_ALARM_WINDOW_MILLIS = 60_000L
    private const val PROGRESS_ALARM_WINDOW_MILLIS = 60_000L
    private const val REFRESH_BUFFER_MILLIS = 1_000L
    private const val REFRESH_HORIZON_DAYS = 7L
    private const val NO_ALARM_SCHEDULED = -1L

    private val postLock = Any()
    private val receiverLock = Any()

    private data class ScreenRefreshStamp(
        val minute: LocalDateTime,
        val zoneId: ZoneId,
        val interactive: Boolean,
    )

    @Volatile
    private var lastPostedKey: LiveClassPostedKey? = null
    private var lastScheduledPhaseTriggerAtMillis: Long? = null
    private var lastScheduledProgressTriggerAtMillis: Long? = null
    private var lastScreenRefreshStamp: ScreenRefreshStamp? = null

    private var screenStateReceiver: BroadcastReceiver? = null
    private var screenStateReceiverCtx: Context? = null

    @Volatile
    internal var clockNow: () -> LocalDateTime = { LocalDateTime.now() }

    @Volatile
    internal var clockZone: () -> ZoneId = { ZoneId.systemDefault() }

    private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    /**
     * 已发出的实时课程通知内容指纹：包含课程身份、阶段、排课信息与离散进度档位（每 10% 一档）。
     * 刻意忽略逐分钟微小的 `remainingMinutes` / `elapsedMinutes` 变动与待办数量，
     * 既避免应用内频繁操作重复 `notify()` 导致 HyperBridge / 超级岛反复弹窗，
     * 又保证亮屏与上课期间系统进度条、环形进度与剩余时间能随课程推进持续更新。
     */
    internal data class LiveClassPostedKey(
        val phase: LiveClassPhase,
        val courseId: String,
        val courseName: String,
        val room: String,
        val startPeriod: Int,
        val endPeriod: Int,
        val start: LocalDateTime,
        val end: LocalDateTime,
        val isExam: Boolean,
        val nextCourseName: String?,
        val nextCourseRoom: String?,
        val progressBucket: Int,
        val zoneId: ZoneId,
    )

    private fun LiveClassState.toPostedKey(zoneId: ZoneId): LiveClassPostedKey =
        LiveClassPostedKey(
            phase = phase,
            courseId = courseId,
            courseName = courseName,
            room = room,
            startPeriod = startPeriod,
            endPeriod = endPeriod,
            start = start,
            end = end,
            isExam = isExam,
            nextCourseName = nextCourseName,
            nextCourseRoom = nextCourseRoom,
            progressBucket = progressPercent / PROGRESS_BUCKET_SIZE,
            zoneId = zoneId,
        )

    internal fun clearScheduledAlarmCache() {
        synchronized(postLock) {
            lastScheduledPhaseTriggerAtMillis = null
            lastScheduledProgressTriggerAtMillis = null
            lastScreenRefreshStamp = null
        }
    }

    internal fun clearFiredAlarmCache(action: String?) {
        synchronized(postLock) {
            when (action) {
                ACTION_REFRESH -> {
                    lastScheduledPhaseTriggerAtMillis = null
                }

                ACTION_REFRESH_PROGRESS -> {
                    lastScheduledProgressTriggerAtMillis = null
                }

                else -> {
                    lastScheduledPhaseTriggerAtMillis = null
                    lastScheduledProgressTriggerAtMillis = null
                }
            }
        }
    }

    internal fun resetPostedStateForTest(ctx: Context? = null) {
        synchronized(postLock) {
            lastPostedKey = null
            lastScheduledPhaseTriggerAtMillis = null
            lastScheduledProgressTriggerAtMillis = null
            lastScreenRefreshStamp = null
        }
        unregisterScreenStateReceiver(ctx)
        clockNow = { LocalDateTime.now() }
        clockZone = { ZoneId.systemDefault() }
    }

    internal fun isScreenStateReceiverRegistered(): Boolean =
        synchronized(receiverLock) {
            screenStateReceiver != null
        }

    internal data class LiveClassEvaluation(
        val state: LiveClassState?,
        val nextPhaseBoundaryAt: LocalDateTime?,
        val nextProgressStepAt: LocalDateTime? = null,
    )

    /**
     * 优先仅展开当日课次，仅当今日已无剩余课程时才展开 [REFRESH_HORIZON_DAYS] 天内课次；
     * 同时计算当前实时课程状态（含同日下节课与关联待办）、下一次阶段边界时间（`leadStart` / `occ.start` / `occ.end`）
     * 以及可选的亮屏中间进度更新时间。
     */
    internal fun evaluate(
        snap: Snapshot,
        now: LocalDateTime = clockNow(),
        leadWindowMinutes: Int = DEFAULT_LEAD_WINDOW_MINUTES,
    ): LiveClassEvaluation {
        val live = snap.live()
        val sem = live.currentSemester ?: return LiveClassEvaluation(state = null, nextPhaseBoundaryAt = null)
        val today = now.toLocalDate()
        val todayOccurrences =
            CourseExpander.occurrences(
                semester = sem,
                courses = live.courses,
                exceptions = live.exceptions,
                from = today,
                to = today,
            )
        val todayOcc = todayOccurrences.firstOrNull { it.end.isAfter(now) }
        val occurrences: List<CourseOccurrence>
        val occ: CourseOccurrence
        val expandedFutureHorizon: Boolean
        if (todayOcc != null) {
            occurrences = todayOccurrences
            occ = todayOcc
            expandedFutureHorizon = false
        } else {
            val futureOccurrences =
                CourseExpander.occurrences(
                    semester = sem,
                    courses = live.courses,
                    exceptions = live.exceptions,
                    from = today.plusDays(1),
                    to = today.plusDays(REFRESH_HORIZON_DAYS),
                )
            occ =
                futureOccurrences.firstOrNull { it.end.isAfter(now) }
                    ?: return LiveClassEvaluation(state = null, nextPhaseBoundaryAt = null)
            occurrences = futureOccurrences
            expandedFutureHorizon = true
        }

        val safeLeadMinutes = leadWindowMinutes.coerceAtLeast(1)
        val leadStart = occ.start.minusMinutes(safeLeadMinutes.toLong())
        val nextPhaseBoundaryAt =
            when {
                now.isBefore(leadStart) -> {
                    leadStart
                }

                now.isBefore(occ.start) -> {
                    occ.start
                }

                else -> {
                    val nextOcc =
                        occurrences.firstOrNull { it.end.isAfter(occ.end) }
                            ?: if (!expandedFutureHorizon) {
                                CourseExpander
                                    .occurrences(
                                        semester = sem,
                                        courses = live.courses,
                                        exceptions = live.exceptions,
                                        from = today.plusDays(1),
                                        to = today.plusDays(REFRESH_HORIZON_DAYS),
                                    ).firstOrNull { it.end.isAfter(occ.end) }
                            } else {
                                null
                            }
                    nextOcc?.let { upcoming ->
                        val nextLeadStart = upcoming.start.minusMinutes(safeLeadMinutes.toLong())
                        if (nextLeadStart.isAfter(occ.end)) nextLeadStart else occ.end
                    }
                }
            }
        val nextProgressStepAt =
            when {
                now.isBefore(leadStart) -> {
                    null
                }

                now.isBefore(occ.start) -> {
                    val totalWindowSeconds = safeLeadMinutes * 60L
                    val remainingSeconds = Duration.between(now, occ.start).seconds.coerceIn(0L, totalWindowSeconds)
                    val currentPercent = ((remainingSeconds * 100L) / totalWindowSeconds).toInt()
                    val nextLowerPercent =
                        if (currentPercent % PROGRESS_BUCKET_SIZE == 0) {
                            currentPercent - PROGRESS_BUCKET_SIZE
                        } else {
                            (currentPercent / PROGRESS_BUCKET_SIZE) * PROGRESS_BUCKET_SIZE
                        }
                    if (nextLowerPercent <= 0) {
                        null
                    } else {
                        val offsetFromStart = (totalWindowSeconds * nextLowerPercent) / 100L
                        val bucketAt = occ.start.minusSeconds(offsetFromStart)
                        val minStepAt = now.plusSeconds(MIN_PROGRESS_STEP_SECONDS)
                        val candidate = if (bucketAt.isBefore(minStepAt)) minStepAt else bucketAt
                        if (candidate.isAfter(now) && candidate.isBefore(occ.start)) candidate else null
                    }
                }

                else -> {
                    val totalSeconds = Duration.between(occ.start, occ.end).seconds.coerceAtLeast(1L)
                    val elapsedSeconds = Duration.between(occ.start, now).seconds.coerceIn(0L, totalSeconds)
                    val currentPercent = ((elapsedSeconds * 100L) / totalSeconds).toInt()
                    val nextBucketPercent = ((currentPercent / PROGRESS_BUCKET_SIZE) + 1) * PROGRESS_BUCKET_SIZE
                    if (nextBucketPercent >= 100) {
                        null
                    } else {
                        val nextOffsetSeconds = ceil(totalSeconds * nextBucketPercent / 100.0).toLong()
                        val bucketAt = occ.start.plusSeconds(nextOffsetSeconds)
                        val minStepAt = now.plusSeconds(MIN_PROGRESS_STEP_SECONDS)
                        val candidate = if (bucketAt.isBefore(minStepAt)) minStepAt else bucketAt
                        if (candidate.isAfter(now) && candidate.isBefore(occ.end)) candidate else null
                    }
                }
            }

        val isInProgress = !now.isBefore(occ.start) && now.isBefore(occ.end)
        val secondsUntilStart = Duration.between(now, occ.start).seconds
        val isUpcoming = secondsUntilStart > 0L && secondsUntilStart <= leadWindowMinutes * 60L
        if (!isInProgress && !isUpcoming) {
            return LiveClassEvaluation(
                state = null,
                nextPhaseBoundaryAt = nextPhaseBoundaryAt,
                nextProgressStepAt = null,
            )
        }

        val totalMinutes =
            Duration
                .between(occ.start, occ.end)
                .toMinutes()
                .toInt()
                .coerceAtLeast(1)
        val phase: LiveClassPhase
        val elapsedMinutes: Int
        val remainingMinutes: Int
        if (isInProgress) {
            phase = LiveClassPhase.IN_PROGRESS
            elapsedMinutes =
                Duration
                    .between(occ.start, now)
                    .toMinutes()
                    .toInt()
                    .coerceIn(0, totalMinutes)
            val remainingSeconds = Duration.between(now, occ.end).seconds.coerceAtLeast(1L)
            remainingMinutes = ceil(remainingSeconds / 60.0).toInt().coerceAtLeast(1)
        } else {
            phase = LiveClassPhase.UPCOMING
            elapsedMinutes = 0
            remainingMinutes = ceil(secondsUntilStart / 60.0).toInt().coerceAtLeast(1)
        }

        val following =
            occurrences
                .firstOrNull { it.end.isAfter(occ.end) }
                ?.takeIf { it.date == occ.date }
        val courseIndex =
            if (live.tasks.any { it.deletedAt == null && it.parentId == null && !it.done && it.courseId != null && it.courseWeek == null }) {
                snap.courseOccurrenceIndex
            } else {
                null
            }
        val pendingTaskCount =
            TaskLogic
                .forOccurrence(live.tasks, courseIndex, occ, now)
                .size

        val state =
            LiveClassState(
                phase = phase,
                courseId = occ.course.id,
                courseName = occ.course.name,
                room = occ.room.trim(),
                teacher = occ.course.teacher.trim(),
                startPeriod = occ.startPeriod,
                endPeriod = occ.endPeriod,
                start = occ.start,
                end = occ.end,
                isExam = occ.course.isExam,
                remainingMinutes = remainingMinutes,
                elapsedMinutes = elapsedMinutes,
                totalMinutes = totalMinutes,
                nextCourseName =
                    following
                        ?.course
                        ?.name
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() },
                nextCourseRoom = following?.room?.trim()?.takeIf { it.isNotEmpty() },
                pendingTaskCount = pendingTaskCount,
                leadWindowMinutes = leadWindowMinutes,
            )
        return LiveClassEvaluation(
            state = state,
            nextPhaseBoundaryAt = nextPhaseBoundaryAt,
            nextProgressStepAt = nextProgressStepAt,
        )
    }

    /**
     * 纯状态解析：从当前课表快照中提取正在进行或 [leadWindowMinutes] 分钟内即将开始的课程。
     * 无符合条件的课程时返回 null。
     */
    fun resolve(
        snap: Snapshot,
        now: LocalDateTime = clockNow(),
        leadWindowMinutes: Int = DEFAULT_LEAD_WINDOW_MINUTES,
    ): LiveClassState? = evaluate(snap, now, leadWindowMinutes).state

    fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val channel =
            NotificationChannel(
                CHANNEL_LIVE_CLASS,
                ctx.getString(R.string.channel_live_class),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = ctx.getString(R.string.channel_live_class_desc)
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        nm.createNotificationChannel(channel)
    }

    /**
     * 计算下一次需要切换阶段的时间边界（`leadStart` / `occ.start` / `occ.end` 或下节课 `leadStart`）：
     * - 尚未进入课前窗口：在 `occ.start - leadWindowMinutes` 触发，展示「即将上课」
     * - 即将上课阶段：在 `occ.start` 触发，切换为「上课中」
     * - 上课中阶段：若下节课在 `occ.end + leadWindowMinutes` 内开始则在 `occ.end` 切换；
     *   否则依赖通知 `setTimeoutAfter` 自动撤回，并直接预约下节课的 `leadStart`（视野内无后续课程时返回 null）
     */
    internal fun nextRefreshAt(
        snap: Snapshot,
        now: LocalDateTime = clockNow(),
        leadWindowMinutes: Int = DEFAULT_LEAD_WINDOW_MINUTES,
    ): LocalDateTime? = evaluate(snap, now, leadWindowMinutes).nextPhaseBoundaryAt

    /**
     * 根据最新课表快照刷新实时课程通知，并分别预约：
     * - 阶段边界的非唤醒 `RTC` 闹钟；
     * - 亮屏且通知激活时的非唤醒 `RTC` 中间进度刷新闹钟。
     * 挂起并切至 [dispatcher]（默认 [Dispatchers.Default]）执行，避免课程展开与通知/闹钟 Binder 调用阻塞主线程；
     * 当 [enabled] 为 false 或当前无进行中/即将开始的课程时，自动清除已有通知并注销亮屏监听。
     */
    suspend fun refresh(
        ctx: Context,
        snap: Snapshot,
        enabled: Boolean,
        now: LocalDateTime = clockNow(),
        zoneId: ZoneId = clockZone(),
        dispatcher: CoroutineDispatcher = Dispatchers.Default,
    ): LiveClassState? =
        withContext(dispatcher) {
            synchronized(postLock) {
                if (!enabled) {
                    dismiss(ctx)
                    return@withContext null
                }
                if (!Notifications.canPost(ctx)) {
                    lastPostedKey = null
                    cancelScheduledRefresh(ctx)
                    unregisterScreenStateReceiver(ctx)
                    return@withContext null
                }
                val evaluation = evaluate(snap, now)
                val state = evaluation.state
                if (state == null) {
                    lastPostedKey = null
                    runCatching { NotificationManagerCompat.from(ctx).cancel(NOTIFY_LIVE_CLASS_ID) }
                    if (lastScheduledProgressTriggerAtMillis != NO_ALARM_SCHEDULED) {
                        cancelProgressRefresh(ctx)
                    }
                    unregisterScreenStateReceiver(ctx)
                    scheduleRefreshAt(ctx, evaluation.nextPhaseBoundaryAt, zoneId)
                    return@withContext null
                }
                val postedKey = state.toPostedKey(zoneId)
                if (lastPostedKey != postedKey) {
                    ensureChannel(ctx)
                    val nowEpochMillis = now.atZone(zoneId).toInstant().toEpochMilli()
                    val notification =
                        if (Build.VERSION.SDK_INT >= 36) {
                            try {
                                buildPromotedNotification(ctx, state, zoneId, nowEpochMillis)
                            } catch (_: LinkageError) {
                                buildCompatNotification(ctx, state, zoneId, nowEpochMillis)
                            }
                        } else {
                            buildCompatNotification(ctx, state, zoneId, nowEpochMillis)
                        }
                    val posted =
                        runCatching { NotificationManagerCompat.from(ctx).notify(NOTIFY_LIVE_CLASS_ID, notification) }.isSuccess
                    lastPostedKey = if (posted) postedKey else null
                }
                ensureScreenStateReceiverRegistered(ctx)
                scheduleRefreshAt(ctx, evaluation.nextPhaseBoundaryAt, zoneId)
                scheduleProgressRefreshAt(ctx, evaluation.nextProgressStepAt, zoneId)
                state
            }
        }

    fun dismiss(ctx: Context) {
        synchronized(postLock) {
            lastPostedKey = null
            runCatching { NotificationManagerCompat.from(ctx).cancel(NOTIFY_LIVE_CLASS_ID) }
            cancelScheduledRefresh(ctx)
            unregisterScreenStateReceiver(ctx)
        }
    }

    internal fun isInteractive(ctx: Context): Boolean {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isInteractive
    }

    private fun scheduleRefreshAt(
        ctx: Context,
        nextPhaseBoundaryAt: LocalDateTime?,
        zoneId: ZoneId,
    ) {
        if (nextPhaseBoundaryAt == null) {
            if (lastScheduledPhaseTriggerAtMillis != NO_ALARM_SCHEDULED) {
                cancelPhaseBoundaryRefresh(ctx)
            }
            return
        }
        val triggerAtMillis = nextPhaseBoundaryAt.atZone(zoneId).toInstant().toEpochMilli() + REFRESH_BUFFER_MILLIS
        if (lastScheduledPhaseTriggerAtMillis == triggerAtMillis) return
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = refreshPendingIntent(ctx)
        val scheduled =
            runCatching {
                val canExact = AlarmManagerCompat.canScheduleExactAlarms(am)
                if (canExact) {
                    am.setExact(AlarmManager.RTC, triggerAtMillis, pi)
                } else {
                    am.setWindow(AlarmManager.RTC, triggerAtMillis, PHASE_ALARM_WINDOW_MILLIS, pi)
                }
            }.isSuccess
        if (scheduled) {
            lastScheduledPhaseTriggerAtMillis = triggerAtMillis
        }
    }

    private fun scheduleProgressRefreshAt(
        ctx: Context,
        nextProgressStepAt: LocalDateTime?,
        zoneId: ZoneId,
    ) {
        if (nextProgressStepAt == null || !isInteractive(ctx)) {
            if (lastScheduledProgressTriggerAtMillis != NO_ALARM_SCHEDULED) {
                cancelProgressRefresh(ctx)
            }
            return
        }
        val triggerAtMillis = nextProgressStepAt.atZone(zoneId).toInstant().toEpochMilli() + REFRESH_BUFFER_MILLIS
        if (lastScheduledProgressTriggerAtMillis == triggerAtMillis) return
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = progressRefreshPendingIntent(ctx)
        val scheduled =
            runCatching {
                am.setWindow(AlarmManager.RTC, triggerAtMillis, PROGRESS_ALARM_WINDOW_MILLIS, pi)
            }.isSuccess
        if (scheduled) {
            lastScheduledProgressTriggerAtMillis = triggerAtMillis
        }
    }

    internal fun cancelScheduledRefresh(ctx: Context) {
        synchronized(postLock) {
            cancelPhaseBoundaryRefresh(ctx)
            cancelProgressRefresh(ctx)
            lastScheduledPhaseTriggerAtMillis = null
            lastScheduledProgressTriggerAtMillis = null
            lastScreenRefreshStamp = null
        }
    }

    private fun cancelPhaseBoundaryRefresh(ctx: Context) {
        synchronized(postLock) {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            if (am != null) {
                runCatching { am.cancel(refreshPendingIntent(ctx)) }
            }
            lastScheduledPhaseTriggerAtMillis = NO_ALARM_SCHEDULED
        }
    }

    internal fun cancelProgressRefresh(ctx: Context) {
        synchronized(postLock) {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            if (am != null) {
                runCatching { am.cancel(progressRefreshPendingIntent(ctx)) }
            }
            lastScheduledProgressTriggerAtMillis = NO_ALARM_SCHEDULED
        }
    }

    private fun refreshPendingIntent(ctx: Context): PendingIntent =
        PendingIntent.getBroadcast(
            ctx,
            NOTIFY_LIVE_CLASS_ID,
            Intent(ctx, LiveClassRefreshReceiver::class.java).setAction(ACTION_REFRESH),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun progressRefreshPendingIntent(ctx: Context): PendingIntent =
        PendingIntent.getBroadcast(
            ctx,
            PROGRESS_ALARM_REQUEST_CODE,
            Intent(ctx, LiveClassRefreshReceiver::class.java).setAction(ACTION_REFRESH_PROGRESS),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun ensureScreenStateReceiverRegistered(ctx: Context) {
        val appCtx = ctx.applicationContext ?: ctx
        synchronized(receiverLock) {
            if (screenStateReceiver != null) return
            val receiver =
                object : BroadcastReceiver() {
                    override fun onReceive(
                        context: Context,
                        intent: Intent?,
                    ) {
                        when (intent?.action) {
                            Intent.ACTION_SCREEN_OFF -> {
                                synchronized(postLock) {
                                    lastScreenRefreshStamp = null
                                    cancelProgressRefresh(context)
                                }
                            }

                            Intent.ACTION_SCREEN_ON,
                            Intent.ACTION_USER_PRESENT,
                            -> {
                                val stamp =
                                    ScreenRefreshStamp(
                                        minute = clockNow().truncatedTo(ChronoUnit.MINUTES),
                                        zoneId = clockZone(),
                                        interactive = isInteractive(context),
                                    )
                                val shouldSkip =
                                    synchronized(postLock) {
                                        if (lastScreenRefreshStamp == stamp) {
                                            true
                                        } else {
                                            lastScreenRefreshStamp = stamp
                                            false
                                        }
                                    }
                                if (shouldSkip) return
                                val app = context.applicationContext as? GokeApp ?: return
                                app.scope.launch {
                                    if (!app.repo.ready.value) {
                                        app.repo.ready.first { it }
                                    }
                                    refresh(app, app.repo.snapshot.value, app.settings.value.liveClassEnabled)
                                }
                            }
                        }
                    }
                }
            val filter =
                IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_USER_PRESENT)
                    addAction(Intent.ACTION_SCREEN_OFF)
                }
            val registered =
                runCatching {
                    ContextCompat.registerReceiver(
                        appCtx,
                        receiver,
                        filter,
                        ContextCompat.RECEIVER_NOT_EXPORTED,
                    )
                }.isSuccess
            if (registered) {
                screenStateReceiver = receiver
                screenStateReceiverCtx = appCtx
            }
        }
    }

    private fun unregisterScreenStateReceiver(ctx: Context? = null) {
        synchronized(receiverLock) {
            val receiver = screenStateReceiver ?: return
            val targetCtx = screenStateReceiverCtx ?: ctx?.applicationContext ?: ctx
            screenStateReceiver = null
            screenStateReceiverCtx = null
            if (targetCtx != null) {
                runCatching { targetCtx.unregisterReceiver(receiver) }
            }
        }
    }

    internal fun buildPromotedNotification(
        ctx: Context,
        state: LiveClassState,
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowEpochMillis: Long = System.currentTimeMillis(),
    ): Notification {
        val body = formatBody(ctx, state)
        val expandedDetail = formatExpandedDetail(ctx, state)
        val shortText = formatShortCriticalText(ctx, state)
        val targetEpochMillis = targetMillis(state, zoneId)
        val timeoutMillis = (targetEpochMillis - nowEpochMillis).coerceAtLeast(MIN_TIMEOUT_MILLIS)
        val accentColor = ContextCompat.getColor(ctx, R.color.widget_accent)
        val progressSegment =
            NotificationCompat.ProgressStyle
                .Segment(state.progressMax)
                .setColor(accentColor)
        val progressStyle =
            NotificationCompat
                .ProgressStyle()
                .setStyledByProgress(true)
                .setProgressIndeterminate(false)
                .setProgressSegments(listOf(progressSegment))
                .setProgress(state.progressValue)

        return NotificationCompat
            .Builder(ctx, CHANNEL_LIVE_CLASS)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(accentColor)
            .setContentTitle(state.courseName)
            .setContentText(body)
            .setContentIntent(openCourseIntent(ctx, state.courseId))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setRequestPromotedOngoing(true)
            .setShortCriticalText(shortText)
            .setShowWhen(true)
            .setWhen(targetEpochMillis)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setTimeoutAfter(timeoutMillis)
            .setStyle(progressStyle)
            .apply {
                if (expandedDetail != null) {
                    setSubText(expandedDetail)
                }
                OemIslandAdapter.applyHyperOsExtras(
                    ctx = ctx,
                    builder = this,
                    state = state,
                    accentColor = accentColor,
                    targetEpochMillis = targetEpochMillis,
                    nowEpochMillis = nowEpochMillis,
                )
            }.build()
    }

    internal fun buildCompatNotification(
        ctx: Context,
        state: LiveClassState,
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowEpochMillis: Long = System.currentTimeMillis(),
    ): Notification {
        val body = formatBody(ctx, state)
        val expandedDetail = formatExpandedDetail(ctx, state)
        val targetEpochMillis = targetMillis(state, zoneId)
        val timeoutMillis = (targetEpochMillis - nowEpochMillis).coerceAtLeast(MIN_TIMEOUT_MILLIS)
        val accentColor = ContextCompat.getColor(ctx, R.color.widget_accent)

        return NotificationCompat
            .Builder(ctx, CHANNEL_LIVE_CLASS)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(accentColor)
            .setContentTitle(state.courseName)
            .setContentText(body)
            .setContentIntent(openCourseIntent(ctx, state.courseId))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setShowWhen(true)
            .setWhen(targetEpochMillis)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setTimeoutAfter(timeoutMillis)
            .apply {
                if (expandedDetail != null) {
                    setStyle(
                        NotificationCompat
                            .BigTextStyle()
                            .bigText("$body\n$expandedDetail"),
                    )
                }
                setProgress(state.progressMax, state.progressValue, false)
                OemIslandAdapter.applyHyperOsExtras(
                    ctx = ctx,
                    builder = this,
                    state = state,
                    accentColor = accentColor,
                    targetEpochMillis = targetEpochMillis,
                    nowEpochMillis = nowEpochMillis,
                )
            }.build()
    }

    private fun openCourseIntent(
        ctx: Context,
        courseId: String,
    ): PendingIntent =
        PendingIntent.getActivity(
            ctx,
            NOTIFY_LIVE_CLASS_ID,
            Intent(Intent.ACTION_VIEW, DeepLinks.courseUri(courseId), ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun targetMillis(
        state: LiveClassState,
        zoneId: ZoneId,
    ): Long {
        val target = if (state.phase == LiveClassPhase.IN_PROGRESS) state.end else state.start
        return target.atZone(zoneId).toInstant().toEpochMilli()
    }

    internal fun formatPhaseLabel(
        ctx: Context,
        state: LiveClassState,
    ): String =
        when (state.phase) {
            LiveClassPhase.UPCOMING -> {
                ctx.getString(if (state.isExam) R.string.live_class_exam_upcoming else R.string.live_class_phase_upcoming)
            }

            LiveClassPhase.IN_PROGRESS -> {
                ctx.getString(if (state.isExam) R.string.live_class_exam_in_progress else R.string.live_class_phase_in_progress)
            }
        }

    internal fun formatBody(
        ctx: Context,
        state: LiveClassState,
    ): String {
        val phaseLabel = formatPhaseLabel(ctx, state)
        val startStr = state.start.format(TIME_FMT)
        val timeText =
            if (state.phase == LiveClassPhase.IN_PROGRESS) {
                val endStr = state.end.format(TIME_FMT)
                ctx.getString(R.string.live_class_time_range, startStr, endStr)
            } else {
                startStr
            }
        return if (state.room.isNotEmpty()) {
            ctx.getString(R.string.live_class_body_room_time, phaseLabel, state.room, timeText)
        } else {
            ctx.getString(R.string.live_class_body_time_only, phaseLabel, timeText)
        }
    }

    internal fun formatExpandedDetail(
        ctx: Context,
        state: LiveClassState,
    ): String? {
        val nextText =
            state.nextCourseName?.let { nextName ->
                val nextRoom = state.nextCourseRoom
                if (nextRoom.isNullOrEmpty()) {
                    ctx.getString(R.string.live_class_next_prefix, nextName)
                } else {
                    ctx.getString(R.string.live_class_next_with_room, nextName, nextRoom)
                }
            }
        val taskText =
            if (state.pendingTaskCount > 0) {
                ctx.getString(R.string.live_class_pending_tasks, state.pendingTaskCount)
            } else {
                null
            }
        return when {
            nextText != null && taskText != null -> ctx.getString(R.string.live_class_sub_join, nextText, taskText)
            nextText != null -> nextText
            else -> taskText
        }
    }

    internal fun formatShortCriticalText(
        ctx: Context,
        state: LiveClassState,
    ): String =
        when (state.phase) {
            LiveClassPhase.UPCOMING -> ctx.getString(R.string.live_class_short_upcoming, state.remainingMinutes)
            LiveClassPhase.IN_PROGRESS -> ctx.getString(R.string.live_class_short_remaining, state.remainingMinutes)
        }
}
