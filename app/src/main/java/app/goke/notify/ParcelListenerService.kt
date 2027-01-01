package app.goke.notify

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.goke.gokeApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 快递取件通知识别（用户在设置里开启并授权「通知使用权」后才工作）。
 * 只读取通知文本并在本地用规则识别；识别与入库逻辑统一委托给 [ParcelCapture]。
 */
class ParcelListenerService : NotificationListenerService() {
    private var unlockReceiver: BroadcastReceiver? = null
    private val pendingRedactedCatchUp = AtomicBoolean(false)

    @Volatile
    private var lastUnlockCatchUpElapsedMs: Long = 0L

    override fun onListenerConnected() {
        isConnected = true
        lastUnlockCatchUpElapsedMs = elapsedRealtimeProvider()
        registerUnlockCatchUp()
        if (gokeApp.settings.value.smsCaptureEnabled && canUseSmsCatchUp()) {
            ParcelCapture.scheduleInboxCatchUp(this)
        }
    }

    override fun onListenerDisconnected() {
        isConnected = false
        unregisterUnlockCatchUp()
        if (gokeApp.settings.value.smsCaptureEnabled) {
            runCatching { requestRebind(ComponentName(this, ParcelListenerService::class.java)) }
        }
    }

    override fun onDestroy() {
        isConnected = false
        unregisterUnlockCatchUp()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val app = gokeApp
        val st = app.settings.value
        if (!st.smsCaptureEnabled || (!st.parcelEnabled && !st.showSmsEnabled)) return
        if (shouldSkipNotification(sbn, packageName)) return
        val notification = sbn.notification
        app.scope.launch(Dispatchers.Default) {
            val candidates = (candidateExtractorForTest ?: ::extractCandidates)(notification)
            if (candidates.isEmpty()) return@launch
            val result = ParcelCapture.ingestCandidatesWithResult(this@ParcelListenerService, candidates)
            if (!result.captured && result.redactedDetected) {
                pendingRedactedCatchUp.set(true)
                if (canUseSmsCatchUp()) {
                    withContext(Dispatchers.Main) {
                        registerUnlockCatchUp()
                    }
                    // 息屏/锁屏或 Android 15+ 脱敏时，延迟兜底扫一次系统短信收件箱
                    ParcelCapture.scheduleInboxCatchUp(this@ParcelListenerService, retryDelayMs = 1_200L)
                }
            }
        }
    }

    private fun canUseSmsCatchUp(): Boolean = ParcelCapture.hasReadSmsPermission(this)

    private fun registerUnlockCatchUp() {
        if (unlockReceiver != null) return
        if (!canUseSmsCatchUp()) return
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) {
                    if (intent.action != Intent.ACTION_USER_PRESENT) return
                    if (!gokeApp.settings.value.smsCaptureEnabled) return
                    if (!canUseSmsCatchUp()) return
                    val nowElapsed = elapsedRealtimeProvider()
                    val hasPendingRedacted = pendingRedactedCatchUp.compareAndSet(true, false)
                    val fallbackElapsed = nowElapsed - lastUnlockCatchUpElapsedMs >= UNLOCK_FALLBACK_INTERVAL_MS
                    if (!hasPendingRedacted && !fallbackElapsed) return
                    lastUnlockCatchUpElapsedMs = nowElapsed
                    ParcelCapture.scheduleInboxCatchUp(this@ParcelListenerService)
                }
            }
        val filter = IntentFilter(Intent.ACTION_USER_PRESENT)
        runCatching {
            ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            unlockReceiver = receiver
        }
    }

    private fun unregisterUnlockCatchUp() {
        val r = unlockReceiver ?: return
        unlockReceiver = null
        runCatching { unregisterReceiver(r) }
    }

    companion object {
        internal const val UNLOCK_FALLBACK_INTERVAL_MS = 6L * 3600_000L

        private const val SKIPPED_FLAGS =
            Notification.FLAG_ONGOING_EVENT or
                Notification.FLAG_FOREGROUND_SERVICE or
                Notification.FLAG_GROUP_SUMMARY

        private val SKIPPED_CATEGORIES =
            setOf(
                Notification.CATEGORY_ALARM,
                Notification.CATEGORY_CALL,
                NotificationCompat.CATEGORY_NAVIGATION,
                Notification.CATEGORY_PROGRESS,
                Notification.CATEGORY_SERVICE,
                Notification.CATEGORY_STATUS,
                Notification.CATEGORY_SYSTEM,
                Notification.CATEGORY_TRANSPORT,
            )

        @Volatile
        internal var elapsedRealtimeProvider: () -> Long = SystemClock::elapsedRealtime

        @Volatile
        internal var candidateExtractorForTest: ((Notification) -> List<String>)? = null

        @Volatile
        var isConnected: Boolean = false
            internal set

        internal fun shouldSkipNotification(
            sbn: StatusBarNotification,
            selfPackage: String,
        ): Boolean {
            if (sbn.packageName == selfPackage) return true
            if (sbn.isOngoing) return true
            return shouldSkipNotification(sbn.notification)
        }

        internal fun shouldSkipNotification(notification: Notification): Boolean {
            if ((notification.flags and SKIPPED_FLAGS) != 0) return true
            val category = notification.category
            if (category != null && category in SKIPPED_CATEGORIES) return true
            val extras = notification.extras
            if (extras != null) {
                if (extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false)) return true
                if (extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0) > 0) return true
                if (extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) return true
                val template = extras.getString(Notification.EXTRA_TEMPLATE)
                if (template != null && template.endsWith("MediaStyle")) return true
            }
            return false
        }

        internal fun extractCandidates(notification: Notification): List<String> {
            val out = LinkedHashSet<String>()
            val ex = notification.extras
            if (ex != null) {
                val title =
                    ex
                        .getCharSequence(Notification.EXTRA_TITLE)
                        ?.toString()
                        ?.trim()
                        .orEmpty()
                val bigText =
                    ex
                        .getCharSequence(Notification.EXTRA_BIG_TEXT)
                        ?.toString()
                        ?.trim()
                        .orEmpty()
                val text =
                    ex
                        .getCharSequence(Notification.EXTRA_TEXT)
                        ?.toString()
                        ?.trim()
                        .orEmpty()
                val body = bigText.ifEmpty { text }
                val primary = listOf(title, body).filter { it.isNotEmpty() }.joinToString("，")
                if (primary.isNotEmpty()) out += primary
                if (body.isNotEmpty()) out += body

                ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach { rawLine ->
                    val line = rawLine?.toString()?.trim().orEmpty()
                    if (line.isNotEmpty()) {
                        if (title.isNotEmpty()) out += "$title，$line"
                        out += line
                    }
                }

                NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)?.messages?.forEach { msg ->
                    val msgText =
                        msg.text
                            ?.toString()
                            ?.trim()
                            .orEmpty()
                    val sender =
                        msg.person
                            ?.name
                            ?.toString()
                            ?.trim()
                            .orEmpty()
                    if (msgText.isNotEmpty()) {
                        if (sender.isNotEmpty()) out += "$sender：$msgText"
                        out += msgText
                    }
                }

                val subText =
                    ex
                        .getCharSequence(Notification.EXTRA_SUB_TEXT)
                        ?.toString()
                        ?.trim()
                        .orEmpty()
                if (subText.isNotEmpty()) out += subText
            }
            val ticker =
                notification.tickerText
                    ?.toString()
                    ?.trim()
                    .orEmpty()
            if (ticker.isNotEmpty()) out += ticker
            return out.toList()
        }
    }
}
