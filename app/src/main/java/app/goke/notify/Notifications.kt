package app.goke.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import app.goke.BuildConfig
import app.goke.DeepLinks
import app.goke.GokeApp
import app.goke.MainActivity
import app.goke.R
import app.goke.core.jxfw.JxfwGrade
import app.goke.core.jxfw.JxfwNotice
import app.goke.hotwater.HotWaterShowerRecord
import app.goke.sync.PeriodicSync
import app.goke.widget.WidgetOverlayActivity
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

/** 通知渠道与发送。 */
object Notifications {
    const val CHANNEL_REMINDER = "reminder_v3"
    const val CHANNEL_DIGEST = "digest_reminder"
    const val CHANNEL_EXAM = "exam_reminder_v4"
    internal val REMINDER_CHANNELS = setOf(CHANNEL_REMINDER, CHANNEL_EXAM, CHANNEL_DIGEST)
    private val LEGACY_CHANNELS = listOf("reminder", "reminder_v2", "exam_reminder", "exam_reminder_v2", "exam_reminder_v3")
    const val CHANNEL_PARCEL = "parcel"
    const val CHANNEL_HOT_WATER = "hot_water"
    const val CHANNEL_JXFW_NOTICE = "jxfw_notice"
    const val CHANNEL_JXFW_GRADE = "jxfw_grade_v1"
    const val CHANNEL_QUICK = "quickadd"
    const val CHANNEL_LAN_WEB = "lan_web"
    const val CHANNEL_FOCUS_TIMER = "focus_timer"
    const val CHANNEL_FOCUS_ALERT = "focus_alert"
    const val NOTIFY_JXFW_NOTICE_ID = 7423
    const val NOTIFY_JXFW_GRADE_ID = 7424
    const val NOTIFY_QUICK_ID = 9002
    const val NOTIFY_LAN_WEB_ID = 9003
    const val NOTIFY_FOCUS_TIMER_ID = 9004
    const val NOTIFY_FOCUS_ALERT_ID = 9005
    const val NOTIFY_FOCUS_STATUS_ID = 9006
    private const val BURST_COOLDOWN_MS = 3_000L
    private const val VOLUME_DISMISS_WINDOW_MS = 10 * 60_000L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val postedReminderIds: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    private val channelsLock = Any()

    @Volatile
    private var ensuredAppCtxIdentity: Int = 0

    @Volatile
    private var ensuredVersionCode: Int = Int.MIN_VALUE

    @Volatile
    private var lastOrdinaryAlertAtMs: Long = 0L

    @Volatile
    private var activeFallbackRingtone: Ringtone? = null

    @Volatile
    private var volumeDismissWatcher: VolumeDismissWatcher? = null

    private var volumeDismissTimeout: Runnable? = null

