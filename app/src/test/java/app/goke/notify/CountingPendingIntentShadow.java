package app.goke.notify;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import java.util.ArrayList;
import java.util.List;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowPendingIntent;

@Implements(PendingIntent.class)
public class CountingPendingIntentShadow extends ShadowPendingIntent {
    public static int snoozeNoCreateCalls = 0;
    public static final List<Integer> reminderNoCreateCodes = new ArrayList<>();
    public static final List<Integer> reminderUpdateCodes = new ArrayList<>();
    public static final List<Integer> muteNoCreateCodes = new ArrayList<>();
    public static final List<Integer> muteUpdateCodes = new ArrayList<>();

    public static void reset() {
        snoozeNoCreateCalls = 0;
        reminderNoCreateCodes.clear();
        reminderUpdateCodes.clear();
        muteNoCreateCodes.clear();
        muteUpdateCodes.clear();
    }

    @Implementation
    public static PendingIntent getBroadcast(
        Context context,
        int requestCode,
        Intent intent,
        int flags
    ) {
        Uri data = intent != null ? intent.getData() : null;
        boolean noCreate = (flags & PendingIntent.FLAG_NO_CREATE) != 0;
        boolean updateCurrent = (flags & PendingIntent.FLAG_UPDATE_CURRENT) != 0;
        if (noCreate
            && data != null
            && "goke".equals(data.getScheme())
            && "snooze".equals(data.getHost())) {
            snoozeNoCreateCalls += 1;
        } else if (requestCode >= 0 && requestCode < ReminderScheduler.MAX) {
            if (noCreate) {
                reminderNoCreateCodes.add(requestCode);
            } else if (updateCurrent) {
                reminderUpdateCodes.add(requestCode);
            }
        } else if (requestCode >= ReminderScheduler.MUTE_BASE
            && requestCode < ReminderScheduler.MUTE_BASE + 2 * ReminderScheduler.MAX_MUTE_PAIRS) {
            if (noCreate) {
                muteNoCreateCodes.add(requestCode);
            } else if (updateCurrent) {
                muteUpdateCodes.add(requestCode);
            }
        }
        return ShadowPendingIntent.getBroadcast(context, requestCode, intent, flags);
    }
}
