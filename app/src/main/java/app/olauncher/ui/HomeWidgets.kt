package app.olauncher.ui

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.provider.CalendarContract
import android.text.InputType
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import app.olauncher.R
import app.olauncher.data.Prefs
import app.olauncher.databinding.FragmentHomeBinding
import app.olauncher.databinding.ItemWidgetRowBinding
import app.olauncher.helper.CalendarEvents
import app.olauncher.helper.Checklist
import app.olauncher.helper.WidgetRules
import app.olauncher.helper.WidgetRules.Event
import app.olauncher.helper.WidgetRules.Task
import app.olauncher.helper.dpToPx
import app.olauncher.helper.showTextInputDialog
import app.olauncher.helper.showToast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Date

/**
 * The two home widgets: today's remaining events and a short checklist.
 * Each can be turned off; one alone takes the full width; with neither, the row is gone.
 */
class HomeWidgets(
    private val context: Context,
    private val binding: FragmentHomeBinding,
    private val prefs: Prefs,
    private val scope: CoroutineScope,
    private val askCalendarPermission: () -> Unit,
    private val openCalendarApp: () -> Unit,
) {
    private val inflater = LayoutInflater.from(context)
    private var events: List<Event> = emptyList()
    private var calendarJob: Job? = null

    /** Off while editing the home screen. */
    var enabled = true
        set(value) {
            if (field == value) return
            field = value
            // Only shown or hidden: the rows inside do not change while editing
            updateRowVisibility()
        }

    /** False when the grid would get too cramped; set from the layout pass. */
    private var fits = true

    init {
        binding.checklistAdd.setOnClickListener { addTask() }
        binding.calendarTitle.setOnClickListener { openCalendarApp() }
    }

    /** Reloads today's events, e.g. when Home is shown. */
    fun refresh() {
        render()
        if (!prefs.showCalendar || !CalendarEvents.hasPermission(context)) return
        calendarJob?.cancel()
        calendarJob = scope.launch {
            events = withContext(Dispatchers.IO) { CalendarEvents.upcomingToday(context) }
            renderCalendar()
        }
    }

    /**
     * Shows the row only while the grid keeps at least [WidgetRules.MIN_GRID_ROW_DP] per row.
     * [gridHeight] is the grid's current height; the row's own height is added back when it
     * is showing, so the answer does not flip-flop as the row comes and goes.
     */
    fun fitTo(gridHeight: Int, gridRows: Int) {
        val rowSpace = 132.dpToPx() + 12.dpToPx()
        val budget = gridHeight + if (binding.widgetRow.isVisible) rowSpace else 0
        val nowFits = WidgetRules.widgetsFit(budget, rowSpace, gridRows, WidgetRules.MIN_GRID_ROW_DP.dpToPx())
        if (nowFits != fits) {
            fits = nowFits
            render()
        }
    }

    private fun updateRowVisibility() {
        binding.widgetRow.isVisible = enabled && fits && (prefs.showCalendar || prefs.showChecklist)
    }

    fun render() {
        val calendar = prefs.showCalendar
        val checklist = prefs.showChecklist
        updateRowVisibility()
        binding.calendarWidget.isVisible = calendar
        binding.checklistWidget.isVisible = checklist
        binding.widgetGap.isVisible = calendar && checklist
        if (calendar) renderCalendar()
        if (checklist) renderChecklist()
    }

    // ---- Calendar ----

    private fun renderCalendar() {
        val rows = binding.calendarRows
        rows.removeAllViews()
        if (!CalendarEvents.hasPermission(context)) {
            addMessage(rows, context.getString(R.string.widget_allow_calendar), dim = false, onTap = askCalendarPermission)
            return
        }
        if (events.isEmpty()) {
            addMessage(rows, context.getString(R.string.widget_nothing_left), dim = true, onTap = openCalendarApp)
            return
        }
        val now = System.currentTimeMillis()
        val timeFormat = DateFormat.getTimeFormat(context)
        events.forEach { event ->
            val time = when {
                event.allDay -> context.getString(R.string.widget_all_day)
                event.begin <= now -> context.getString(R.string.widget_now)
                else -> timeFormat.format(Date(event.begin))
            }
            addRow(rows, time = time, text = event.title.ifEmpty { "—" }, onTap = { openEvent(event) })
        }
        fillRows(rows)
    }

    private fun openEvent(event: Event) {
        val intent = Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, event.id))
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, event.begin)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, event.end)
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            openCalendarApp()
        }
    }

    // ---- Checklist ----

    private fun renderChecklist() {
        val rows = binding.checklistRows
        rows.removeAllViews()
        val tasks = Checklist.load(prefs)
        if (tasks.isEmpty()) {
            addMessage(rows, context.getString(R.string.widget_checklist_empty), dim = true, onTap = ::addTask)
            return
        }
        WidgetRules.checklistOrder(tasks).forEach { index ->
            val task = tasks[index]
            addRow(
                rows,
                checked = task.done,
                text = task.text,
                dim = task.done,
                onTap = { toggle(index) },
                onHold = { remove(index) },
            )
        }
        fillRows(rows)
    }

    private fun toggle(index: Int) {
        val tasks = Checklist.load(prefs)
        val task = tasks.getOrNull(index) ?: return
        tasks[index] = task.copy(done = !task.done)
        Checklist.save(prefs, tasks)
        renderChecklist()
    }

    private fun remove(index: Int) {
        val tasks = Checklist.load(prefs)
        val task = tasks.getOrNull(index) ?: return
        tasks.removeAt(index)
        Checklist.save(prefs, tasks)
        context.showToast(context.getString(R.string.widget_checklist_removed, task.text))
        renderChecklist()
    }

    private fun addTask() {
        context.showTextInputDialog(
            title = R.string.widget_checklist_new,
            action = R.string.home_rename_save,
            hint = R.string.widget_checklist_hint,
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
        ) { text ->
            if (text.isEmpty()) return@showTextInputDialog
            val tasks = Checklist.load(prefs)
            tasks += Task(text, done = false)
            Checklist.save(prefs, tasks)
            renderChecklist()
        }
    }

    // ---- Rows ----

    private fun addRow(
        parent: ViewGroup,
        text: String,
        time: String? = null,
        checked: Boolean? = null,
        dim: Boolean = false,
        onTap: () -> Unit = {},
        onHold: (() -> Unit)? = null,
    ) {
        val row = ItemWidgetRowBinding.inflate(inflater, parent, true)
        row.rowText.text = text
        if (dim) row.rowText.alpha = 0.8f
        if (checked == true) row.rowText.paintFlags = row.rowText.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
        row.rowTime.isVisible = time != null
        row.rowTime.text = time
        row.rowCheck.isVisible = checked != null
        if (checked != null) row.rowCheck.setImageResource(
            if (checked) R.drawable.ic_pixel_box_checked else R.drawable.ic_pixel_box_empty
        )
        row.root.setOnClickListener { onTap() }
        if (onHold != null) row.root.setOnLongClickListener { onHold(); true }
    }

    /** A short message filling the widget body, wrapping onto up to three lines. */
    private fun addMessage(parent: ViewGroup, text: String, dim: Boolean, onTap: () -> Unit) {
        val row = ItemWidgetRowBinding.inflate(inflater, parent, true)
        row.root.layoutParams = (row.root.layoutParams as android.widget.LinearLayout.LayoutParams).apply {
            weight = WidgetRules.MAX_ROWS.toFloat()
        }
        row.root.gravity = android.view.Gravity.TOP
        row.rowText.maxLines = WidgetRules.MAX_ROWS
        row.rowText.text = text
        if (dim) row.rowText.alpha = 0.8f
        row.root.setOnClickListener { onTap() }
    }

    /** Pads with empty lines so rows keep the same height however many there are. */
    private fun fillRows(parent: ViewGroup) {
        while (parent.childCount < WidgetRules.MAX_ROWS) {
            ItemWidgetRowBinding.inflate(inflater, parent, true).root.visibility = View.INVISIBLE
        }
    }
}
