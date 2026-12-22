package app.goke.notify;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowPendingIntent;

@Implements(PendingIntent.class)
public class CountingPendingIntentShadow extends ShadowPendingIntent {
    public static int snoozeNoCreateCalls = 0;

    public static void reset() {
        snoozeNoCreateCalls = 0;
    }

    @Implementation
    public static PendingIntent getBroadcast(
        Context context,
        int requestCode,
        Intent intent,
        int flags
    ) {
        Uri data = intent != null ? intent.getData() : null;
        if ((flags & PendingIntent.FLAG_NO_CREATE) != 0
            && data != null
            && "goke".equals(data.getScheme())
            && "snooze".equals(data.getHost())) {
            snoozeNoCreateCalls += 1;
        }
        return ShadowPendingIntent.getBroadcast(context, requestCode, intent, flags);
    }
}
