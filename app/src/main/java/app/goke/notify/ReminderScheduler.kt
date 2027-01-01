package app.goke.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.core.app.AlarmManagerCompat
import androidx.core.content.edit
import app.goke.R
import app.goke.core.agenda.Agenda
import app.goke.core.agenda.AgendaItem
import app.goke.core.agenda.BlockItem
import app.goke.core.agenda.CourseItem
import app.goke.core.agenda.EventItem
import app.goke.core.agenda.TaskItem
import app.goke.core.habit.HabitLogic
import app.goke.core.model.Course
import app.goke.core.model.CourseNotes
import app.goke.core.model.EventKind
import app.goke.core.model.ExceptionType
import app.goke.core.model.HabitCheckInStatus
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.recurrence.CourseExpander
import app.goke.core.recurrence.CourseOccurrenceIndex
import app.goke.core.subscription.SubscribedEvent
import app.goke.core.time.SemesterCalendar
import app.goke.core.todo.TaskLogic
import app.goke.data.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import android.provider.Settings as AndroidSettings

/** 静音闹钟挂在 [MuteReceiver]， EXTRA_MUTE_KEY 只是让相邻 PendingIntent 互不覆盖的区分位。 */
private const val EXTRA_MUTE_KEY = "mute_key"
private const val ACTION_PREFIX_MUTE = "mute"

/** 一条待触发的提醒。 */
data class Reminder(
    val triggerAt: LocalDateTime,
    val title: String,
    val text: String,
    val key: String,
    /** 待办提醒才有：通知上显示「完成 / 稍后」按钮、点击直达该待办。 */
    val taskId: String? = null,
    /** 持续提醒：同一条通知的铃声循环，直到完成、稍后或关掉。 */
    val persistent: Boolean = false,
    /** 重要提醒（如考试）：走独立高优通知渠道与最高优先级。 */
    val important: Boolean = false,
    /** 课程提醒直达悬浮课程快速预览。 */
    val courseId: String? = null,
    /** 课程出现日期（用于悬浮课程快速预览定位周次与星期）。 */
    val courseDate: LocalDate? = null,
    /** 课程开始节次（调课时可能与课程默认节次不同）。 */
    val courseStartPeriod: Int? = null,
    /** 课程结束节次（调课时可能与课程默认节次不同）。 */
    val courseEndPeriod: Int? = null,
    /** 每日摘要：走温和的晨间提示音渠道。 */
    val digest: Boolean = false,
    /** 摘要通知点击后直达的目标日程日期（晚间明日预告指向次日）。 */
    val digestDate: LocalDate? = null,
    /** 目标开始节点（用于通知点击后快速稍后提醒的分段计算）。 */
    val targetAt: LocalDateTime? = null,
    /** 习惯提醒目标 ID：通知上提供直接打卡与打开详情操作。 */
    val habitId: String? = null,
    /** 习惯提醒对应的打卡日期。 */
    val habitDate: LocalDate? = null,
)

/**
 * 提醒调度：把未来 7 天内最早的若干条提醒交给 AlarmManager。
 * 数据 / 设置变化时由 [app.goke.GokeApp] 重新调度；开机、改时区时由 [BootReceiver] 触发应用进程重建。
 */
