package app.olauncher.helper

/**
 * Which notifications become call and message rows on Home. Pure, so it can be unit tested.
 * Any app counts when its notification is a call or a message: no per-app list.
 */
object NoticeRules {

    const val MAX_ROWS = 3

    // Notification.CATEGORY_* values; CATEGORY_MISSED_CALL only exists from API 30
    private const val CATEGORY_CALL = "call"
    private const val CATEGORY_MISSED_CALL = "missed_call"
    private const val CATEGORY_MESSAGE = "msg"

    enum class Kind { CALL, MESSAGE }

    /** Null when the notification should not be shown. */
    fun kind(category: String?, isGroupSummary: Boolean, isOngoing: Boolean, isMessagingStyle: Boolean): Kind? {
        // Group summaries repeat their children; ongoing calls are the call in progress, not news
        if (isGroupSummary || isOngoing) return null
        return when {
            category == CATEGORY_CALL || category == CATEGORY_MISSED_CALL -> Kind.CALL
            category == CATEGORY_MESSAGE || isMessagingStyle -> Kind.MESSAGE
            else -> null
        }
    }

    /** The newest [MAX_ROWS] items, newest first. */
    fun <T> newest(items: List<T>, time: (T) -> Long): List<T> =
        items.sortedByDescending(time).take(MAX_ROWS)
}
