package app.goke.links

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.service.quicksettings.PendingIntentActivityWrapper
import androidx.core.service.quicksettings.TileServiceCompat
import app.goke.DeepLinks
import app.goke.MainActivity
import app.goke.R
import app.goke.core.focus.FocusPhase
import app.goke.focus.FocusTimerStore
import app.goke.focus.PersistedFocusTimer

/** 快速设置面板里的「专注计时」磁贴：展示当前专注状态，点击直达专注计时页。 */
class FocusTileService : TileService() {
    override fun onTileAdded() {
        super.onTileAdded()
        runCatching {
            TileService.requestListeningState(
                this,
                ComponentName(this, FocusTileService::class.java),
            )
        }
    }

    override fun onStartListening() {
        val active = loadActiveTimer()
        qsTile?.apply {
            state = if (active != null) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                subtitle =
                    when {
                        active == null -> null
                        active.pausedAtMs != null -> getString(R.string.focus_tile_paused)
                        active.phase == FocusPhase.LONG_BREAK -> getString(R.string.focus_phase_long_break)
                        active.phase == FocusPhase.BREAK -> getString(R.string.focus_phase_break)
                        else -> getString(R.string.focus_phase_work)
                    }
            }
            updateTile()
        }
    }

    override fun onClick() {
        val activeTaskId = loadActiveTimer()?.taskId?.takeIf { it.isNotBlank() }
        val intent =
            Intent(Intent.ACTION_VIEW, DeepLinks.focusTimerUri(activeTaskId), this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        TileServiceCompat.startActivityAndCollapse(
            this,
            PendingIntentActivityWrapper(this, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT, false),
        )
    }

    private fun loadActiveTimer(nowMs: Long = clock()): PersistedFocusTimer? =
        runCatching { FocusTimerStore(this).load() }
            .getOrNull()
            ?.takeIf { !it.toTimerState().isFinished(nowMs) }

    companion object {
        internal var clock: () -> Long = System::currentTimeMillis
    }
}
