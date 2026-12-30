package app.goke.links

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.service.quicksettings.PendingIntentActivityWrapper
import androidx.core.service.quicksettings.TileServiceCompat
import app.goke.DeepLinks
import app.goke.MainActivity

/** 快速设置面板里的「新建待办」磁贴：下拉通知栏一点就进入新建。 */
class AddTaskTileService : TileService() {
    override fun onTileAdded() {
        super.onTileAdded()
        runCatching {
            TileService.requestListeningState(
                this,
                ComponentName(this, AddTaskTileService::class.java),
            )
        }
    }

    override fun onStartListening() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        val intent =
            Intent(Intent.ACTION_VIEW, DeepLinks.addUri(), this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        TileServiceCompat.startActivityAndCollapse(
            this,
            PendingIntentActivityWrapper(this, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT, false),
        )
    }
}
