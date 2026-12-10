package app.olauncher.listener

import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat

/**
 * Empty on purpose: Android only lets an app read other apps' media sessions (for the home music
 * player) while the user has given it notification access, and that access is granted to a
 * listener service. Notifications themselves are not read.
 */
class MediaNotificationListener : NotificationListenerService() {
    companion object {
        fun component(context: Context) = ComponentName(context, MediaNotificationListener::class.java)

        fun isEnabled(context: Context): Boolean =
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    }
}