class ReminderScheduler(
    private val ctx: Context,
    private val bootCountProvider: (Context) -> Int = ::readBootCount,
) {
    private val am = checkNotNull(ctx.getSystemService(AlarmManager::class.java)) { "AlarmManager unavailable" }

    /** 一段自动静音窗口：[silent] 为 true 表示考试期间完全静音（无震动），否则为普通课程仅震动。 */
    data class MuteSlot(
        val start: LocalDateTime,
        val end: LocalDateTime,
        val silent: Boolean,
    )

    /** 提醒排期快照：提醒列表 + 精确闹钟权限 + 时区 + 启动计数。与上次相同则跳过提醒闹钟操作。 */
    private data class ReminderSchedule(
        val reminders: List<Reminder>,
        val canExact: Boolean,
        val zoneId: String,
        val bootCount: Int,
    )

    private data class EffectiveMuteStart(
        val at: LocalDateTime,
        val silent: Boolean,
    )

    private data class EffectiveMuteSlot(
        val start: EffectiveMuteStart?,
        val end: LocalDateTime?,
    )

    /** 静音槽排期快照：静音槽位 + 精确闹钟权限 + 时区 + 启动计数。与上次相同则跳过静音闹钟操作。 */
    private data class MuteSchedule(
        val mutes: List<MuteSlot>,
        val canExact: Boolean,
        val zoneId: String,
        val bootCount: Int,
    )

    private class MuteState(
        val schedule: MuteSchedule,
        val effective: List<EffectiveMuteSlot>,
    )

    @Volatile
    private var lastReminderSchedule: ReminderSchedule? = null

    @Volatile
    private var lastMuteState: MuteState? = null

    /** 清空内存与持久化排期签名（开机、升级、改时间/时区时由 [BootReceiver] 调用，强制全量重排）。 */
    fun clearPersistedSignature() {
        lastReminderSchedule = null
        lastMuteState = null
        clearPersistedSignature(ctx)
    }

    @Volatile
    private var lastClosedTaskIds: Set<String> = emptySet()

    @Volatile
    private var lastNagStoppedTaskIds: Set<String> = emptySet()

    @Volatile
    private var lastStoppedCourseNotifIds: Set<Int> = emptySet()

    @Volatile
    private var hasReconciledLingering: Boolean = false

    /**
     * 数据 / 设置变化后重新排期。挂起：整个函数跑在 [Dispatchers.Default]，
     * Agenda 展开（每门课 × 每周 occurrences）与约 200+ 次 Binder 调用不再挤主线程。
     * 计划没变时（改了与提醒无关的内容）零 Binder 调用。
     */
    suspend fun reschedule(
        snap: Snapshot,
        st: Settings,
        now: LocalDateTime = LocalDateTime.now(),
        subscribedEvents: List<SubscribedEvent> = emptyList(),
    ) = withContext(Dispatchers.Default) {
        val from = now.toLocalDate()
        // Agenda 展开只做一次：提醒与静音槽共用（旧实现 compute 和 scheduleMutes 各展开一遍 8 天）
        val days =
            Agenda.range(
                snap,
                from,
                from.plusDays(8),
                st.defaultBlockMinutes,
                includeDoneTasks = false,
                subscribedEvents = subscribedEvents,
            )
        val zone = ZoneId.systemDefault()
        val canExact = AlarmManagerCompat.canScheduleExactAlarms(am)
        val all = compute(ctx, days, snap, st, now)
        val list =
            if (all.size <= MAX) {
                all
            } else {
                val importantOnes = all.filter { it.important }
                val nonDigestOnes = all.filter { !it.important && !it.digest && it.habitId == null }
                val windowedOnes = all.filter { !it.important && (it.digest || it.habitId != null) }
                val afterImportant = (MAX - importantOnes.size).coerceAtLeast(0)
                val takenNonDigest = nonDigestOnes.take(afterImportant)
                val afterNonDigest = (afterImportant - takenNonDigest.size).coerceAtLeast(0)
                (importantOnes.take(MAX) + takenNonDigest + windowedOnes.take(afterNonDigest)).sortedBy { it.triggerAt }
            }
        val mutes = computeMuteSlots(days, st, now)
        stopLingering(snap, st, now)
        val bootCount = bootCountProvider(ctx)
        val reminderSchedule = ReminderSchedule(list, canExact, zone.id, bootCount)
        val muteSchedule = MuteSchedule(mutes, canExact, zone.id, bootCount)
        if (reminderSchedule == lastReminderSchedule && muteSchedule == lastMuteState?.schedule) return@withContext
        val sp = ctx.getSharedPreferences(SIG_PREFS_NAME, Context.MODE_PRIVATE)
        val newReminderSig = reconcileReminders(reminderSchedule, zone, sp)
        val newMuteSig = reconcileMutes(muteSchedule, now, zone, sp)
        if (newReminderSig != null || newMuteSig != null) {
            sp.edit {
                if (newReminderSig != null) putString(KEY_REMINDER_SIGNATURE, newReminderSig)
                if (newMuteSig != null) {
                    putString(KEY_MUTE_SIGNATURE, newMuteSig)
                    putBoolean(KEY_HAD_MUTES, mutes.isNotEmpty())
                }
                remove(KEY_SIGNATURE)
            }
        }
    }

    private fun reconcileReminders(
        next: ReminderSchedule,
        zone: ZoneId,
        sp: SharedPreferences,
    ): String? {
        val prev = lastReminderSchedule
        if (next == prev) return null
        val signature = computeReminderSignature(next)
        if (prev == null && sp.getString(KEY_REMINDER_SIGNATURE, null) == signature) {
            lastReminderSchedule = next
            return null
        }
        val canWarmDiff =
            prev != null &&
                prev.canExact == next.canExact &&
                prev.zoneId == next.zoneId &&
                prev.bootCount == next.bootCount
        lastReminderSchedule = next
        if (canWarmDiff) {
            val prevList = prev.reminders
            val nextList = next.reminders
            val count = maxOf(prevList.size, nextList.size)
            for (i in 0 until count) {
                val oldItem = prevList.getOrNull(i)
                val newItem = nextList.getOrNull(i)
                when {
                    oldItem == newItem -> continue
                    newItem != null -> scheduleReminderSlot(i, newItem, zone, next.canExact)
                    else -> cancelReminderSlot(i)
                }
            }
        } else {
            cancelAll()
            next.reminders.forEachIndexed { i, r ->
                scheduleReminderSlot(i, r, zone, next.canExact)
            }
        }
        return signature
    }

    private fun scheduleReminderSlot(
        index: Int,
        r: Reminder,
        zone: ZoneId,
        canExact: Boolean,
    ) {
        val notifId = if (r.persistent && r.taskId != null) persistentNotifId(r.taskId, r.key.startsWith("b")) else r.key.hashCode()
        val intent =
            Intent(ctx, ReminderReceiver::class.java)
                .putExtra(ReminderReceiver.EXTRA_TITLE, r.title)
                .putExtra(ReminderReceiver.EXTRA_TEXT, r.text)
                .putExtra(ReminderReceiver.EXTRA_ID, notifId)
                .putExtra(ReminderReceiver.EXTRA_TASK_ID, r.taskId)
                .putExtra(ReminderReceiver.EXTRA_COURSE_ID, r.courseId)
                .putExtra(ReminderReceiver.EXTRA_PERSISTENT, r.persistent)
                .putExtra(ReminderReceiver.EXTRA_IMPORTANT, r.important)
                .putExtra(ReminderReceiver.EXTRA_DIGEST, r.digest)
                .putExtra(ReminderReceiver.EXTRA_HABIT_ID, r.habitId)
                .apply {
                    r.courseDate?.let { putExtra(ReminderReceiver.EXTRA_COURSE_DATE, it.toString()) }
                    r.courseStartPeriod?.let { putExtra(ReminderReceiver.EXTRA_COURSE_START_PERIOD, it) }
                    r.courseEndPeriod?.let { putExtra(ReminderReceiver.EXTRA_COURSE_END_PERIOD, it) }
                    r.digestDate?.let { putExtra(ReminderReceiver.EXTRA_DIGEST_DATE, it.toString()) }
                    r.targetAt?.let { putExtra(ReminderReceiver.EXTRA_TARGET_AT_MS, it.atZone(zone).toInstant().toEpochMilli()) }
                    r.habitDate?.let { putExtra(ReminderReceiver.EXTRA_HABIT_DATE, it.toString()) }
                }
        val pi = PendingIntent.getBroadcast(ctx, index, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val at =
            r.triggerAt
                .atZone(zone)
                .toInstant()
                .toEpochMilli()
        runCatching {
            when {
                r.digest -> am.setWindow(AlarmManager.RTC_WAKEUP, at, DIGEST_ALARM_WINDOW_MILLIS, pi)
                r.habitId != null -> am.setWindow(AlarmManager.RTC_WAKEUP, at, HABIT_ALARM_WINDOW_MILLIS, pi)
                canExact -> am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                else -> am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            }
        }
    }

    private fun effectiveMuteSlots(
        mutes: List<MuteSlot>,
        now: LocalDateTime,
    ): List<EffectiveMuteSlot> =
        mutes.mapIndexed { i, slot ->
            val hasAdjacentNext = mutes.getOrNull(i + 1)?.start == slot.end
            EffectiveMuteSlot(
                start = if (slot.start.isAfter(now)) EffectiveMuteStart(slot.start, slot.silent) else null,
                end = if (!hasAdjacentNext && slot.end.isAfter(now)) slot.end else null,
            )
        }

    private fun reconcileMutes(
        next: MuteSchedule,
        now: LocalDateTime,
        zone: ZoneId,
        sp: SharedPreferences,
    ): String? {
        val prevState = lastMuteState
        val prev = prevState?.schedule
        if (next == prev) return null
        val signature = computeMuteSignature(next)
        val nextEffective = effectiveMuteSlots(next.mutes, now)
        if (prev == null && sp.getString(KEY_MUTE_SIGNATURE, null) == signature) {
            lastMuteState = MuteState(next, nextEffective)
            return null
        }
        val canWarmDiff =
            prev != null &&
                prev.canExact == next.canExact &&
                prev.zoneId == next.zoneId &&
                prev.bootCount == next.bootCount
        lastMuteState = MuteState(next, nextEffective)
        if (canWarmDiff) {
            val prevEffective = prevState.effective
            val count = maxOf(prevEffective.size, nextEffective.size)
            for (i in 0 until count) {
                val oldSlot = prevEffective.getOrNull(i)
                val newSlot = nextEffective.getOrNull(i)
                val oldStart = oldSlot?.start
                val newStart = newSlot?.start
                if (oldStart != newStart) {
                    if (newStart != null) {
                        scheduleMuteStart(i, newStart, zone, next.canExact)
                    } else {
                        cancelMuteSlot(MUTE_BASE + 2 * i, MuteReceiver.ACTION_MUTE)
                    }
                }
                val oldEnd = oldSlot?.end
                val newEnd = newSlot?.end
                if (oldEnd != newEnd) {
                    if (newEnd != null) {
                        scheduleMuteEnd(i, newEnd, zone, next.canExact)
                    } else {
                        cancelMuteSlot(MUTE_BASE + 2 * i + 1, MuteReceiver.ACTION_UNMUTE)
                    }
                }
            }
        } else {
            val hadMutes =
                if (prev != null) {
                    prev.mutes.isNotEmpty()
                } else {
                    sp.getBoolean(KEY_HAD_MUTES, true)
                }
            // 旧静音槽只有在上次排过（或这次要排）时才需要取消；autoMute 关闭时走这条路径清干净
            if (hadMutes || next.mutes.isNotEmpty()) cancelMutes()
            nextEffective.forEachIndexed { i, slot ->
                slot.start?.let { scheduleMuteStart(i, it, zone, next.canExact) }
                slot.end?.let { scheduleMuteEnd(i, it, zone, next.canExact) }
            }
        }
        return signature
    }

    private fun scheduleMuteStart(
        index: Int,
        start: EffectiveMuteStart,
        zone: ZoneId,
        canExact: Boolean,
    ) {
        val mode = if (start.silent) MuteReceiver.MODE_SILENT else MuteReceiver.MODE_VIBRATE
        val startPi = mutePi(ACTION_PREFIX_MUTE + index, MuteReceiver.ACTION_MUTE, MUTE_BASE + 2 * index, mode)
        runCatching {
            setAlarm(start.at, zone, canExact, startPi)
        }
    }

    private fun scheduleMuteEnd(
        index: Int,
        end: LocalDateTime,
        zone: ZoneId,
        canExact: Boolean,
    ) {
        val endPi = mutePi(ACTION_PREFIX_MUTE + index, MuteReceiver.ACTION_UNMUTE, MUTE_BASE + 2 * index + 1)
        runCatching {
            setAlarm(end, zone, canExact, endPi)
        }
    }

    private fun muteIntent(action: String): Intent = Intent(ctx, MuteReceiver::class.java).setAction(action)

    private fun mutePi(
        key: String,
        action: String,
        requestCode: Int,
        mode: String? = null,
    ): PendingIntent =
        PendingIntent.getBroadcast(
            ctx,
            requestCode,
            muteIntent(action).putExtra(EXTRA_MUTE_KEY, key).apply {
                if (mode != null) putExtra(MuteReceiver.EXTRA_MODE, mode)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun setAlarm(
        at: LocalDateTime,
        zone: ZoneId,
        canExact: Boolean,
        pi: PendingIntent,
    ) {
        val ms = at.atZone(zone).toInstant().toEpochMilli()
        if (canExact) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi)
        }
    }

    /** 待办已完成、放弃、删掉或关掉持续提醒，以及课程/排班被取消、调课或删除时，停掉还在循环的铃声并取消已排期/已弹出的提醒。 */
    private fun stopLingering(
        snap: Snapshot,
        st: Settings,
        now: LocalDateTime,
    ) {
        val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
        val isColdStart = !hasReconciledLingering
        val activeNotifIds: Set<Int>? =
            if (isColdStart && nm != null) {
                runCatching { nm.activeNotifications.mapTo(HashSet()) { it.id } }.getOrNull()
            } else if (isColdStart) {
                emptySet()
            } else {
                null
            }
        val activeSnoozeIds: Set<String> =
            if (isColdStart) {
                SnoozePlanner.activeSnoozeTaskIds(ctx)
            } else {
                emptySet()
            }
        val closedNow = HashSet<String>()
        val nagStopNow = HashSet<String>()
        val prevClosed = lastClosedTaskIds
        val prevNagStopped = lastNagStoppedTaskIds
        val activeId = ReminderAlertService.activeNotifId
        for (t in snap.tasks) {
            val closed = t.done || t.dropped || t.deletedAt != null
            if (closed) {
                closedNow += t.id
                val shouldCancelSnooze =
                    if (isColdStart) {
                        t.id in activeSnoozeIds
                    } else {
                        t.id !in prevClosed
                    }
                if (shouldCancelSnooze) {
                    SnoozePlanner.cancelSnooze(ctx, t.id)
                }
            }
            if (closed || !t.remindPersistent || t.effectiveRemindMinutes.isEmpty()) {
                nagStopNow += t.id
                val id0 = persistentNotifId(t.id, false)
                val id1 = persistentNotifId(t.id, true)
                if (isColdStart) {
                    if (activeId == id0 || activeNotifIds == null || id0 in activeNotifIds) {
                        ReminderAlertService.stop(ctx, id0)
                    }
                    if (activeId == id1 || activeNotifIds == null || id1 in activeNotifIds) {
                        ReminderAlertService.stop(ctx, id1)
                    }
                } else if (t.id !in prevNagStopped || activeId == id0 || activeId == id1) {
                    ReminderAlertService.stop(ctx, id0)
                    ReminderAlertService.stop(ctx, id1)
                }
            }
        }
        val cancelledCourseIds = cancelledCourseReminderIds(snap, st, now)
        val prevStoppedCourseIds = lastStoppedCourseNotifIds
        for (notifId in cancelledCourseIds) {
            val shouldStop =
                if (isColdStart) {
                    activeId == notifId || activeNotifIds == null || notifId in activeNotifIds
                } else {
                    notifId !in prevStoppedCourseIds || activeId == notifId
                }
            if (shouldStop) {
                ReminderAlertService.stop(ctx, notifId)
            }
        }
        lastClosedTaskIds = closedNow
        lastNagStoppedTaskIds = nagStopNow
        lastStoppedCourseNotifIds = cancelledCourseIds
        hasReconciledLingering = true
    }

    private fun cancelMutes() {
        for (i in 0 until MAX_MUTE_PAIRS) {
            cancelMuteSlot(MUTE_BASE + 2 * i, MuteReceiver.ACTION_MUTE)
            cancelMuteSlot(MUTE_BASE + 2 * i + 1, MuteReceiver.ACTION_UNMUTE)
        }
    }

    private fun cancelMuteSlot(
        requestCode: Int,
        action: String,
    ) {
        val pi =
            PendingIntent.getBroadcast(
                ctx,
                requestCode,
                muteIntent(action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
            )
        if (pi != null) {
            am.cancel(pi)
            pi.cancel()
        }
    }

    /** 自检用：[delaySeconds] 秒后发一条测试提醒（走与真实提醒相同的闹钟 → 接收器 → 通知链路）。 */
    fun scheduleTest(
        title: String,
        text: String,
        delaySeconds: Int,
    ): Boolean {
        val intent =
            Intent(ctx, ReminderReceiver::class.java)
                .putExtra(ReminderReceiver.EXTRA_TITLE, title)
                .putExtra(ReminderReceiver.EXTRA_TEXT, text)
                .putExtra(ReminderReceiver.EXTRA_ID, TEST_ID)
        val pi = PendingIntent.getBroadcast(ctx, TEST_ID, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val at = System.currentTimeMillis() + delaySeconds * 1000L
        val canExact = AlarmManagerCompat.canScheduleExactAlarms(am)
        return runCatching {
            if (canExact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }.isSuccess
    }

    private fun cancelReminderSlot(index: Int) {
        val pi =
            PendingIntent.getBroadcast(
                ctx,
                index,
                Intent(ctx, ReminderReceiver::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
            )
        if (pi != null) {
            am.cancel(pi)
            pi.cancel()
        }
    }

    private fun cancelAll() {
        for (i in 0 until MAX) {
            cancelReminderSlot(i)
        }
    }

    companion object {
        const val MAX = 40

        /** 静音闹钟对的请求码基址：提醒占用 0 until MAX，这里错开。 */
        const val MUTE_BASE = 100
        const val MAX_MUTE_PAIRS = 80

        /** 自检测试提醒的请求码，须落在 0 until MAX 之外，免得被重新调度时取消。 */
        const val TEST_ID = 9001

        /** 每日摘要闹钟窗口：允许系统在 15 分钟内合批触发并遵守 Doze 模式。 */
        internal const val DIGEST_ALARM_WINDOW_MILLIS = 15L * 60L * 1000L

        /** 习惯提醒闹钟窗口：允许系统在 15 分钟内合批触发并遵守 Doze 模式。 */
        internal const val HABIT_ALARM_WINDOW_MILLIS = 15L * 60L * 1000L
        private const val EXAM_PERSISTENT_MAX_MINUTES = 120
        private val ALL_DAY_REMIND_AT = LocalTime.of(9, 0)
        internal const val SIG_PREFS_NAME = "goke_reminder_schedule_sig"
        internal const val KEY_SIGNATURE = "schedule_sig"
        internal const val KEY_REMINDER_SIGNATURE = "reminder_schedule_sig"
        internal const val KEY_MUTE_SIGNATURE = "mute_schedule_sig"
        private const val KEY_HAD_MUTES = "had_mutes"

        fun clearPersistedSignature(ctx: Context) {
            ctx.getSharedPreferences(SIG_PREFS_NAME, Context.MODE_PRIVATE).edit {
                remove(KEY_SIGNATURE)
                remove(KEY_REMINDER_SIGNATURE)
                remove(KEY_MUTE_SIGNATURE)
            }
        }

        internal fun readBootCount(ctx: Context): Int =
            runCatching {
                AndroidSettings.Global.getInt(ctx.contentResolver, AndroidSettings.Global.BOOT_COUNT, -1)
            }.getOrDefault(-1)

        private fun computeReminderSignature(schedule: ReminderSchedule): String {
            val md = MessageDigest.getInstance("SHA-256")

            fun feed(value: String?) {
                val bytes = (value ?: "\u0000").toByteArray(Charsets.UTF_8)
                md.update(bytes)
                md.update(0x1F)
            }

            feed("v4-reminders")
            feed(schedule.bootCount.toString())
            feed(schedule.zoneId)
            feed(if (schedule.canExact) "1" else "0")
            feed(schedule.reminders.size.toString())
            for (r in schedule.reminders) {
                feed(r.triggerAt.toString())
                feed(r.title)
                feed(r.text)
                feed(r.key)
                feed(r.taskId)
                feed(if (r.persistent) "1" else "0")
                feed(if (r.important) "1" else "0")
                feed(r.courseId)
                feed(r.courseDate?.toString())
                feed(r.courseStartPeriod?.toString())
                feed(r.courseEndPeriod?.toString())
                feed(if (r.digest) "1" else "0")
                feed(r.digestDate?.toString())
                feed(r.targetAt?.toString())
                feed(r.habitId)
                feed(r.habitDate?.toString())
                md.update(0x1E)
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        private fun computeMuteSignature(schedule: MuteSchedule): String {
            val md = MessageDigest.getInstance("SHA-256")

            fun feed(value: String?) {
                val bytes = (value ?: "\u0000").toByteArray(Charsets.UTF_8)
                md.update(bytes)
                md.update(0x1F)
            }

            feed("v4-mutes")
            feed(schedule.bootCount.toString())
            feed(schedule.zoneId)
            feed(if (schedule.canExact) "1" else "0")
            feed(schedule.mutes.size.toString())
            for (m in schedule.mutes) {
                feed(m.start.toString())
                feed(m.end.toString())
                feed(if (m.silent) "1" else "0")
                md.update(0x1E)
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        /** 持续提醒的通知号。完成或关掉之后靠这个号停掉铃声，不跟触发时间走。 */
        fun persistentNotifId(
            taskId: String,
            block: Boolean,
        ): Int = ("nag:$taskId:${if (block) 1 else 0}").hashCode()

        /**
         * 计算近期已被取消/调离原时段（[ExceptionType.CANCEL] / [ExceptionType.RESCHEDULE]）
         * 或已软删除课程/排班可能遗留的通知与持续响铃 ID，供 [stopLingering] 精准清理。
         */
        internal fun cancelledCourseReminderIds(
            snap: Snapshot,
            st: Settings,
            now: LocalDateTime,
        ): Set<Int> {
            val semById = snap.semesters.associateBy { it.id }
            val courseById = snap.courses.associateBy { it.id }
            val windowFrom = now.toLocalDate().minusDays(1)
            val windowTo = now.toLocalDate().plusDays(8)
            val out = HashSet<Int>()

            fun addForOccurrence(
                course: Course,
                start: LocalDateTime,
            ) {
                val minutes =
                    buildSet {
                        addAll(course.effectiveRemindMinutes)
                        addAll(st.effectiveCourseRemindMinutes)
                        addAll(st.effectiveExamRemindMinutes)
                    }
                for (m in minutes) {
                    out += "c${course.id}$start:$m".hashCode()
                }
            }

            val activeExKeys = HashSet<Pair<String, Int>>()
            for (ex in snap.exceptions) {
                if (ex.deletedAt != null) continue
                activeExKeys += ex.courseId to ex.week
                if (ex.type != ExceptionType.CANCEL && ex.type != ExceptionType.RESCHEDULE) continue
                val course = courseById[ex.courseId] ?: continue
                val sem = semById[course.semesterId] ?: snap.currentSemester ?: continue
                val cal = SemesterCalendar(sem)
                val date = cal.dateOf(ex.week, course.dayOfWeek)
                if (date.isBefore(windowFrom) || date.isAfter(windowTo)) continue
                val startClock = course.startTime ?: cal.startTime(course.startPeriod) ?: continue
                addForOccurrence(course, date.atTime(startClock))
            }

            for (sem in snap.semesters) {
                if (sem.deletedAt != null || sem.dayOverrides.isEmpty()) continue
                val cal = SemesterCalendar(sem)
                val semCourses = snap.courses.filter { it.deletedAt == null && it.semesterId == sem.id }
                if (semCourses.isEmpty()) continue
                for (ov in sem.dayOverrides) {
                    if (ov.sourceDate.isBefore(windowFrom) || ov.sourceDate.isAfter(windowTo)) continue
                    val sourceWeek = cal.weekOf(ov.sourceDate)
                    val sourceDow = ov.sourceDate.dayOfWeek.value
                    for (course in semCourses) {
                        if (course.dayOfWeek != sourceDow || sourceWeek !in course.weeks) continue
                        if (!ov.appliesTo(course)) continue
                        if ((course.id to sourceWeek) in activeExKeys) continue
                        val startClock = course.startTime ?: cal.startTime(course.startPeriod) ?: continue
                        addForOccurrence(course, ov.sourceDate.atTime(startClock))
                    }
                }
            }

            for (course in snap.courses) {
                if (course.deletedAt == null) continue
                val sem = semById[course.semesterId] ?: snap.currentSemester ?: continue
                val occs =
                    CourseExpander.occurrences(
                        semester = sem,
                        courses = listOf(course.copy(deletedAt = null)),
                        exceptions = snap.exceptions,
                        from = windowFrom,
                        to = windowTo,
                    )
                for (occ in occs) {
                    addForOccurrence(course, occ.start)
                }
            }

            return out
        }

        /** 纯计算：未来 7 天内、晚于 now 的提醒，按触发时间排序。 */
        fun compute(
            ctx: Context,
            snap: Snapshot,
            st: Settings,
            now: LocalDateTime,
            subscribedEvents: List<SubscribedEvent> = emptyList(),
        ): List<Reminder> {
            val from = now.toLocalDate()
            return compute(
                ctx,
                Agenda.range(
                    snap,
                    from,
                    from.plusDays(8),
                    st.defaultBlockMinutes,
                    includeDoneTasks = false,
                    subscribedEvents = subscribedEvents,
                ),
                snap,
                st,
                now,
            )
        }

        /** 同上，但接受已展开的 8 天日程（调用方要与静音槽共用同一次展开时用这个）。 */
        fun compute(
            ctx: Context,
            days: Map<LocalDate, List<AgendaItem>>,
            snap: Snapshot,
            st: Settings,
            now: LocalDateTime,
        ): List<Reminder> {
            val out = mutableListOf<Reminder>()
            val semById = snap.semesters.associateBy { it.id }
            val tasksByOccBySem = HashMap<String, Map<Pair<String, Int>, List<Task>>>()
            val startDate = now.toLocalDate()
            val horizonEnd = startDate.plusDays(7)
            if (st.dailyDigest || st.eveningDigest) {
                for (offset in 0L..7L) {
                    val date = startDate.plusDays(offset)
                    if (st.dailyDigest) {
                        val summary = formatDigestSummary(ctx, days[date].orEmpty(), isEvening = false)
                        if (summary != null) {
                            out +=
                                Reminder(
                                    triggerAt = date.atTime(LocalTime.of(st.digestHour, st.digestMinute)),
                                    title = ctx.getString(R.string.digest_title),
                                    text = summary,
                                    key = "digest$date",
                                    digest = true,
                                )
                        }
                    }
                    if (st.eveningDigest) {
                        val nextDate = date.plusDays(1)
                        val summary = formatDigestSummary(ctx, days[nextDate].orEmpty(), isEvening = true)
                        if (summary != null) {
                            out +=
                                Reminder(
                                    triggerAt = date.atTime(LocalTime.of(st.eveningDigestHour, st.eveningDigestMinute)),
                                    title = ctx.getString(R.string.digest_evening_title),
                                    text = summary,
                                    key = "evening_digest$date",
                                    digest = true,
                                    digestDate = nextDate,
                                )
                        }
                    }
                }
            }
            for ((date, items) in days) {
                if (date.isAfter(horizonEnd)) continue
                for (item in items) {
                    when (item) {
                        is CourseItem -> {
                            val c = item.occ.course
                            val isExam = c.isExam
                            val isShift = c.isShift
                            val isHighPriority = isExam || isShift
                            val enabled =
                                when {
                                    isExam -> st.remindExam
                                    isShift -> st.remindExam || st.remindCourse
                                    else -> st.remindCourse
                                }
                            val customMinutes = c.effectiveRemindMinutes
                            val minutesList =
                                when {
                                    customMinutes.isNotEmpty() -> customMinutes
                                    !enabled -> emptyList()
                                    isExam -> st.effectiveExamRemindMinutes
                                    else -> st.effectiveCourseRemindMinutes
                                }
                            if (minutesList.isNotEmpty()) {
                                val loc =
                                    item.occ.room
                                        .trim()
                                        .takeIf { it.isNotEmpty() }
                                val teacher = c.teacher.trim().takeIf { st.showTeacher && it.isNotEmpty() }
                                val weekDetail =
                                    if (isHighPriority) {
                                        CourseNotes
                                            .summaryForWeek(c.note, item.occ.originalWeek)
                                            .replace("\n", " · ")
                                            .trim()
                                            .takeIf { it.isNotEmpty() }
                                    } else {
                                        null
                                    }
                                // 「课前要交」的待办一并写进提醒：只附带属于这一节具体课次的待办
                                val sem = semById[c.semesterId] ?: snap.currentSemester
                                val tasksByOcc =
                                    if (sem != null) {
                                        tasksByOccBySem.getOrPut(sem.id) {
                                            val courseIndex =
                                                if (sem == snap.currentSemester) {
                                                    snap.courseOccurrenceIndex
                                                } else {
                                                    CourseOccurrenceIndex(sem, snap.courses, snap.exceptions)
                                                }
                                            TaskLogic.tasksByOccurrence(
                                                snap.tasks,
                                                courseIndex,
                                                now,
                                            )
                                        }
                                    } else {
                                        emptyMap()
                                    }
                                val due =
                                    tasksByOcc[item.occ.course.id to item.occ.originalWeek]
                                        .orEmpty()
                                        .filter { it.dueBeforeNextClass }
                                        .map { it.title }
                                val dueText = if (due.isEmpty()) null else ctx.getString(R.string.remind_course_tasks, due.take(3).joinToString("、"))
                                val timeText = "%02d:%02d".format(item.occ.start.hour, item.occ.start.minute)
                                val detail = listOfNotNull(loc, teacher, weekDetail, dueText).joinToString(" · ")
                                val text = if (detail.isNotEmpty()) ctx.getString(R.string.remind_course_text, timeText, detail) else timeText
                                val title =
                                    if (isExam && !c.name.contains("考")) {
                                        ctx.getString(R.string.remind_exam_title, c.name)
                                    } else {
                                        c.name
                                    }
                                for (minutes in minutesList) {
                                    val persistent =
                                        if (isHighPriority) {
                                            c.remindPersistent || (st.examRemindPersistent && minutes <= EXAM_PERSISTENT_MAX_MINUTES)
                                        } else {
                                            c.remindPersistent
                                        }
                                    out +=
                                        Reminder(
                                            triggerAt = item.occ.start.minusMinutes(minutes.toLong()),
                                            title = title,
                                            text = text,
                                            key = "c${c.id}${item.occ.start}:$minutes",
                                            persistent = persistent,
                                            important = isHighPriority,
                                            courseId = c.id,
                                            courseDate = item.occ.date,
                                            courseStartPeriod = item.occ.startPeriod,
                                            courseEndPeriod = item.occ.endPeriod,
                                        )
                                }
                            }
                        }

                        is EventItem -> {
                            val e = item.event
                            val isExam = e.kind == EventKind.EXAM
                            val isShift = e.kind == EventKind.SHIFT
                            val isHighPriority = isExam || isShift
                            val enabled = (isHighPriority && st.remindExam) || (isShift && st.remindCourse) || st.remindEvent
                            val minutesList =
                                when {
                                    isExam -> e.effectiveRemindMinutes.ifEmpty { st.effectiveExamRemindMinutes }
                                    isShift -> e.effectiveRemindMinutes.ifEmpty { st.effectiveCourseRemindMinutes }
                                    else -> e.effectiveRemindMinutes
                                }
                            if (minutesList.isNotEmpty() && enabled && !(item.allDay && item.start.toLocalDate() != date)) {
                                val base = if (item.allDay) date.atTime(ALL_DAY_REMIND_AT) else item.start
                                val text = if (item.allDay) ctx.getString(R.string.all_day) else "%02d:%02d".format(item.start.hour, item.start.minute)
                                val fullText = text + (e.location.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
                                val title = if (isExam && !e.title.contains("考")) ctx.getString(R.string.remind_exam_title, e.title) else e.title
                                for (minutes in minutesList) {
                                    val persistent = isHighPriority && st.examRemindPersistent && minutes <= EXAM_PERSISTENT_MAX_MINUTES
                                    out += Reminder(base.minusMinutes(minutes.toLong()), title, fullText, "e${e.id}${item.start}:$minutes", persistent = persistent, important = isHighPriority)
                                }
                            }
                        }

                        is TaskItem -> {
                            if (item.projected) continue
                            val base = if (item.hasTime) item.due else date.atTime(ALL_DAY_REMIND_AT)
                            val examAt = if (item.hasTime) item.due else null
                            appendTaskReminders(
                                ctx = ctx,
                                st = st,
                                task = item.task,
                                base = base,
                                examAt = examAt,
                                keyPrefix = "t",
                                keyTime = item.due,
                                out = out,
                            )
                        }

                        is BlockItem -> {
                            if (item.projected) continue
                            appendTaskReminders(
                                ctx = ctx,
                                st = st,
                                task = item.task,
                                base = item.start,
                                examAt = item.start,
                                keyPrefix = "b",
                                keyTime = item.start,
                                out = out,
                            )
                        }
                    }
                }
            }
            val activeHabits = HabitLogic.activeHabits(snap.habits)
            if (activeHabits.isNotEmpty() && st.remindTask) {
                for (habit in activeHabits) {
                    val times = habit.effectiveReminderTimes
                    if (times.isEmpty()) continue
                    val checkInsByDate = HabitLogic.checkInMapFor(habit.id, snap.habitCheckIns)
                    for (offset in 0L..7L) {
                        val date = startDate.plusDays(offset)
                        if (!HabitLogic.isScheduledOn(habit, date)) continue
                        val ci = checkInsByDate[date]
                        val status = HabitLogic.effectiveStatus(habit, ci)
                        if (status == HabitCheckInStatus.COMPLETED || status == HabitCheckInStatus.SKIPPED) continue
                        val body =
                            if (habit.effectiveTarget > 1) {
                                val currentAmt = HabitLogic.effectiveAmount(habit, ci)
                                val unitSuffix = habit.unit.trim()
                                ctx.getString(R.string.remind_habit_progress_text, currentAmt, habit.effectiveTarget, unitSuffix)
                            } else {
                                ctx.getString(R.string.remind_habit_text)
                            }
                        for (time in times) {
                            val triggerAt = date.atTime(time)
                            out +=
                                Reminder(
                                    triggerAt = triggerAt,
                                    title = habit.name,
                                    text = body,
                                    key = "h${habit.id}$date:$time",
                                    habitId = habit.id,
                                    habitDate = date,
                                )
                        }
                    }
                }
            }
            return out.filter { it.triggerAt.isAfter(now) }.sortedBy { it.triggerAt }.distinctBy { it.key }
        }

        private data class DigestHighlight(
            val timed: Boolean,
            val sortTime: LocalDateTime,
            val sortPeriod: Int,
            val timeLabel: String,
            val title: String,
            val location: String,
        )

        /**
         * 格式化晨间摘要或晚间明日预告正文：按去重后的 4 类条目（考试、普通课程、其他日程、未完成非考试待办）组合本地化片段，
         * 并优先突出最早考试、其次最早课程、最后最早日程的时间、标题与地点；四类计数均为 0 时返回 null 以跳过打扰。
         */
        fun formatDigestSummary(
            ctx: Context,
            items: List<AgendaItem>,
            isEvening: Boolean,
        ): String? {
            val allDayLabel by lazy(LazyThreadSafetyMode.NONE) { ctx.getString(R.string.all_day) }
            val examHighlights = mutableListOf<DigestHighlight>()
            val courseHighlights = mutableListOf<DigestHighlight>()
            val eventHighlights = mutableListOf<DigestHighlight>()
            var examItemCount = 0
            val examTaskIds = HashSet<String>()
            val openRegularTaskIds = HashSet<String>()

            for (item in items) {
                when (item) {
                    is CourseItem -> {
                        val occ = item.occ
                        val highlight =
                            DigestHighlight(
                                timed = true,
                                sortTime = occ.start,
                                sortPeriod = occ.startPeriod,
                                timeLabel = "%02d:%02d".format(occ.start.hour, occ.start.minute),
                                title = occ.course.name.trim(),
                                location = occ.room.trim(),
                            )
                        if (occ.course.isExam) {
                            examItemCount++
                            examHighlights += highlight
                        } else {
                            courseHighlights += highlight
                        }
                    }

                    is EventItem -> {
                        val timeLabel =
                            if (item.allDay) {
                                allDayLabel
                            } else {
                                "%02d:%02d".format(item.start.hour, item.start.minute)
                            }
                        val highlight =
                            DigestHighlight(
                                timed = !item.allDay,
                                sortTime = if (item.allDay) item.start.toLocalDate().atStartOfDay() else item.start,
                                sortPeriod = Int.MAX_VALUE,
                                timeLabel = timeLabel,
                                title = item.event.title.trim(),
                                location = item.event.location.trim(),
                            )
                        if (item.event.kind == EventKind.EXAM) {
                            examItemCount++
                            examHighlights += highlight
                        } else {
                            eventHighlights += highlight
                        }
                    }

                    is TaskItem -> {
                        val task = item.task
                        if (task.done || task.dropped) continue
                        if (task.isExam) {
                            examTaskIds += task.id
                            examHighlights +=
                                DigestHighlight(
                                    timed = item.hasTime,
                                    sortTime = if (item.hasTime) item.due else item.due.toLocalDate().atStartOfDay(),
                                    sortPeriod = Int.MAX_VALUE,
                                    timeLabel = if (item.hasTime) "%02d:%02d".format(item.due.hour, item.due.minute) else allDayLabel,
                                    title = task.title.trim(),
                                    location = task.extra["location"]?.trim().orEmpty(),
                                )
                        } else {
                            openRegularTaskIds += task.id
                        }
                    }

                    is BlockItem -> {
                        val task = item.task
                        if (task.done || task.dropped) continue
                        if (task.isExam) {
                            examTaskIds += task.id
                            examHighlights +=
                                DigestHighlight(
                                    timed = true,
                                    sortTime = item.start,
                                    sortPeriod = Int.MAX_VALUE,
                                    timeLabel = "%02d:%02d".format(item.start.hour, item.start.minute),
                                    title = task.title.trim(),
                                    location = task.extra["location"]?.trim().orEmpty(),
                                )
                        } else {
                            openRegularTaskIds += task.id
                        }
                    }
                }
            }

            val examCount = examItemCount + examTaskIds.size
            val courseCount = courseHighlights.size
            val eventCount = eventHighlights.size
            val taskCount = openRegularTaskIds.size
            if (examCount + courseCount + eventCount + taskCount == 0) return null

            val highlightComparator =
                compareBy<DigestHighlight>({ !it.timed }, { it.sortTime }, { it.sortPeriod }, { it.title })
            val leadSegment =
                when {
                    examHighlights.isNotEmpty() -> {
                        val lead = examHighlights.minWith(highlightComparator)
                        if (lead.location.isNotEmpty()) {
                            ctx.getString(R.string.digest_lead_exam_with_loc, lead.timeLabel, lead.title, lead.location)
                        } else {
                            ctx.getString(R.string.digest_lead_exam_no_loc, lead.timeLabel, lead.title)
                        }
                    }

                    courseHighlights.isNotEmpty() -> {
                        val lead = courseHighlights.minWith(highlightComparator)
                        if (lead.location.isNotEmpty()) {
                            ctx.getString(R.string.digest_lead_course_with_room, lead.timeLabel, lead.title, lead.location)
                        } else {
                            ctx.getString(R.string.digest_lead_course_no_room, lead.timeLabel, lead.title)
                        }
                    }

                    eventHighlights.isNotEmpty() -> {
                        val lead = eventHighlights.minWith(highlightComparator)
                        if (lead.location.isNotEmpty()) {
                            ctx.getString(R.string.digest_lead_event_with_loc, lead.timeLabel, lead.title, lead.location)
                        } else {
                            ctx.getString(R.string.digest_lead_event_no_loc, lead.timeLabel, lead.title)
                        }
                    }

                    else -> {
                        null
                    }
                }

            val segments = mutableListOf<String>()
            if (examCount > 0) segments += ctx.getString(R.string.digest_count_exams, examCount)
            if (courseCount > 0) segments += ctx.getString(R.string.digest_count_courses, courseCount)
            if (eventCount > 0) segments += ctx.getString(R.string.digest_count_events, eventCount)
            if (leadSegment != null) segments += leadSegment
            if (taskCount > 0) segments += ctx.getString(R.string.digest_count_tasks, taskCount)

            val dayPrefix = ctx.getString(if (isEvening) R.string.digest_day_tomorrow else R.string.digest_day_today)
            segments[0] = ctx.getString(R.string.digest_summary_head, dayPrefix, segments[0])
            return segments.reduce { acc, seg -> ctx.getString(R.string.digest_summary_join, acc, seg) }
        }

        private fun appendTaskReminders(
            ctx: Context,
            st: Settings,
            task: Task,
            base: LocalDateTime,
            examAt: LocalDateTime?,
            keyPrefix: String,
            keyTime: LocalDateTime,
            out: MutableList<Reminder>,
        ) {
            val isExam = task.isExam
            val isImportant = task.isImportant
            val minutesList =
                when {
                    task.remindDisabled -> emptyList()
                    isExam -> task.effectiveRemindMinutes.ifEmpty { st.effectiveExamRemindMinutes }
                    task.dueBeforeNextClass -> task.effectiveRemindMinutes.ifEmpty { st.effectiveCourseRemindMinutes }
                    else -> task.effectiveRemindMinutes
                }
            val enabled =
                (isExam && st.remindExam) ||
                    (task.isShow && (st.showSmsEnabled || st.remindEvent || st.remindExam)) ||
                    st.remindTask ||
                    (task.source == Source.PARCEL && st.parcelEnabled)
            if (minutesList.isNotEmpty() && enabled && !task.done && !task.dropped) {
                val text = if (isExam) examTaskText(ctx, task, examAt) else ctx.getString(R.string.remind_task_text)
                for (minutes in minutesList) {
                    val persistent = task.remindPersistent || (isExam && st.examRemindPersistent && minutes <= EXAM_PERSISTENT_MAX_MINUTES)
                    out +=
                        Reminder(
                            triggerAt = base.minusMinutes(minutes.toLong()),
                            title = task.title,
                            text = text,
                            key = "$keyPrefix${task.id}$keyTime:$minutes",
                            taskId = task.id,
                            persistent = persistent,
                            important = isImportant,
                            targetAt = base,
                        )
                }
            }
        }

        private fun examTaskText(
            ctx: Context,
            t: Task,
            at: LocalDateTime?,
        ): String {
            val timePart = at?.let { "%02d:%02d".format(it.hour, it.minute) }
            val loc = t.extra["location"]?.trim()?.takeIf { it.isNotEmpty() }
            val notePart = t.note.trim().takeIf { it.isNotEmpty() }
            val detail = listOfNotNull(timePart, loc, notePart).distinct().joinToString(" · ")
            return detail.ifEmpty { ctx.getString(R.string.remind_task_text) }
        }

        /**
         * 上课 / 考试自动静音槽位计算：
         * - 普通课程：[MuteSlot.silent] = false（保持震动）。
         * - 考试课程、考试时间块与考试日程：[MuteSlot.silent] = true（完全静音，无震动）。
         * 重叠时段按扫描线合并，同时间段内完全静音优先于震动；最多保留 [MAX_MUTE_PAIRS] 段。
         */
        internal fun computeMuteSlots(
            days: Map<LocalDate, List<AgendaItem>>,
            st: Settings,
            now: LocalDateTime,
        ): List<MuteSlot> {
            if (!st.autoMute) return emptyList()
            val raw = ArrayList<MuteSlot>()
            for ((_, items) in days) {
                for (item in items) {
                    val slot =
                        when (item) {
                            is CourseItem -> {
                                val o = item.occ
                                if (o.end.isAfter(now)) MuteSlot(o.start, o.end, silent = o.course.isExam) else null
                            }

                            is BlockItem -> {
                                if (!item.projected && !item.task.done && !item.task.dropped && item.task.isExam && item.end.isAfter(item.start) && item.end.isAfter(now)) {
                                    MuteSlot(item.start, item.end, silent = true)
                                } else {
                                    null
                                }
                            }

                            is EventItem -> {
                                if (item.event.kind == EventKind.EXAM && !item.allDay && item.end.isAfter(item.start) && item.end.isAfter(now)) {
                                    MuteSlot(item.start, item.end, silent = true)
                                } else {
                                    null
                                }
                            }

                            else -> {
                                null
                            }
                        }
                    if (slot != null) raw += slot
                }
            }
            if (raw.isEmpty()) return emptyList()
            val bounds = raw.flatMap { listOf(it.start, it.end) }.distinct().sorted()
            val merged = ArrayList<MuteSlot>()
            for (i in 0 until bounds.lastIndex) {
                val a = bounds[i]
                val b = bounds[i + 1]
                if (!b.isAfter(a)) continue
                var covered = false
                var silent = false
                for (s in raw) {
                    if (!s.start.isAfter(a) && !s.end.isBefore(b)) {
                        covered = true
                        if (s.silent) {
                            silent = true
                            break
                        }
                    }
                }
                if (!covered) continue
                val prev = merged.lastOrNull()
                if (prev != null && prev.end == a && prev.silent == silent) {
                    merged[merged.lastIndex] = prev.copy(end = b)
                } else {
                    merged += MuteSlot(a, b, silent)
                }
            }
            return merged.take(MAX_MUTE_PAIRS)
        }
    }
}
