package app.goke

import android.content.Intent
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlarmManager

/** Fire a one-shot alarm and inspect the broadcast it actually delivered. */
internal fun ShadowAlarmManager.fireBroadcast(alarm: ShadowAlarmManager.ScheduledAlarm): Intent {
    val app = shadowOf(RuntimeEnvironment.getApplication())
    val before = app.broadcastIntents.size
    fireAlarm(alarm)
    return app.broadcastIntents.drop(before).single()
}
