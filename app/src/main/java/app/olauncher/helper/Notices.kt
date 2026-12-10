package app.olauncher.helper

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony
import android.service.notification.StatusBarNotification
import android.telecom.TelecomManager
import androidx.core.app.NotificationCompat
import app.olauncher.listener.MediaNotificationListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** One call or message row on Home. */
data class Notice(
    val key: String,
    val postTime: Long,
    val packageName: String,
    val kind: NoticeRules.Kind,
    val sender: String,
    /** Message text, already prefixed with the app name for third-party apps. */
    val preview: String,
    val time: Long,
    val contentIntent: PendingIntent?,
    val autoCancel: Boolean,
)

/**
 * The calls and messages shown on Home, kept up to date by [MediaNotificationListener].
 * Holds only what is on screen; nothing is written to disk.
 */
object Notices {

    private val _items = MutableStateFlow<List<Notice>>(emptyList())
    val items: StateFlow<List<Notice>> = _items

    /** Rows the user tapped, by key and post time: a newer post under the same key shows again. */
    private val opened = mutableMapOf<String, Long>()
    private val labels = mutableMapOf<String, String>()

    // WhatsApp adds the unread count to group names: "Band (3 messages)"
    private val MESSAGE_COUNT = Regex("""\s*\(\d+[^)]*\)$""")
    private val SPACES = Regex("""\s+""")

    /** True when this notification could be a row, so the listener can skip everything else. */
    fun isCandidate(sbn: StatusBarNotification): Boolean = kindOf(sbn) != null

    fun isShown(key: String): Boolean = _items.value.any { it.key == key }

    /** Rebuilds the rows from the listener's active notifications. Main thread. */
    fun update(context: Context, active: Array<StatusBarNotification>?) {
        val notifications = active.orEmpty().filter { it.packageName != context.packageName }
        val liveKeys = notifications.map { it.key }.toSet()
        opened.keys.retainAll(liveKeys)
        val firstParty = defaultPhoneAndSmsApps(context)
        val rows = notifications.mapNotNull { sbn ->
            if (opened[sbn.key] == sbn.postTime) null else toNotice(context, sbn, firstParty)
        }
        _items.value = NoticeRules.newest(rows) { it.time }
    }

    fun clear() {
        _items.value = emptyList()
    }

    /** Opens the conversation or call log and removes the row. */
    fun open(context: Context, notice: Notice) {
        val sent = notice.contentIntent?.let { context.sendFromLauncher(it) } ?: false
        if (!sent) context.packageManager.getLaunchIntentForPackage(notice.packageName)
            ?.let { context.startActivity(it) }
        opened[notice.key] = notice.postTime
        _items.value = _items.value.filter { it.key != notice.key }
        // Same as tapping it in the shade: the app asked for it to go away once opened
        if (notice.autoCancel) MediaNotificationListener.cancel(notice.key)
    }

    private fun kindOf(sbn: StatusBarNotification): NoticeRules.Kind? {
        val n = sbn.notification
        val template = n.extras.getString(Notification.EXTRA_TEMPLATE)
        return NoticeRules.kind(
            category = n.category,
            isGroupSummary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            isOngoing = sbn.isOngoing,
            isMessagingStyle = template == Notification.MessagingStyle::class.java.name,
        )
    }

    private fun toNotice(context: Context, sbn: StatusBarNotification, firstParty: Set<String>): Notice? {
        val kind = kindOf(sbn) ?: return null
        val n = sbn.notification
        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()

        var sender = title
        var preview = text
        val style = try {
            NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
        } catch (_: Exception) {
            null
        }
        val last = style?.messages?.lastOrNull()
        if (last != null) {
            val person = last.person?.name?.toString()?.trim().orEmpty()
            val message = last.text?.toString()?.trim().orEmpty()
            val group = style.conversationTitle?.toString()?.trim().orEmpty()
            if (group.isNotEmpty() && style.isGroupConversation) {
                sender = group
                if (message.isNotEmpty()) preview = if (person.isNotEmpty()) "$person: $message" else message
            } else {
                if (person.isNotEmpty()) sender = person
                if (message.isNotEmpty()) preview = message
            }
        }
        sender = plain(sender).replace(MESSAGE_COUNT, "")
        preview = plain(preview)
        if (sender.isEmpty() && preview.isEmpty()) return null
        if (sender.isEmpty()) sender = label(context, sbn.packageName)

        // Third-party apps are named, so "WhatsApp · …" is not mistaken for a text message
        if (sbn.packageName !in firstParty) {
            val app = label(context, sbn.packageName)
            preview = if (preview.isEmpty()) app else "$app · $preview"
        }
        return Notice(
            key = sbn.key,
            postTime = sbn.postTime,
            packageName = sbn.packageName,
            kind = kind,
            sender = sender,
            preview = preview,
            time = if (n.`when` > 0) n.`when` else sbn.postTime,
            contentIntent = n.contentIntent,
            autoCancel = n.flags and Notification.FLAG_AUTO_CANCEL != 0,
        )
    }

    /** Drops emoji and other pictographs, which would bring a third colour to Home, and tidies spaces. */
    private fun plain(text: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            val type = Character.getType(cp)
            val pictograph = type == Character.OTHER_SYMBOL.toInt() || type == Character.SURROGATE.toInt() ||
                    cp == 0xFE0F || cp == 0x200D || cp in 0x1F3FB..0x1F3FF
            if (!pictograph) out.appendCodePoint(cp)
        }
        return out.toString().replace(SPACES, " ").trim()
    }

    private fun defaultPhoneAndSmsApps(context: Context): Set<String> {
        val dialer = try {
            context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage
        } catch (_: Exception) {
            null
        }
        val sms = try {
            Telephony.Sms.getDefaultSmsPackage(context)
        } catch (_: Exception) {
            null
        }
        return setOfNotNull(dialer, sms)
    }

    private fun label(context: Context, packageName: String): String = labels.getOrPut(packageName) {
        try {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            packageName
        }
    }
}
