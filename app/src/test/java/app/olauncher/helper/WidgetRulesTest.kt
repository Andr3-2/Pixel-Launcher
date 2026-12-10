package app.olauncher.helper

import app.olauncher.helper.WidgetRules.Event
import app.olauncher.helper.WidgetRules.Task
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetRulesTest {

    private val hour = 3_600_000L
    private val startOfToday = 1_000L * hour
    private val endOfToday = startOfToday + 24 * hour
    private val now = startOfToday + 15 * hour
    private val todayUtcMidnight = 999L * hour

    private fun timed(id: Long, fromHour: Int, toHour: Int) =
        Event(id, "e$id", startOfToday + fromHour * hour, startOfToday + toHour * hour, allDay = false)

    @Test
    fun keepsOnlyWhatIsStillToComeToday() {
        val events = listOf(
            timed(1, 9, 10),   // over
            timed(2, 14, 16),  // on now
            timed(3, 18, 19),  // later
            timed(4, 26, 27),  // tomorrow
        )
        val ids = WidgetRules.upcoming(events, now, endOfToday, todayUtcMidnight).map { it.id }
        assertEquals(listOf(2L, 3L), ids)
    }

    @Test
    fun allDayEventsOnlyForTodayAndFirst() {
        val events = listOf(
            timed(1, 18, 19),
            Event(2, "today", todayUtcMidnight, todayUtcMidnight + 24 * hour, allDay = true),
            Event(3, "yesterday", todayUtcMidnight - 24 * hour, todayUtcMidnight, allDay = true),
        )
        val ids = WidgetRules.upcoming(events, now, endOfToday, todayUtcMidnight).map { it.id }
        assertEquals(listOf(2L, 1L), ids)
    }

    @Test
    fun atMostThreeAndNoDuplicates() {
        val events = listOf(timed(1, 16, 17), timed(1, 16, 17), timed(2, 17, 18), timed(3, 19, 20), timed(4, 21, 22))
        assertEquals(listOf(1L, 2L, 3L), WidgetRules.upcoming(events, now, endOfToday, todayUtcMidnight).map { it.id })
    }

    @Test
    fun checklistShowsOpenTasksFirst() {
        val tasks = listOf(Task("a", true), Task("b", false), Task("c", true), Task("d", false))
        assertEquals(listOf(1, 3, 0), WidgetRules.checklistOrder(tasks))
        assertEquals(emptyList<Int>(), WidgetRules.checklistOrder(emptyList()))
    }

    @Test
    fun widgetsStepAsideWhenTheGridWouldBeCramped() {
        // 4 rows need 256 px at 64 px each, plus a 144 px widget row
        assertTrue(WidgetRules.widgetsFit(budgetPx = 400, widgetRowPx = 144, gridRows = 4, minRowPx = 64))
        assertFalse(WidgetRules.widgetsFit(budgetPx = 399, widgetRowPx = 144, gridRows = 4, minRowPx = 64))
    }
}
