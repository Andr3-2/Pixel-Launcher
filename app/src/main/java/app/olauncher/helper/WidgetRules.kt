package app.olauncher.helper

/** Pure rules for the home widgets. Unit tested. */
object WidgetRules {

    const val MAX_ROWS = 3

    data class Event(val id: Long, val title: String, val begin: Long, val end: Long, val allDay: Boolean)

    /**
     * Events still to come today, all-day ones first, then by start time.
     * [todayUtcMidnight] is today's local date as UTC midnight: the calendar stores
     * all-day events that way, so a local-day query can return a neighbour day's all-day event.
     */
    fun upcoming(events: List<Event>, now: Long, endOfToday: Long, todayUtcMidnight: Long): List<Event> =
        events
            .filter { e ->
                if (e.allDay) e.begin == todayUtcMidnight
                else e.end > now && e.begin < endOfToday
            }
            .distinctBy { Triple(it.id, it.begin, it.end) }
            .sortedWith(compareByDescending<Event> { it.allDay }.thenBy { it.begin })
            .take(MAX_ROWS)

    data class Task(val text: String, val done: Boolean)

    /** What the checklist widget shows: open tasks first, in order, then ticked ones. Indexes into [tasks]. */
    fun checklistOrder(tasks: List<Task>): List<Int> =
        (tasks.indices.filter { !tasks[it].done } + tasks.indices.filter { tasks[it].done }).take(MAX_ROWS)

    /** Widgets need their row plus a usable grid: below this many dp per grid row they step aside. */
    const val MIN_GRID_ROW_DP = 64

    fun widgetsFit(budgetPx: Int, widgetRowPx: Int, gridRows: Int, minRowPx: Int): Boolean =
        budgetPx - widgetRowPx >= gridRows * minRowPx
}
