package app.goke.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * 监听系统音量下键变化以关闭提醒，并在确认关闭后自动将误降的系统音量静默还原。
 *
 * 结合两条通道提高在 HyperOS/MIUI、ColorOS、OneUI 及 Android 14+ 上的可靠性：
 * 1. `android.media.VOLUME_CHANGED_ACTION` 广播（可捕获已达最小音量时再次按音量减的 `(min, min)` 情况）；
 * 2. `Settings.System.CONTENT_URI` 的 [ContentObserver] 兜底（防止部分系统拦截隐藏广播或缺少 `prevVolume` extra）。
 */
internal class VolumeDismissWatcher(
    context: Context,
    private val isAudioPlaying: () -> Boolean,
    private val onVolumeDown: () -> Boolean,
) {
    private val appContext = context.applicationContext ?: context
    private val mainHandler = Handler(Looper.getMainLooper())
    private val lastVolumes = HashMap<Int, Int>(WATCHED_STREAMS.size)
    private var receiver: BroadcastReceiver? = null
    private var contentObserver: ContentObserver? = null
    private var active = false

    fun start() {
        if (active) return
        active = true
        snapshotVolumes()

        val broadcastReceiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) {
                    if (!active || intent.action != ReminderAlertService.ACTION_VOLUME_CHANGED || isInitialStickyBroadcast) {
                        return
                    }
                    val streamType = intent.getIntExtra(ReminderAlertService.EXTRA_VOLUME_STREAM_TYPE, -1)
                    if (streamType < 0) return
                    val am = appContext.getSystemService(AudioManager::class.java)
                    val rawNew = intent.getIntExtra(ReminderAlertService.EXTRA_VOLUME_STREAM_VALUE, -1)
                    val newVolume = if (rawNew >= 0) rawNew else runCatching { am?.getStreamVolume(streamType) ?: -1 }.getOrDefault(-1)
                    val rawPrev = intent.getIntExtra(ReminderAlertService.EXTRA_PREV_VOLUME_STREAM_VALUE, -1)
                    val prevVolume = if (rawPrev >= 0) rawPrev else lastVolumes[streamType] ?: -1
                    if (newVolume >= 0) {
                        lastVolumes[streamType] = newVolume
                    }
                    val minVolume = streamMinVolume(am, streamType)
                    if (
                        ReminderAlertService.shouldDismissOnVolumeChange(
                            streamType = streamType,
                            newVolume = newVolume,
                            prevVolume = prevVolume,
                            minVolume = minVolume,
                            audioPlaying = isAudioPlaying(),
                        )
                    ) {
                        val dismissed = onVolumeDown()
                        if (dismissed && newVolume < prevVolume && prevVolume >= 0) {
                            restoreVolume(am, streamType, prevVolume)
                        }
                    }
                }
            }
        receiver = broadcastReceiver
        runCatching {
            ContextCompat.registerReceiver(
                appContext,
                broadcastReceiver,
                IntentFilter(ReminderAlertService.ACTION_VOLUME_CHANGED),
                ContextCompat.RECEIVER_EXPORTED,
            )
        }.onFailure {
            receiver = null
        }

        val observer =
            object : ContentObserver(mainHandler) {
                override fun onChange(selfChange: Boolean) {
                    checkObservedVolumes()
                }

                override fun onChange(
                    selfChange: Boolean,
                    uri: Uri?,
                ) {
                    checkObservedVolumes()
                }
            }
        contentObserver = observer
        runCatching {
            appContext.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, observer)
        }.onFailure {
            contentObserver = null
        }
    }

    fun stop() {
        active = false
        val r = receiver
        receiver = null
        if (r != null) {
            runCatching { appContext.unregisterReceiver(r) }
        }
        val o = contentObserver
        contentObserver = null
        if (o != null) {
            runCatching { appContext.contentResolver.unregisterContentObserver(o) }
        }
        lastVolumes.clear()
    }

    private fun snapshotVolumes() {
        val am = appContext.getSystemService(AudioManager::class.java) ?: return
        for (stream in WATCHED_STREAMS) {
            runCatching { am.getStreamVolume(stream) }.getOrNull()?.let { vol ->
                lastVolumes[stream] = vol
            }
        }
    }

    internal fun checkObservedVolumes() {
        if (!active) return
        val am = appContext.getSystemService(AudioManager::class.java) ?: return
        val audioPlaying = isAudioPlaying()
        for (stream in WATCHED_STREAMS) {
            val newVolume = runCatching { am.getStreamVolume(stream) }.getOrNull() ?: continue
            val prevVolume = lastVolumes[stream]
            lastVolumes[stream] = newVolume
            // Settings.System.CONTENT_URI 也会因亮度等非音量设置回调，因此仅在音量严格下降时触发
            if (prevVolume != null && newVolume < prevVolume) {
                val minVolume = streamMinVolume(am, stream)
                if (
                    ReminderAlertService.shouldDismissOnVolumeChange(
                        streamType = stream,
                        newVolume = newVolume,
                        prevVolume = prevVolume,
                        minVolume = minVolume,
                        audioPlaying = audioPlaying,
                    )
                ) {
                    val dismissed = onVolumeDown()
                    if (dismissed) {
                        restoreVolume(am, stream, prevVolume)
                    }
                    return
                }
            }
        }
    }

    private fun restoreVolume(
        am: AudioManager?,
        streamType: Int,
        prevVolume: Int,
    ) {
        if (am == null || prevVolume < 0) return
        runCatching { am.setStreamVolume(streamType, prevVolume, 0) }
    }

    private fun streamMinVolume(
        am: AudioManager?,
        streamType: Int,
    ): Int {
        if (am == null) return 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return runCatching { am.getStreamMinVolume(streamType) }.getOrDefault(0)
        }
        return if (streamType == AudioManager.STREAM_ALARM) 1 else 0
    }

    companion object {
        internal val WATCHED_STREAMS =
            intArrayOf(
                AudioManager.STREAM_ALARM,
                AudioManager.STREAM_RING,
                AudioManager.STREAM_NOTIFICATION,
                AudioManager.STREAM_MUSIC,
            )
    }
}
