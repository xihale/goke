package app.goke.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.goke.GokeApp
import app.goke.core.habit.HabitLogic
import app.goke.core.model.HabitCheckInStatus
import app.goke.core.model.Snapshot
import app.goke.core.recurrence.CourseExpander
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val title = intent.getStringExtra(EXTRA_TITLE) ?: return
        val taskId = intent.getStringExtra(EXTRA_TASK_ID)
        if (taskId != null && SnoozePlanner.isSnoozeIntent(intent)) {
            SnoozePlanner.markSnoozeFired(context, taskId)
        }
        val courseId = intent.getStringExtra(EXTRA_COURSE_ID)
        val habitId = intent.getStringExtra(EXTRA_HABIT_ID)
        val habitDate = intent.getStringExtra(EXTRA_HABIT_DATE)
        val app = context.applicationContext as? GokeApp
        if ((taskId == null && courseId == null && habitId == null) || app == null) {
            dispatch(context, intent, title, taskId)
            return
        }
        val courseDate = intent.getStringExtra(EXTRA_COURSE_DATE)
        val courseStartPeriod = intent.getIntExtra(EXTRA_COURSE_START_PERIOD, -1).takeIf { it > 0 }
        val courseEndPeriod = intent.getIntExtra(EXTRA_COURSE_END_PERIOD, -1).takeIf { it > 0 }
        if (app.repo.ready.value) {
            if (shouldFire(app.repo.snapshot.value, taskId, courseId, courseDate, courseStartPeriod, courseEndPeriod, habitId, habitDate)) {
                dispatch(context, intent, title, taskId)
            }
            return
        }
        val pending = goAsync()
        app.scope.launch {
            try {
                app.repo.ready.first { it }
                if (shouldFire(app.repo.snapshot.value, taskId, courseId, courseDate, courseStartPeriod, courseEndPeriod, habitId, habitDate)) {
                    dispatch(context, intent, title, taskId)
                }
            } finally {
                pending.finish()
            }
        }
    }

    private fun dispatch(
        context: Context,
        intent: Intent,
        title: String,
        taskId: String?,
    ) {
        val text = intent.getStringExtra(EXTRA_TEXT).orEmpty()
        val id = intent.getIntExtra(EXTRA_ID, title.hashCode())
        val courseId = intent.getStringExtra(EXTRA_COURSE_ID)
        val courseDate = intent.getStringExtra(EXTRA_COURSE_DATE)
        val courseStartPeriod = intent.getIntExtra(EXTRA_COURSE_START_PERIOD, -1).takeIf { it > 0 }
        val courseEndPeriod = intent.getIntExtra(EXTRA_COURSE_END_PERIOD, -1).takeIf { it > 0 }
        val insistent = intent.getBooleanExtra(EXTRA_PERSISTENT, false)
        val important = intent.getBooleanExtra(EXTRA_IMPORTANT, false)
        val digest = intent.getBooleanExtra(EXTRA_DIGEST, false)
        val digestDate = intent.getStringExtra(EXTRA_DIGEST_DATE)
        val targetAtMs = intent.getLongExtra(EXTRA_TARGET_AT_MS, 0L).takeIf { it > 0L }
        val habitId = intent.getStringExtra(EXTRA_HABIT_ID)
        val habitDate = intent.getStringExtra(EXTRA_HABIT_DATE)
        Notifications.ensureChannels(context)
        var mutedFallback = false
        if (insistent && Notifications.canPost(context)) {
            val output = ReminderAlertService.resolveCurrentAlertOutput(context)
            if (output.playAudio || output.vibrate) {
                val started =
                    ReminderAlertService.start(
                        ctx = context,
                        id = id,
                        title = title,
                        text = text,
                        taskId = taskId,
                        important = important,
                        courseId = courseId,
                        courseDate = courseDate,
                        courseStartPeriod = courseStartPeriod,
                        courseEndPeriod = courseEndPeriod,
                        targetAtMs = targetAtMs,
                    )
                if (started) return
            } else {
                mutedFallback = true
            }
        }
        val channel =
            when {
                important -> Notifications.CHANNEL_EXAM
                digest -> Notifications.CHANNEL_DIGEST
                else -> Notifications.CHANNEL_REMINDER
            }
        Notifications.post(
            ctx = context,
            id = id,
            channel = channel,
            title = title,
            text = text,
            taskId = taskId,
            insistent = insistent,
            important = important,
            courseId = courseId,
            courseDate = courseDate,
            courseStartPeriod = courseStartPeriod,
            courseEndPeriod = courseEndPeriod,
            digestDate = digestDate,
            targetAtMs = targetAtMs,
            habitId = habitId,
            habitDate = habitDate,
            mutedFallback = mutedFallback,
        )
    }

    private fun shouldFire(
        snap: Snapshot,
        taskId: String?,
        courseId: String?,
        courseDate: String?,
        courseStartPeriod: Int?,
        courseEndPeriod: Int?,
        habitId: String?,
        habitDate: String?,
    ): Boolean {
        if (taskId != null && !shouldFireTaskReminder(snap, taskId)) return false
        if (courseId != null && !shouldFireCourseReminder(snap, courseId, courseDate, courseStartPeriod, courseEndPeriod)) return false
        if (habitId != null && !shouldFireHabitReminder(snap, habitId, habitDate)) return false
        return true
    }

    private fun shouldFireHabitReminder(
        snap: Snapshot,
        habitId: String,
        habitDate: String?,
    ): Boolean {
        val habit = snap.habits.firstOrNull { it.id == habitId } ?: return false
        if (habit.deletedAt != null || habit.archived) return false
        val date = habitDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()
        if (!HabitLogic.isScheduledOn(habit, date)) return false
        val ci = HabitLogic.checkInMapFor(habit.id, snap.habitCheckIns)[date]
        val status = HabitLogic.effectiveStatus(habit, ci)
        return status != HabitCheckInStatus.COMPLETED && status != HabitCheckInStatus.SKIPPED
    }

    private fun shouldFireTaskReminder(
        snap: Snapshot,
        taskId: String,
    ): Boolean {
        val task = snap.tasks.firstOrNull { it.id == taskId } ?: return false
        return task.deletedAt == null && !task.done && !task.dropped
    }

    private fun shouldFireCourseReminder(
        snap: Snapshot,
        courseId: String,
        courseDate: String?,
        startPeriod: Int?,
        endPeriod: Int?,
    ): Boolean {
        val live = snap.live()
        val course = live.courses.firstOrNull { it.id == courseId } ?: return false
        val date = courseDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return true
        val sem = live.semesters.firstOrNull { it.id == course.semesterId } ?: live.currentSemester ?: return false
        val occs = CourseExpander.occurrences(sem, listOf(course), live.exceptions, date, date)
        return occs.any { occ ->
            occ.date == date &&
                (startPeriod == null || occ.startPeriod == startPeriod) &&
                (endPeriod == null || occ.endPeriod == endPeriod)
        }
    }

    companion object {
        const val EXTRA_TITLE = "title"
        const val EXTRA_TEXT = "text"
        const val EXTRA_ID = "id"
        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_COURSE_ID = "course_id"
        const val EXTRA_COURSE_DATE = "course_date"
        const val EXTRA_COURSE_START_PERIOD = "course_start_period"
        const val EXTRA_COURSE_END_PERIOD = "course_end_period"
        const val EXTRA_PERSISTENT = "persistent"
        const val EXTRA_IMPORTANT = "important"
        const val EXTRA_DIGEST = "digest"
        const val EXTRA_DIGEST_DATE = "digest_date"
        const val EXTRA_TARGET_AT_MS = "target_at_ms"
        const val EXTRA_HABIT_ID = "habit_id"
        const val EXTRA_HABIT_DATE = "habit_date"
    }
}