    fun ensureChannels(
        ctx: Context,
        force: Boolean = false,
    ) {
        val appCtx = ctx.applicationContext ?: ctx
        val versionCode = BuildConfig.VERSION_CODE
        val identity = System.identityHashCode(appCtx)
        if (!force && ensuredVersionCode == versionCode && ensuredAppCtxIdentity == identity) return
        synchronized(channelsLock) {
            if (!force && ensuredVersionCode == versionCode && ensuredAppCtxIdentity == identity) return
            val sp = appCtx.getSharedPreferences(PeriodicSync.GUARD_PREFS_NAME, Context.MODE_PRIVATE)
            if (!force && sp.getInt(GokeApp.KEY_CHANNELS_VERSION_CODE, -1) == versionCode) {
                ensuredAppCtxIdentity = identity
                ensuredVersionCode = versionCode
                return
            }
            val nm = appCtx.getSystemService(NotificationManager::class.java) ?: return
            // 清理旧渠道，确保升级用户也能切换至新版现代提示音配置
            runCatching {
                for (legacyId in LEGACY_CHANNELS) {
                    nm.deleteNotificationChannel(legacyId)
                }
            }
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_REMINDER, appCtx.getString(R.string.channel_reminder), NotificationManager.IMPORTANCE_HIGH)
                    .apply {
                        description = appCtx.getString(R.string.channel_reminder_desc)
                        setSound(normalChimeUri(appCtx), notifAudioAttributes())
                        enableVibration(true)
                        vibrationPattern = longArrayOf(0L, 140L)
                        enableLights(true)
                        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    },
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_DIGEST, appCtx.getString(R.string.channel_digest), NotificationManager.IMPORTANCE_HIGH)
                    .apply {
                        description = appCtx.getString(R.string.channel_digest_desc)
                        setSound(digestChimeUri(appCtx), notifAudioAttributes())
                        enableVibration(true)
                        vibrationPattern = longArrayOf(0L, 80L)
                        enableLights(true)
                        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    },
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_EXAM, appCtx.getString(R.string.channel_exam), NotificationManager.IMPORTANCE_HIGH).apply {
                    description = appCtx.getString(R.string.channel_exam_desc)
                    setSound(urgentChimeUri(appCtx), notifAudioAttributes())
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0L, 500L, 250L, 500L)
                    enableLights(true)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                },
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_PARCEL, appCtx.getString(R.string.channel_parcel), NotificationManager.IMPORTANCE_DEFAULT),
            )
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_HOT_WATER,
                    appCtx.getString(R.string.channel_hot_water),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ),
            )
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_JXFW_NOTICE,
                    appCtx.getString(R.string.channel_jxfw_notice),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = appCtx.getString(R.string.channel_jxfw_notice_desc)
                },
            )
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_JXFW_GRADE,
                    appCtx.getString(R.string.channel_jxfw_grade),
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = appCtx.getString(R.string.channel_jxfw_grade_desc)
                    setSound(urgentChimeUri(appCtx), notifAudioAttributes())
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0L, 500L, 250L, 500L)
                    enableLights(true)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                },
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_QUICK, appCtx.getString(R.string.channel_quick), NotificationManager.IMPORTANCE_LOW).apply {
                    setShowBadge(false)
                },
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_LAN_WEB, appCtx.getString(R.string.channel_lan_web), NotificationManager.IMPORTANCE_LOW)
                    .apply {
                        setShowBadge(false)
                    },
            )
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_FOCUS_TIMER,
                    appCtx.getString(R.string.channel_focus_timer),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = appCtx.getString(R.string.channel_focus_timer_desc)
                    setShowBadge(false)
                },
            )
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_FOCUS_ALERT,
                    appCtx.getString(R.string.channel_focus_alert),
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = appCtx.getString(R.string.channel_focus_alert_desc)
                    setSound(normalChimeUri(appCtx), notifAudioAttributes())
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0L, 180L, 120L, 180L)
                    enableLights(true)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                },
            )
            sp.edit { putInt(GokeApp.KEY_CHANNELS_VERSION_CODE, versionCode) }
            ensuredAppCtxIdentity = identity
            ensuredVersionCode = versionCode
        }
    }

    /** 常驻通知栏的「快速添加待办」入口：点按进新建页。若通知已在状态栏展示则不重复 notify，避免触发 HyperBridge 岛闪烁。 */
    fun postQuickAdd(ctx: Context) {
        if (!canPost(ctx)) return
        if (isNotificationActive(ctx, NOTIFY_QUICK_ID)) return
        val open =
            PendingIntent.getActivity(
                ctx,
                NOTIFY_QUICK_ID,
                Intent(Intent.ACTION_VIEW, DeepLinks.addUri(), ctx, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val n =
            NotificationCompat
                .Builder(ctx, CHANNEL_QUICK)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(ctx.getString(R.string.quick_notif_title))
                .setContentText(ctx.getString(R.string.quick_notif_text))
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setPriority(NotificationCompat.PRIORITY_LOW)
        runCatching { NotificationManagerCompat.from(ctx).notify(NOTIFY_QUICK_ID, n.build()) }
    }

    private fun isNotificationActive(
        ctx: Context,
        id: Int,
    ): Boolean {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return false
        return runCatching { nm.activeNotifications.any { it.id == id } }.getOrDefault(false)
    }

    fun cancelQuickAdd(ctx: Context) {
        NotificationManagerCompat.from(ctx).cancel(NOTIFY_QUICK_ID)
    }

    /** 局域网电脑端管理运行时的常驻前台通知，展示访问地址、连接码与「停止」按钮。 */
    fun buildLanWebNotification(
        ctx: Context,
        url: String,
        pin: String,
        stopIntent: PendingIntent,
    ): Notification {
        val open =
            PendingIntent.getActivity(
                ctx,
                NOTIFY_LAN_WEB_ID,
                Intent(ctx, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val text = ctx.getString(R.string.lan_web_notif_text, url, pin)
        return NotificationCompat
            .Builder(ctx, CHANNEL_LAN_WEB)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(ctx.getString(R.string.lan_web_notif_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, ctx.getString(R.string.lan_web_notif_stop), stopIntent)
            .build()
    }

    fun updateLanWebNotification(
        ctx: Context,
        url: String,
        pin: String,
        stopIntent: PendingIntent,
    ) {
        if (!canPost(ctx)) return
        ensureChannels(ctx)
        runCatching {
            NotificationManagerCompat.from(ctx).notify(
                NOTIFY_LAN_WEB_ID,
                buildLanWebNotification(ctx, url, pin, stopIntent),
            )
        }
    }

    fun cancelLanWebNotification(ctx: Context) {
        runCatching { NotificationManagerCompat.from(ctx).cancel(NOTIFY_LAN_WEB_ID) }
    }

    /** 专注计时进行时的常驻前台通知，利用系统 chronometer 原生展示倒计时或正计时。 */
    fun buildFocusTimerNotification(
        ctx: Context,
        taskId: String,
        taskTitle: String,
        subtitle: String,
        isRunning: Boolean,
        isCountdown: Boolean,
        chronometerBaseMs: Long?,
        pauseResumeLabel: String,
        pauseResumeIntent: PendingIntent,
        secondaryActionLabel: String,
        secondaryActionIntent: PendingIntent,
    ): Notification {
        val open =
            PendingIntent.getActivity(
                ctx,
                NOTIFY_FOCUS_TIMER_ID,
                Intent(Intent.ACTION_VIEW, DeepLinks.focusTimerUri(taskId), ctx, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val builder =
            NotificationCompat
                .Builder(ctx, CHANNEL_FOCUS_TIMER)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(taskTitle)
                .setContentText(subtitle)
                .setContentIntent(open)
                .setOngoing(isRunning)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .addAction(0, pauseResumeLabel, pauseResumeIntent)
                .addAction(0, secondaryActionLabel, secondaryActionIntent)
        if (isRunning && chronometerBaseMs != null) {
            builder
                .setShowWhen(true)
                .setWhen(chronometerBaseMs)
                .setUsesChronometer(true)
                .setChronometerCountDown(isCountdown)
        } else {
            builder.setShowWhen(false)
        }
        return builder.build()
    }

    fun postFocusCompletedAlert(
        ctx: Context,
        taskId: String,
        title: String,
        body: String,
    ) {
        if (!canPost(ctx)) return
        ensureChannels(ctx)
        val open =
            PendingIntent.getActivity(
                ctx,
                NOTIFY_FOCUS_ALERT_ID,
                Intent(Intent.ACTION_VIEW, DeepLinks.focusTimerUri(taskId), ctx, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val n =
            NotificationCompat
                .Builder(ctx, CHANNEL_FOCUS_ALERT)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(body)
                .setContentIntent(open)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .build()
        try {
            NotificationManagerCompat.from(ctx).notify(NOTIFY_FOCUS_ALERT_ID, n)
        } catch (_: SecurityException) {
            // Permission revoked concurrently after canPost(ctx).
        }
    }

    fun postFocusStopFeedback(
        ctx: Context,
        taskId: String,
        title: String,
        body: String,
    ) {
        if (!canPost(ctx)) return
        ensureChannels(ctx)
        val open =
            PendingIntent.getActivity(
                ctx,
                NOTIFY_FOCUS_STATUS_ID,
                Intent(Intent.ACTION_VIEW, DeepLinks.focusTimerUri(taskId), ctx, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val n =
            NotificationCompat
                .Builder(ctx, CHANNEL_FOCUS_TIMER)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(body)
                .setContentIntent(open)
                .setOngoing(false)
                .setAutoCancel(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
        try {
            NotificationManagerCompat.from(ctx).notify(NOTIFY_FOCUS_STATUS_ID, n)
        } catch (_: SecurityException) {
            // Permission revoked concurrently after canPost(ctx).
        }
    }

    fun postFocusTimerNotification(
        ctx: Context,
        notification: Notification,
    ) {
        if (!canPost(ctx)) return
        ensureChannels(ctx)
        try {
            NotificationManagerCompat.from(ctx).notify(NOTIFY_FOCUS_TIMER_ID, notification)
        } catch (_: SecurityException) {
            // Permission revoked concurrently after canPost(ctx).
        }
    }

    fun cancelFocusTimerNotification(ctx: Context) {
        runCatching { NotificationManagerCompat.from(ctx).cancel(NOTIFY_FOCUS_TIMER_ID) }
    }

    /** 识别到取件通知时在快递渠道发一条静默可划掉的确认通知，点击直达对应待办。 */
    fun postParcelCaptured(
        ctx: Context,
        taskId: String,
        code: String,
        placeOrCompany: String,
    ) {
        if (!canPost(ctx)) return
        ensureChannels(ctx)
        val notifId = ("parcel:$taskId").hashCode()
        val open =
            PendingIntent.getActivity(
                ctx,
                notifId,
                Intent(Intent.ACTION_VIEW, DeepLinks.taskUri(taskId), ctx, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val detail = placeOrCompany.ifBlank { ctx.getString(R.string.parcel_title) }
        val n =
            NotificationCompat
                .Builder(ctx, CHANNEL_PARCEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(ctx.getString(R.string.parcel_notif_captured_title))
                .setContentText(ctx.getString(R.string.parcel_notif_captured_text, code, detail))
                .setContentIntent(open)
                .setAutoCancel(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
        runCatching { NotificationManagerCompat.from(ctx).notify(notifId, n.build()) }
    }

    /** 识别到演出短信/通知时发一条静默可划掉的确认通知，点击直达新建的演出日程。 */
    fun postShowCaptured(
        ctx: Context,
        taskId: String,
        title: String,
        startText: String,
    ) {
        if (!canPost(ctx)) return
        ensureChannels(ctx)
        val notifId = ("show:$taskId").hashCode()
        val open =
            PendingIntent.getActivity(
                ctx,
                notifId,
                Intent(Intent.ACTION_VIEW, DeepLinks.taskUri(taskId), ctx, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val n =
            NotificationCompat
                .Builder(ctx, CHANNEL_PARCEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(ctx.getString(R.string.show_notif_captured_title))
                .setContentText(ctx.getString(R.string.show_notif_captured_text, title, startText))
                .setContentIntent(open)
                .setAutoCancel(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
        runCatching { NotificationManagerCompat.from(ctx).notify(notifId, n.build()) }
    }

    fun formatHotWaterDuration(
        ctx: Context,
        durationSec: Long,
    ): String =
        when {
            durationSec < 60L -> ctx.getString(R.string.hotwater_duration_sec, durationSec.coerceAtLeast(1L))
            durationSec % 60L == 0L -> ctx.getString(R.string.hotwater_duration_min, durationSec / 60L)
            else -> ctx.getString(R.string.hotwater_duration_min_sec, durationSec / 60L, durationSec % 60L)
        }

    /** 热水关水结算后发送本次洗浴消费、出水量与时长通知，点击直达智慧热水页。 */
    fun postHotWaterSummary(
        ctx: Context,
        record: HotWaterShowerRecord,
    ) {
        if (!canPost(ctx)) return
        ensureChannels(ctx)
        val notifId = ("hotwater:${record.consumeId}:${record.startTime}").hashCode()
        val open =
            PendingIntent.getActivity(
                ctx,
                notifId,
                Intent(Intent.ACTION_VIEW, DeepLinks.hotWaterUri(), ctx, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val durationText = formatHotWaterDuration(ctx, record.durationSec)
        val text = ctx.getString(R.string.hotwater_summary_notif_text, record.costYuan, record.liters, durationText)
        val n =
            NotificationCompat
                .Builder(ctx, CHANNEL_HOT_WATER)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(ctx.getString(R.string.hotwater_summary_notif_title))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        runCatching { NotificationManagerCompat.from(ctx).notify(notifId, n.build()) }
    }

    /** 教务处新公告 / 站内消息单条聚合提醒，固定 ID 避免刷屏，点击直达教务通知页。 */
    fun postJxfwNotices(
        ctx: Context,
        newNotices: List<JxfwNotice>,
        publicEnabled: Boolean = true,
        internalEnabled: Boolean = true,
    ) {
        val filtered =
            newNotices.filter {
                when (it.source) {
                    app.goke.core.jxfw.JxfwNoticeSource.PUBLIC -> publicEnabled
                    app.goke.core.jxfw.JxfwNoticeSource.INTERNAL -> internalEnabled
                }
            }
        if (filtered.isEmpty() || !canPost(ctx)) return
        ensureChannels(ctx)
        val open =
            PendingIntent.getActivity(
                ctx,
                NOTIFY_JXFW_NOTICE_ID,
                Intent(Intent.ACTION_VIEW, DeepLinks.jxfwNoticesUri(), ctx, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val title =
            if (filtered.all { it.source == app.goke.core.jxfw.JxfwNoticeSource.INTERNAL }) {
                ctx.getString(R.string.jxfw_notice_notif_internal_title)
            } else {
                ctx.getString(R.string.jxfw_notice_notif_title)
            }
        val firstTitle = filtered.first().title
        val text =
            if (filtered.size == 1) {
                firstTitle
            } else {
                ctx.getString(R.string.jxfw_notice_notif_multi, firstTitle, filtered.size)
            }
        val builder =
            NotificationCompat
                .Builder(ctx, CHANNEL_JXFW_NOTICE)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(open)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        if (filtered.size > 1) {
            val inbox = NotificationCompat.InboxStyle().setBigContentTitle(title)
            for (item in filtered.take(3)) {
                inbox.addLine(item.title)
            }
            builder.setStyle(inbox)
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(text))
        }
        runCatching { NotificationManagerCompat.from(ctx).notify(NOTIFY_JXFW_NOTICE_ID, builder.build()) }
    }

    /** 考后自动查成绩发现新出分科目时的最高级别聚合提醒，点击直达成绩与绩点页。 */
    fun postNewGrades(
        ctx: Context,
        newGrades: List<JxfwGrade>,
    ) {
        if (newGrades.isEmpty() || !canPost(ctx)) return
        ensureChannels(ctx)
        val open =
            PendingIntent.getActivity(
                ctx,
                NOTIFY_JXFW_GRADE_ID,
                Intent(Intent.ACTION_VIEW, DeepLinks.gradesUri(), ctx, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val title = ctx.getString(R.string.jxfw_grade_notif_title)
        val lines =
            newGrades.map { g ->
                val scorePart = g.score.trim()
                if (scorePart.isNotEmpty()) "${g.name} $scorePart" else g.name
            }
        val text =
            if (lines.size == 1) {
                lines.first()
            } else {
                ctx.getString(R.string.jxfw_grade_notif_multi, lines.first(), lines.size - 1)
            }
        val builder =
            NotificationCompat
                .Builder(ctx, CHANNEL_JXFW_GRADE)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(open)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_EVENT)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
        if (lines.size > 1) {
            val inbox = NotificationCompat.InboxStyle().setBigContentTitle(title)
            for (line in lines.take(5)) {
                inbox.addLine(line)
            }
            builder.setStyle(inbox)
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(text))
        }
        runCatching { NotificationManagerCompat.from(ctx).notify(NOTIFY_JXFW_GRADE_ID, builder.build()) }
    }

    fun canPost(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun buildReminderNotification(
        ctx: Context,
        id: Int,
        channel: String,
        title: String,
        text: String,
        taskId: String? = null,
        insistent: Boolean = false,
        important: Boolean = false,
        courseId: String? = null,
        courseDate: String? = null,
        courseStartPeriod: Int? = null,
        courseEndPeriod: Int? = null,
        digestDate: String? = null,
        silentForService: Boolean = false,
        mutedFallback: Boolean = false,
        targetAtMs: Long? = null,
        autoStopAtMs: Long? = null,
        habitId: String? = null,
        habitDate: String? = null,
    ): Notification {
        ensureChannels(ctx)
        val openIntent =
            when {
                habitId != null -> {
                    Intent(Intent.ACTION_VIEW, DeepLinks.habitDetailUri(habitId), ctx, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }

                taskId != null -> {
                    WidgetOverlayActivity
                        .reminderTaskIntent(
                            ctx = ctx,
                            taskId = taskId,
                            notifId = id,
                            title = title,
                            text = text,
                            persistent = insistent,
                            important = important,
                            targetAtMs = targetAtMs,
                        ).setData("goke://notif/$id/open".toUri())
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }

                courseId != null -> {
                    WidgetOverlayActivity
                        .courseIntent(
                            ctx = ctx,
                            courseId = courseId,
                            dateStr = courseDate,
                            startPeriod = courseStartPeriod,
                            endPeriod = courseEndPeriod,
                        ).setData("goke://notif/$id/open".toUri())
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }

                digestDate != null -> {
                    val parsedDate = runCatching { LocalDate.parse(digestDate) }.getOrNull()
                    Intent(Intent.ACTION_VIEW, DeepLinks.calendarUri(parsedDate), ctx, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }

                else -> {
                    Intent(ctx, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
            }.putExtra(ReminderAlertService.EXTRA_STOP_ALERT_ID, id)
        val open =
            PendingIntent.getActivity(
                ctx,
                id,
                openIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        fun actionIntent(op: String): Intent =
            Intent(ctx, TaskActionReceiver::class.java)
                .setAction(op)
                .setData("goke://notif/$id/$op".toUri())
                .putExtra(TaskActionReceiver.EXTRA_TASK_ID, taskId)
                .putExtra(TaskActionReceiver.EXTRA_NOTIFICATION_ID, id)
                .putExtra(ReminderReceiver.EXTRA_TITLE, title)
                .putExtra(ReminderReceiver.EXTRA_TEXT, text)
                .putExtra(ReminderReceiver.EXTRA_PERSISTENT, insistent)
                .putExtra(ReminderReceiver.EXTRA_IMPORTANT, important)
                .apply {
                    if (targetAtMs != null && targetAtMs > 0L) {
                        putExtra(ReminderReceiver.EXTRA_TARGET_AT_MS, targetAtMs)
                    }
                }

        fun actionPi(op: String): PendingIntent = PendingIntent.getBroadcast(ctx, id, actionIntent(op), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        val dismissPi = actionPi(TaskActionReceiver.ACTION_DISMISS)
        val nowMs = System.currentTimeMillis()
        val activeInsistent = insistent && !mutedFallback
        val silent = silentForService || mutedFallback
        val n =
            NotificationCompat
                .Builder(ctx, channel)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setDeleteIntent(dismissPi)
                .setAutoCancel(!activeInsistent)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setPriority(if (important || activeInsistent) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH)
                .setCategory(if (important || activeInsistent) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
                .apply {
                    if (activeInsistent) {
                        val accentColor =
                            ctx.getColor(
                                if (important) R.color.widget_overdue else R.color.widget_accent,
                            )
                        setColor(accentColor)
                        setOngoing(true)
                        setOnlyAlertOnce(true)
                        setRequestPromotedOngoing(true)
                        setShortCriticalText(ctx.getString(R.string.reminder_alert_island_short))
                        if (autoStopAtMs != null && autoStopAtMs > nowMs) {
                            setShowWhen(true)
                            setWhen(autoStopAtMs)
                            setUsesChronometer(true)
                            setChronometerCountDown(true)
                            setTimeoutAfter((autoStopAtMs - nowMs).coerceAtLeast(1_000L))
                        }
                        OemIslandAdapter.applyHyperOsAlertExtras(
                            ctx = ctx,
                            builder = this,
                            notifId = id,
                            title = title,
                            text = text,
                            important = important,
                            accentColor = accentColor,
                            autoStopAtMs = autoStopAtMs,
                            nowEpochMillis = nowMs,
                        )
                    }
                    if (silent) {
                        // 持续提醒服务、静音/勿扰回退或并发退避静默时避免重叠或发声
                        setSilent(true)
                    } else {
                        setDefaults(NotificationCompat.DEFAULT_VIBRATE or NotificationCompat.DEFAULT_LIGHTS)
                        setSound(soundForChannel(ctx, channel, important))
                    }
                }
        if (activeInsistent) {
            n.addAction(NotificationCompat.Action.Builder(0, ctx.getString(R.string.notif_action_stop), dismissPi).build())
        }
        if (taskId != null) {
            n.addAction(NotificationCompat.Action.Builder(0, ctx.getString(R.string.notif_action_done), actionPi(TaskActionReceiver.ACTION_DONE)).build())
            n.addAction(NotificationCompat.Action.Builder(0, ctx.getString(R.string.notif_action_snooze), actionPi(TaskActionReceiver.ACTION_SNOOZE)).build())
        }
        if (habitId != null) {
            val checkInIntent =
                Intent(ctx, TaskActionReceiver::class.java)
                    .setAction(TaskActionReceiver.ACTION_HABIT_CHECK_IN)
                    .setData("goke://notif/$id/habit-checkin".toUri())
                    .putExtra(TaskActionReceiver.EXTRA_HABIT_ID, habitId)
                    .putExtra(TaskActionReceiver.EXTRA_HABIT_DATE, habitDate)
                    .putExtra(TaskActionReceiver.EXTRA_NOTIFICATION_ID, id)
            val checkInPi =
                PendingIntent.getBroadcast(
                    ctx,
                    id,
                    checkInIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            n.addAction(NotificationCompat.Action.Builder(0, ctx.getString(R.string.notif_action_habit_check_in), checkInPi).build())
            n.addAction(NotificationCompat.Action.Builder(0, ctx.getString(R.string.notif_action_habit_open), open).build())
        }
        val built = n.build()
        if (activeInsistent && !silentForService) built.flags = built.flags or Notification.FLAG_INSISTENT
        return built
    }

    fun post(
        ctx: Context,
        id: Int,
        channel: String,
        title: String,
        text: String,
        taskId: String? = null,
        insistent: Boolean = false,
        important: Boolean = false,
        courseId: String? = null,
        courseDate: String? = null,
        courseStartPeriod: Int? = null,
        courseEndPeriod: Int? = null,
        digestDate: String? = null,
        targetAtMs: Long? = null,
        habitId: String? = null,
        habitDate: String? = null,
        mutedFallback: Boolean = false,
    ) {
        if (!canPost(ctx)) return
        val now = System.currentTimeMillis()
        // 同一时刻多个普通提醒齐发时，仅首条发声，后续 3 秒内静音弹出，避免提示音碰撞
        val throttled = !mutedFallback && !insistent && !important && (now - lastOrdinaryAlertAtMs) in 0 until BURST_COOLDOWN_MS
        if (!mutedFallback && !insistent && !important && !throttled) {
            lastOrdinaryAlertAtMs = now
        }
        val built =
            buildReminderNotification(
                ctx = ctx,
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
                silentForService = throttled,
                mutedFallback = mutedFallback,
                targetAtMs = targetAtMs,
                habitId = habitId,
                habitDate = habitDate,
            )
        try {
            NotificationManagerCompat.from(ctx).notify(id, built)
        } catch (_: SecurityException) {
            // Permission revoked concurrently after canPost(ctx).
        }
        if (channel in REMINDER_CHANNELS && !mutedFallback) {
            postedReminderIds += id
            registerVolumeDismissReceiver(ctx.applicationContext ?: ctx)
        }
        if (!mutedFallback && !insistent && !throttled) {
            playFallbackSoundIfChannelSilenced(ctx, channel, important)
        }
    }

    /** 通知栏主动划掉或点按完成/关闭后移除记录，无活跃提醒时释放音量键监听。 */
    fun onReminderDismissed(
        ctx: Context,
        id: Int,
    ) {
        if (id != 0) postedReminderIds.remove(id)
        if (!hasActiveReminderNotifications(ctx) && activeFallbackRingtone?.isPlaying != true) {
            unregisterVolumeDismissReceiver(ctx.applicationContext ?: ctx)
        }
    }

    /** 可一键关闭活跃提醒的硬件按键：音量减或媒体暂停/停止/线控键。 */
    internal fun isDismissKeyCode(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
            keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE ||
            keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ||
            keyCode == KeyEvent.KEYCODE_MEDIA_STOP ||
            keyCode == KeyEvent.KEYCODE_HEADSETHOOK

    /** 关闭当前所有活跃提醒（包括持续响铃闹钟、兜底铃声与课程/考试/待办/日程等提醒通知），有实际关闭时返回 true。 */
    fun dismissActiveReminders(ctx: Context): Boolean {
        val alertStopped = ReminderAlertService.stopActiveIfRunning(ctx)
        val ringtoneStopped = stopFallbackRingtone()
        val ids = activeReminderIds(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        for (id in ids) {
            runCatching { nm?.cancel(id) }
        }
        postedReminderIds.clear()
        unregisterVolumeDismissReceiver(ctx.applicationContext ?: ctx)
        return alertStopped || ringtoneStopped || ids.isNotEmpty()
    }

    private fun activeReminderIds(ctx: Context): Set<Int> {
        val out = HashSet<Int>(postedReminderIds)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        runCatching {
            nm?.activeNotifications?.forEach { sbn ->
                if (sbn.notification.channelId in REMINDER_CHANNELS) {
                    out += sbn.id
                }
            }
        }
        return out
    }

    private fun hasActiveReminderNotifications(ctx: Context): Boolean = activeReminderIds(ctx).isNotEmpty()

    private fun stopFallbackRingtone(): Boolean {
        val r = activeFallbackRingtone ?: return false
        activeFallbackRingtone = null
        val wasPlaying = runCatching { r.isPlaying }.getOrDefault(false)
        runCatching { r.stop() }
        return wasPlaying
    }

    private fun registerVolumeDismissReceiver(appCtx: Context) {
        val registerBlock = {
            volumeDismissTimeout?.let { mainHandler.removeCallbacks(it) }
            val timeout =
                Runnable {
                    unregisterVolumeDismissReceiver(appCtx)
                }
            volumeDismissTimeout = timeout
            mainHandler.postDelayed(timeout, VOLUME_DISMISS_WINDOW_MS)
            if (volumeDismissWatcher == null) {
                volumeDismissWatcher =
                    VolumeDismissWatcher(
                        context = appCtx,
                        isAudioPlaying = { false },
                        onVolumeDown = {
                            // 若持续响铃服务正在运行，交由其自身的监听器处理并还原音量
                            if (ReminderAlertService.activeNotifId != 0) return@VolumeDismissWatcher false
                            if (!hasActiveReminderNotifications(appCtx) && activeFallbackRingtone?.isPlaying != true) {
                                postedReminderIds.clear()
                                unregisterVolumeDismissReceiver(appCtx)
                                return@VolumeDismissWatcher false
                            }
                            dismissActiveReminders(appCtx)
                        },
                    ).also { it.start() }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            registerBlock()
        } else {
            mainHandler.post(registerBlock)
        }
    }

    private fun unregisterVolumeDismissReceiver(appCtx: Context) {
        volumeDismissTimeout?.let { mainHandler.removeCallbacks(it) }
        volumeDismissTimeout = null
        val watcher = volumeDismissWatcher ?: return
        volumeDismissWatcher = null
        watcher.stop()
    }

    internal fun resetChannelGuardForTest() {
        synchronized(channelsLock) {
            ensuredAppCtxIdentity = 0
            ensuredVersionCode = Int.MIN_VALUE
        }
    }

    internal fun resetAlertCooldownForTest() {
        lastOrdinaryAlertAtMs = 0L
    }

    internal fun resetVolumeDismissForTest(ctx: Context) {
        postedReminderIds.clear()
        stopFallbackRingtone()
        unregisterVolumeDismissReceiver(ctx.applicationContext ?: ctx)
    }

    private fun playFallbackSoundIfChannelSilenced(
        ctx: Context,
        channel: String,
        important: Boolean,
    ) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val ch = nm.getNotificationChannel(channel) ?: return
        if (ch.importance == NotificationManager.IMPORTANCE_NONE) return
        if (ch.sound != null && ch.importance >= NotificationManager.IMPORTANCE_DEFAULT) return
        val am = ctx.getSystemService(AudioManager::class.java) ?: return
        if (am.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        val dndBlocked = nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL && !ch.canBypassDnd()
        if (dndBlocked) return
        val uri = soundForChannel(ctx, channel, important)
        stopFallbackRingtone()
        runCatching {
            RingtoneManager.getRingtone(ctx, uri)?.apply {
                audioAttributes = if (important) alarmAudioAttributes() else notifAudioAttributes()
                activeFallbackRingtone = this
                play()
            }
        }
    }

    internal fun rawUri(
        ctx: Context,
        resId: Int,
    ): Uri = "android.resource://${ctx.packageName}/$resId".toUri()

    internal fun normalChimeUri(ctx: Context): Uri = rawUri(ctx, R.raw.goke_chime_normal)

    internal fun digestChimeUri(ctx: Context): Uri = rawUri(ctx, R.raw.goke_chime_digest)

    internal fun urgentChimeUri(ctx: Context): Uri = rawUri(ctx, R.raw.goke_chime_urgent)

    internal fun loopChimeUri(ctx: Context): Uri = rawUri(ctx, R.raw.goke_chime_loop)

    private fun soundForChannel(
        ctx: Context,
        channel: String,
        important: Boolean,
    ): Uri =
        when {
            important || channel == CHANNEL_EXAM -> urgentChimeUri(ctx)
            channel == CHANNEL_DIGEST -> digestChimeUri(ctx)
            else -> normalChimeUri(ctx)
        }

    internal fun fallbackAlarmSound(): Uri? =
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: Settings.System.DEFAULT_ALARM_ALERT_URI
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

    private fun notifAudioAttributes(): AudioAttributes =
        AudioAttributes
            .Builder()
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
            .build()

    private fun alarmAudioAttributes(): AudioAttributes =
        AudioAttributes
            .Builder()
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .setUsage(AudioAttributes.USAGE_ALARM)
            .build()
}
