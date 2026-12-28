package app.goke.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.goke.core.change.Edits
import app.goke.gokeApp
import app.goke.ui.FeedbackEvent
import app.goke.ui.isClearingTodayTasks
import app.goke.widget.WidgetKit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime

/** 待办提醒通知上的「完成 / 1 小时后再提醒」按钮：不打开应用，直接处理。 */
class TaskActionReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val nid = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)
        if (intent.action == ACTION_DISMISS) {
            ReminderAlertService.stop(context, nid)
            if (nid != 0) context.getSystemService(android.app.NotificationManager::class.java).cancel(nid)
            Notifications.onReminderDismissed(context, nid)
            return
        }
        if (intent.action == ACTION_HABIT_CHECK_IN) {
            val habitId = intent.getStringExtra(EXTRA_HABIT_ID) ?: return
            val date = intent.getStringExtra(EXTRA_HABIT_DATE)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()
            val app = context.gokeApp
            val pending = goAsync()
            app.scope.launch {
                try {
                    app.repo.ready.first { it }
                    val snap = app.repo.snapshot.value
                    val habit = snap.habits.firstOrNull { it.id == habitId && it.deletedAt == null && !it.archived }
                    if (habit != null) {
                        app.feedback.play(FeedbackEvent.TASK_COMPLETE)
                        app.repo.commit(Edits.quickCheckInHabit(snap, habit, date, habit.name, System.currentTimeMillis()))
                        app.reminders.reschedule(
                            app.repo.snapshot.value,
                            app.settings.value,
                            subscribedEvents = app.calendarSubscriptions.enabledOverlayEvents(),
                        )
                        withContext(Dispatchers.Default) {
                            WidgetKit.refreshAllWidgets(app)
                        }
                    }
                } finally {
                    pending.finish()
                }
            }
            ReminderAlertService.stop(context, nid)
            if (nid != 0) context.getSystemService(android.app.NotificationManager::class.java).cancel(nid)
            Notifications.onReminderDismissed(context, nid)
            return
        }
        val taskId = intent.getStringExtra(EXTRA_TASK_ID) ?: return
        val app = context.gokeApp
        when (intent.action) {
            ACTION_DONE -> {
                val pending = goAsync()
                app.scope.launch {
                    try {
                        app.repo.ready.first { it }
                        val snap = app.repo.snapshot.value
                        val task = snap.tasks.firstOrNull { it.id == taskId && it.deletedAt == null }
                        if (task != null && !task.done) {
                            val nowDt = LocalDateTime.now()
                            val clearedToday = isClearingTodayTasks(snap, setOf(task.id), nowDt)
                            app.feedback.play(if (clearedToday) FeedbackEvent.CELEBRATE else FeedbackEvent.TASK_COMPLETE)
                            app.repo.commit(Edits.toggleTask(snap, task, true, System.currentTimeMillis(), nowDt, task.title))
                            SnoozePlanner.cancelSnooze(context, taskId)
                            app.reminders.reschedule(
                                app.repo.snapshot.value,
                                app.settings.value,
                                subscribedEvents = app.calendarSubscriptions.enabledOverlayEvents(),
                            )
                        }
                    } finally {
                        pending.finish()
                    }
                }
            }

            ACTION_SNOOZE -> {
                val title = intent.getStringExtra(ReminderReceiver.EXTRA_TITLE).orEmpty()
                val text = intent.getStringExtra(ReminderReceiver.EXTRA_TEXT).orEmpty()
                val targetAtMs = intent.getLongExtra(ReminderReceiver.EXTRA_TARGET_AT_MS, 0L).takeIf { it > 0L }
                SnoozePlanner.scheduleSnoozeAtEpoch(
                    ctx = context,
                    taskId = taskId,
                    notifId = nid,
                    title = title,
                    text = text,
                    persistent = intent.getBooleanExtra(ReminderReceiver.EXTRA_PERSISTENT, false),
                    important = intent.getBooleanExtra(ReminderReceiver.EXTRA_IMPORTANT, false),
                    triggerAtMs = System.currentTimeMillis() + SNOOZE_MS,
                    targetAtMs = targetAtMs,
                )
                return
            }
        }
        ReminderAlertService.stop(context, nid)
        if (nid != 0) context.getSystemService(android.app.NotificationManager::class.java).cancel(nid)
        Notifications.onReminderDismissed(context, nid)
    }

    companion object {
        const val ACTION_DONE = "app.goke.action.TASK_DONE"
        const val ACTION_SNOOZE = "app.goke.action.TASK_SNOOZE"
        const val ACTION_DISMISS = "app.goke.action.TASK_DISMISS"
        const val ACTION_HABIT_CHECK_IN = "app.goke.action.HABIT_CHECK_IN"
        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_HABIT_ID = "habit_id"
        const val EXTRA_HABIT_DATE = "habit_date"
        const val EXTRA_NOTIFICATION_ID = "nid"
        const val SNOOZE_MS = SnoozePlanner.DEFAULT_ACTION_SNOOZE_MS
    }
}
