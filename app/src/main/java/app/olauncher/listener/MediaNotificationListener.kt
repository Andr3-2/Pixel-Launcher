package app.olauncher.listener

import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import app.olauncher.helper.Notices

/**
 * Notification access, used for two things on Home: reading media sessions for the music
 * player, and showing call and message notifications. Nothing is stored or sent anywhere.
 * The class keeps its first name: renaming it would turn off the access users already gave.
 */
class MediaNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        connected = this
        refresh()
    }

    override fun onListenerDisconnected() {
        if (connected === this) connected = null
        Notices.clear()
    }

    override fun onDestroy() {
        if (connected === this) connected = null
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null && (Notices.isCandidate(sbn) || Notices.isShown(sbn.key))) refresh()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn != null && Notices.isShown(sbn.key)) refresh()
    }

    private fun refresh() {
        val active = try {
            activeNotifications
        } catch (_: Exception) {
            null
        }
        Notices.update(this, active)
    }

    companion object {
        private var connected: MediaNotificationListener? = null

        fun component(context: Context) = ComponentName(context, MediaNotificationListener::class.java)

        fun isEnabled(context: Context): Boolean =
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

        /** Dismisses a notification, as the shade does when an auto-cancel notification is tapped. */
        fun cancel(key: String) {
            try {
                connected?.cancelNotification(key)
            } catch (_: Exception) {
            }
        }
    }
}
