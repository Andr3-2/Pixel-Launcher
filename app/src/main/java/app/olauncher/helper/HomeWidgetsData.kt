package app.olauncher.helper

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import app.olauncher.data.Prefs
import app.olauncher.helper.WidgetRules.Event
import app.olauncher.helper.WidgetRules.Task
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone

/** Today's events from the phone's calendars. Read only; nothing leaves the phone. */
object CalendarEvents {

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
                PackageManager.PERMISSION_GRANTED

    /** Call off the main thread. Empty without permission or on any error. */
    fun upcomingToday(context: Context): List<Event> {
        if (!hasPermission(context)) return emptyList()
        val now = System.currentTimeMillis()
        val local = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val startOfToday = local.timeInMillis
        // All-day events are stored as UTC midnight of their date
        val todayUtcMidnight = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH))
        }.timeInMillis
        val endOfToday = local.apply { add(Calendar.DAY_OF_MONTH, 1) }.timeInMillis
        // Widen by a day each side so all-day events stored in UTC are not missed
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().let {
            android.content.ContentUris.appendId(it, startOfToday - DAY)
            android.content.ContentUris.appendId(it, endOfToday + DAY)
            it.build()
        }
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
        )
        val selection = "${CalendarContract.Instances.VISIBLE} = 1 AND " +
                "${CalendarContract.Instances.SELF_ATTENDEE_STATUS} != ${CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED}"
        val events = mutableListOf<Event>()
        try {
            context.contentResolver.query(uri, projection, selection, null, null)?.use { c ->
                while (c.moveToNext()) {
                    events += Event(
                        id = c.getLong(0),
                        title = c.getString(1)?.trim().orEmpty(),
                        begin = c.getLong(2),
                        end = c.getLong(3),
                        allDay = c.getInt(4) == 1,
                    )
                }
            }
        } catch (_: Exception) {
            return emptyList()
        }
        return WidgetRules.upcoming(events, now, endOfToday, todayUtcMidnight)
    }

    private const val DAY = 24 * 60 * 60 * 1000L
}

/** The checklist, kept in the launcher's own preferences. */
object Checklist {

    fun load(prefs: Prefs): MutableList<Task> = try {
        val array = JSONArray(prefs.checklistJson ?: "[]")
        MutableList(array.length()) { i ->
            val o = array.getJSONObject(i)
            Task(o.getString("text"), o.optBoolean("done"))
        }
    } catch (_: Exception) {
        mutableListOf()
    }

    fun save(prefs: Prefs, tasks: List<Task>) {
        val array = JSONArray()
        tasks.forEach { array.put(JSONObject().put("text", it.text).put("done", it.done)) }
        prefs.checklistJson = array.toString()
    }
}
