package app.olauncher.ui

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.Observer
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import app.olauncher.MainViewModel
import app.olauncher.R
import app.olauncher.data.AppModel
import app.olauncher.data.Constants
import app.olauncher.data.HomeItem
import app.olauncher.data.Prefs
import app.olauncher.databinding.FragmentHomeBinding
import app.olauncher.databinding.ItemHomeNoticeBinding
import app.olauncher.helper.HomeApps
import app.olauncher.helper.Notice
import app.olauncher.helper.NoticeRules
import app.olauncher.helper.Notices
import app.olauncher.helper.createDialog
import app.olauncher.helper.PixelIcons
import app.olauncher.helper.Weather
import app.olauncher.helper.WeatherRules
import app.olauncher.helper.dpToPx
import app.olauncher.helper.perf
import app.olauncher.helper.expandNotificationDrawer
import app.olauncher.helper.getUserHandleFromString
import app.olauncher.helper.openAlarmApp
import app.olauncher.helper.openCalendar
import app.olauncher.helper.openCameraApp
import app.olauncher.helper.openDialerApp
import app.olauncher.helper.showKeyboard
import app.olauncher.helper.showTextInputDialog
import app.olauncher.helper.showToast
import app.olauncher.listener.MediaNotificationListener
import app.olauncher.listener.OnSwipeTouchListener
import app.olauncher.listener.ViewSwipeTouchListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min

/** Pixel icons are drawn this big, rounded down to a whole multiple of the icon size. */
private const val ICON_SIZE_DP = 56

class HomeFragment : BaseFragment(), View.OnClickListener, View.OnLongClickListener {

    private lateinit var prefs: Prefs
    private lateinit var viewModel: MainViewModel
    private lateinit var deviceManager: DevicePolicyManager

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    /** Apps on the grid, in order. Loaded off the main thread in [populateHomeScreen]. */
    private var items: MutableList<HomeItem> = mutableListOf()
    private var icons: Map<String, Bitmap?> = emptyMap()
    private var iconDetail = PixelIcons.DEFAULT_DETAIL
    private var loadJob: Job? = null
    private var player: HomePlayer? = null
    private var notices: List<Notice> = emptyList()
    private var weatherJob: Job? = null
    private var widgets: HomeWidgets? = null

    private val calendarPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (_binding == null) return@registerForActivityResult
        if (!granted) requireContext().showToast(R.string.widget_calendar_denied)
        widgets?.refresh()
    }

    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (_binding == null) return@registerForActivityResult
        if (granted) refreshWeather(force = true)
        else requireContext().showToast(R.string.weather_permission_denied)
        promptsFor = null
        renderEditMode()
    }

    /** In edit mode, the index of the app picked up to move, or -1. */
    private var selected = -1

    /** While an app is held and dragged in edit mode, its current index, or -1. */
    private var dragging = -1

    /** Grid views kept between renders: one per app slot, the grid rows, and the + slot. */
    private val cellViews = mutableListOf<View?>()
    private val rowViews = mutableListOf<LinearLayout>()
    private var addCellView: View? = null

    /** The edit state the widgets and notices were last drawn for, or null before the first draw. */
    private var renderedEditing: Boolean? = null

    /** The edit state the permission prompts were last checked for, or null to check again. */
    private var promptsFor: Boolean? = null

    /** The grid row setting the grid was last built for. */
    private var renderedGridRows = -1

    private val editBackCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = setEditing(false)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = perf("inflateHome") { FragmentHomeBinding.inflate(inflater, container, false) }
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        prefs = Prefs(requireContext())
        viewModel = activity?.run {
            ViewModelProvider(this)[MainViewModel::class.java]
        } ?: throw Exception("Invalid Activity")

        deviceManager = context?.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager

        // Keep the info box below the status bar when it is showing (setting, or during a call)
        val basePaddingTop = binding.homeContent.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(binding.homeContent) { content, insets ->
            val statusBar = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            content.updatePadding(top = maxOf(basePaddingTop, statusBar + 12.dpToPx()))
            insets
        }
        binding.homeGrid.addOnLayoutChangeListener { grid, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) grid.post {
                applyRowHeights()
                widgets?.fitTo(grid.height, prefs.gridRows)
            }
        }
        binding.homeArt.grid = binding.homeGrid
        binding.homeGrid.setOnDragListener { _, event -> onGridDrag(event) }

        player = HomePlayer(requireContext(), binding, viewLifecycleOwner.lifecycleScope) {
            binding.homeGrid.post { applyRowHeights() }
        }

        widgets = HomeWidgets(
            requireContext(), binding, prefs, viewLifecycleOwner.lifecycleScope,
            askCalendarPermission = { calendarPermission.launch(android.Manifest.permission.READ_CALENDAR) },
            openCalendarApp = ::openCalendarApp,
        )

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                Notices.items.collect { notices = it; renderNotices() }
            }
        }

        initObservers()
        initSwipeTouchListener()
        initClickListeners()
        renderEditMode()
    }

    override fun onStart() {
        super.onStart()
        player?.start()
        binding.homeArt.setRunning(true)
    }

    override fun onStop() {
        player?.stop()
        binding.homeArt.setRunning(false)
        super.onStop()
    }

    override fun onPause() {
        editBackCallback.remove()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        // Registered here, not in onViewCreated: after a cold start the activity's own Back handler
        // is added after the view's start and would win, so Back would not leave edit mode
        requireActivity().onBackPressedDispatcher.addCallback(editBackCallback)
        promptsFor = null
        populateHomeScreen()
        binding.homeArt.refresh()
        viewModel.isOlauncherDefault()
        refreshWeather()
        widgets?.refresh()
        if (prefs.showStatusBar) showStatusBar()
        else hideStatusBar()
    }

    override fun onClick(view: View) {
        when (view.id) {
            R.id.lock -> {}
            R.id.clock -> openClockApp()
            R.id.date -> openCalendarApp()
            R.id.setDefaultLauncher -> viewModel.resetLauncherLiveData.call()
            R.id.otherApps -> openDrawer()
            R.id.editTheme -> openSettings()
            R.id.editAdd -> renameSelected()
            R.id.editDone -> setEditing(false)
            R.id.editMusicPrompt -> openNotificationAccess()
            R.id.editWeatherPrompt -> askForLocation()
        }
    }

    override fun onLongClick(view: View): Boolean {
        when (view.id) {
            R.id.clock -> {
                showAppList(Constants.FLAG_SET_CLOCK_APP)
                prefs.clockAppPackage = ""
                prefs.clockAppClassName = ""
                prefs.clockAppUser = ""
            }

            R.id.date -> {
                showAppList(Constants.FLAG_SET_CALENDAR_APP)
                prefs.calendarAppPackage = ""
                prefs.calendarAppClassName = ""
                prefs.calendarAppUser = ""
            }

            R.id.setDefaultLauncher -> {
                prefs.hideSetDefaultLauncher = true
                binding.setDefaultLauncher.visibility = View.GONE
                if (viewModel.isOlauncherDefault.value != true) {
                    requireContext().showToast(R.string.set_as_default_launcher)
                    findNavController().navigate(R.id.action_mainFragment_to_settingsFragment)
                }
            }
        }
        return true
    }

    private fun openClockApp() {
        if (prefs.clockAppPackage.isBlank())
            openAlarmApp(requireContext())
        else
            launchApp("Clock", prefs.clockAppPackage, prefs.clockAppClassName, prefs.clockAppUser)
    }

    private fun openCalendarApp() {
        if (prefs.calendarAppPackage.isBlank())
            openCalendar(requireContext())
        else
            launchApp("Calendar", prefs.calendarAppPackage, prefs.calendarAppClassName, prefs.calendarAppUser)
    }

    private fun initObservers() {
        if (prefs.firstSettingsOpen) {
            binding.firstRunTips.visibility = View.VISIBLE
            binding.setDefaultLauncher.visibility = View.GONE
        } else binding.firstRunTips.visibility = View.GONE

        viewModel.refreshHome.observe(viewLifecycleOwner) {
            populateHomeScreen()
        }
        viewModel.isOlauncherDefault.observe(viewLifecycleOwner, Observer {
            if (it != true && prefs.dailyWallpaper && prefs.appTheme == AppCompatDelegate.MODE_NIGHT_YES) {
                prefs.dailyWallpaper = false
                viewModel.cancelWallpaperWorker()
            }
            if (binding.firstRunTips.isVisible) return@Observer
            binding.setDefaultLauncher.isVisible = it.not() && prefs.hideSetDefaultLauncher.not()
        })
        viewModel.toggleDateTime.observe(viewLifecycleOwner) {
            populateDateTime()
        }
    }

    private fun initSwipeTouchListener() {
        binding.mainLayout.setOnTouchListener(getSwipeGestureListener(requireContext()))
    }

    private fun initClickListeners() {
        binding.lock.setOnClickListener(this)
        binding.clock.setOnClickListener(this)
        binding.date.setOnClickListener(this)
        binding.clock.setOnLongClickListener(this)
        binding.date.setOnLongClickListener(this)
        binding.setDefaultLauncher.setOnClickListener(this)
        binding.setDefaultLauncher.setOnLongClickListener(this)
        binding.otherApps.setOnClickListener(this)
        binding.editTheme.setOnClickListener(this)
        binding.editAdd.setOnClickListener(this)
        binding.editDone.setOnClickListener(this)
        binding.editMusicPrompt.setOnClickListener(this)
        binding.editWeatherPrompt.setOnClickListener(this)
    }

    private fun populateDateTime() {
        binding.dateTimeLayout.isVisible =
            !viewModel.homeEditing && prefs.dateTimeVisibility != Constants.DateTime.OFF
        binding.clock.isVisible = Constants.DateTime.isTimeVisible(prefs.dateTimeVisibility)
        binding.date.isVisible = Constants.DateTime.isDateVisible(prefs.dateTimeVisibility)

        val dateFormat = SimpleDateFormat("EEE, d MMM", Locale.getDefault())
        var dateText = dateFormat.format(Date())

        if (!prefs.showStatusBar) {
            val battery = (requireContext().getSystemService(Context.BATTERY_SERVICE) as BatteryManager)
                .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            if (battery > 0)
                dateText = getString(R.string.day_battery, dateText, battery)
        }
        binding.date.text = dateText.replace(".,", ",")
        renderWeather()
    }

    // ---- Home grid ----

    private fun populateHomeScreen() {
        populateDateTime()
        renderEditMode()
        val context = requireContext().applicationContext
        val detail = prefs.iconDetail
        loadJob?.cancel()
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            val (loaded, loadedIcons) = withContext(Dispatchers.IO) {
                val all = HomeApps.load(context, prefs)
                // Drop apps that were uninstalled and shortcuts that were unpinned
                val available = all.filter { HomeApps.isAvailable(context, it) }
                if (available.size != all.size) HomeApps.save(prefs, available)
                // Cached per app version, so this is quick after the first time
                val pixelIcons = available.associate { it.key to PixelIcons.get(context, it, detail) }
                PixelIcons.trimDiskCache(context)
                available.toMutableList() to pixelIcons
            }
            // Coming back to Home usually changes nothing: then the grid stays as it is
            val unchanged = loaded == items && loadedIcons == icons && detail == iconDetail &&
                    renderedGridRows == prefs.gridRows && binding.homeGrid.childCount > 0
            icons = loadedIcons
            iconDetail = detail
            items = loaded
            if (selected >= items.size) selected = -1
            renderEditMode()
            if (!unchanged) renderGrid()
        }
    }

    /**
     * Builds [Prefs.gridRows] rows of 4 cells. The grid has a fixed size and never scrolls.
     * Cell views are kept per slot and only re-bound, so moving apps or dragging one inflates nothing.
     */
    private fun renderGrid(): Unit = perf("renderGrid") {
        val grid = binding.homeGrid
        grid.removeAllViews()
        val rows = prefs.gridRows
        renderedGridRows = rows
        val max = HomeApps.COLUMNS * rows
        val shown = items.take(max)
        val showAddSlot = viewModel.homeEditing && items.size < max
        val rowHeight = rowHeight()
        // Only the rows in use, so the apps sit right above Other apps; the grid is bottom-aligned
        val used = shown.size + if (showAddSlot) 1 else 0
        val drawnRows = (used + HomeApps.COLUMNS - 1) / HomeApps.COLUMNS

        for (r in 0 until drawnRows) {
            while (rowViews.size <= r) rowViews += LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            val row = rowViews[r]
            row.removeAllViews()
            row.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowHeight)
            for (c in 0 until HomeApps.COLUMNS) {
                val index = r * HomeApps.COLUMNS + c
                val cell = when {
                    index < shown.size -> appCell(row, index).also { bindCell(it, index, shown[index]) }
                    index == shown.size && showAddSlot -> addCell(row)
                    else -> Space(requireContext()).apply {
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                    }
                }
                (cell.parent as? ViewGroup)?.removeView(cell)
                row.addView(cell)
            }
            grid.addView(row)
        }
    }

    /** The view for slot [index], made once; its listeners act on whatever app is in that slot. */
    private fun appCell(row: ViewGroup, index: Int): View {
        cellViews.getOrNull(index)?.let { return it }
        val cell = layoutInflater.inflate(R.layout.item_home_app, row, false)
        cell.findViewById<View>(R.id.cellRemove).setOnClickListener { removeItem(index) }
        cell.setOnTouchListener(cellTouchListener(cell, { cellClicked(index) }, { cellLongClicked(index, cell) }))
        // Keyboard / d-pad and accessibility; touch goes through the listener above
        cell.setOnClickListener { cellClicked(index) }
        cell.setOnLongClickListener { cellLongClicked(index); true }
        while (cellViews.size < index) cellViews += null
        if (cellViews.size == index) cellViews += cell else cellViews[index] = cell
        return cell
    }

    private fun bindCell(cell: View, index: Int, item: HomeItem) {
        val icon = cell.findViewById<ImageView>(R.id.cellIcon)
        val label = cell.findViewById<TextView>(R.id.cellLabel)
        if (cell.getTag(R.id.cellIcon) !== icons[item.key] || cell.getTag(R.id.cellLabel) != iconDetail) {
            setPixelIcon(icon, icons[item.key])
            cell.setTag(R.id.cellIcon, icons[item.key])
            cell.setTag(R.id.cellLabel, iconDetail)
        }
        label.text = item.label
        cell.contentDescription = item.label
        cell.findViewById<View>(R.id.cellRemove).isVisible = viewModel.homeEditing
        bindCellState(cell, index)
    }

    /** Outline for the picked-up app; the dragged app leaves a dashed hole where it would land. */
    private fun bindCellState(cell: View, index: Int) {
        val content = cell.findViewById<View>(R.id.cellContent)
        val held = index == dragging
        when {
            held -> content.setBackgroundResource(R.drawable.bg_pixel_box_dashed)
            viewModel.homeEditing && index == selected -> content.setBackgroundResource(R.drawable.bg_pixel_box)
            else -> content.background = null
        }
        val visibility = if (held) View.INVISIBLE else View.VISIBLE
        cell.findViewById<View>(R.id.cellIcon).visibility = visibility
        cell.findViewById<View>(R.id.cellLabel).visibility = visibility
    }

    /** Selection changes only redraw outlines: nothing is rebuilt or laid out again. */
    private fun refreshCellStates() {
        val shown = min(items.size, HomeApps.COLUMNS * prefs.gridRows)
        for (i in 0 until shown) cellViews.getOrNull(i)?.let { bindCellState(it, i) }
    }

    /**
     * Shows a pixel icon filling the same [ICON_SIZE_DP] box at every detail level, so detail
     * changes only how fine the pixels are. Scaled with no smoothing, so pixels stay crisp; at a
     * non-whole scale some are one screen pixel wider than others, too small to see.
     * The image is a white mask; the view tints it with ink.
     */
    private fun setPixelIcon(view: ImageView, bitmap: Bitmap?) {
        if (bitmap == null) {
            view.setImageDrawable(null)
            return
        }
        val size = ICON_SIZE_DP.dpToPx()
        if (view.layoutParams.width != size || view.layoutParams.height != size)
            view.layoutParams = view.layoutParams.apply {
                width = size
                height = size
            }
        view.setImageDrawable(BitmapDrawable(resources, bitmap).apply {
            isFilterBitmap = false
            setAntiAlias(false)
        })
    }

    private fun addCell(row: ViewGroup): View {
        addCellView?.let { return it }
        val cell = layoutInflater.inflate(R.layout.item_home_app, row, false)
        cell.findViewById<View>(R.id.cellContent).setBackgroundResource(R.drawable.bg_pixel_box_dashed)
        cell.findViewById<View>(R.id.cellIcon).visibility = View.GONE
        cell.findViewById<TextView>(R.id.cellLabel).apply {
            text = "+"
            textSize = 24f
        }
        cell.contentDescription = getString(R.string.home_add_slot)
        cell.setOnTouchListener(cellTouchListener(cell, ::addSlotClicked, {}))
        cell.setOnClickListener { addSlotClicked() }
        addCellView = cell
        return cell
    }

    /** Rows are 72dp, smaller when the grid area is too short for them (landscape, big fonts). */
    private fun rowHeight(): Int {
        val full = 92.dpToPx()
        val available = _binding?.homeGrid?.height ?: 0
        return if (available > 0) min(full, available / prefs.gridRows) else full
    }

    private fun applyRowHeights() {
        val grid = _binding?.homeGrid ?: return
        val height = rowHeight()
        for (i in 0 until grid.childCount) {
            val row = grid.getChildAt(i)
            val params = row.layoutParams
            if (params.height != height) {
                params.height = height
                row.layoutParams = params
            }
        }
        _binding?.homeArt?.invalidate()
    }

    private fun cellClicked(index: Int) {
        val item = items.getOrNull(index) ?: return
        if (!viewModel.homeEditing) {
            launchItem(item)
            return
        }
        val moving = selected >= 0 && selected != index
        when (selected) {
            -1 -> selected = index
            index -> selected = -1
            else -> {
                moveItem(selected, index)
                selected = -1
            }
        }
        renderEditMode()
        // Picking up or putting down only changes outlines; a move rebinds the slots
        if (moving) renderGrid() else refreshCellStates()
    }

    private fun cellLongClicked(index: Int, cell: View? = null) {
        if (viewModel.homeEditing) {
            if (cell != null) startDrag(index, cell)
            return
        }
        viewModel.homeEditing = true
        selected = index
        renderEditMode()
        renderGrid()
    }

    /** Edit mode: hold an app to pick it up; the others make room as it is dragged over them. */
    private fun startDrag(index: Int, cell: View) {
        if (index !in items.indices || dragging >= 0) return
        val content = cell.findViewById<View>(R.id.cellContent)
        dragging = index // before the call: the grid is asked whether it takes part during it
        val started = cell.startDragAndDrop(
            android.content.ClipData.newPlainText("", ""),
            View.DragShadowBuilder(content), null, 0,
        )
        if (!started) {
            dragging = -1
            return
        }
        cell.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        selected = -1
        renderEditMode()
        renderGrid()
    }

    private fun onGridDrag(event: android.view.DragEvent): Boolean {
        when (event.action) {
            android.view.DragEvent.ACTION_DRAG_STARTED -> return dragging >= 0
            android.view.DragEvent.ACTION_DRAG_LOCATION -> {
                val target = gridIndexAt(event.x, event.y) ?: return true
                if (target != dragging && dragging in items.indices && target in items.indices) {
                    items.add(target, items.removeAt(dragging))
                    dragging = target
                    renderGrid()
                }
            }
            android.view.DragEvent.ACTION_DRAG_ENDED -> if (dragging >= 0) {
                dragging = -1
                HomeApps.save(prefs, items)
                if (_binding != null) {
                    renderEditMode()
                    renderGrid()
                }
            }
        }
        return true
    }

    /** The app slot under a point in the grid's coordinates, or null between rows. */
    private fun gridIndexAt(x: Float, y: Float): Int? {
        val grid = _binding?.homeGrid ?: return null
        for (r in 0 until grid.childCount) {
            val row = grid.getChildAt(r)
            if (y < row.top || y >= row.bottom || row.width <= 0) continue
            val column = ((x - row.left) / (row.width / HomeApps.COLUMNS.toFloat())).toInt()
                .coerceIn(0, HomeApps.COLUMNS - 1)
            return (r * HomeApps.COLUMNS + column).coerceAtMost(items.size - 1)
        }
        return null
    }

    private fun addSlotClicked() {
        if (selected >= 0) {
            moveItem(selected, items.size - 1)
            selected = -1
            renderEditMode()
            renderGrid()
        } else openAddApps()
    }

    private fun moveItem(from: Int, to: Int) {
        if (from !in items.indices || to !in items.indices) return
        items.add(to, items.removeAt(from))
        HomeApps.save(prefs, items)
    }

    private fun removeItem(index: Int) {
        if (index !in items.indices) return
        items.removeAt(index)
        HomeApps.save(prefs, items)
        selected = -1
        renderEditMode()
        renderGrid()
    }

    // ---- Edit mode ----

    private fun setEditing(on: Boolean) {
        if (_binding == null) return
        viewModel.homeEditing = on
        selected = -1
        populateDateTime()
        renderEditMode()
        renderGrid()
    }

    private fun renderEditMode(): Unit = perf("renderEditMode") {
        val editing = viewModel.homeEditing
        editBackCallback.isEnabled = editing
        binding.editBar.isVisible = editing
        binding.dateTimeLayout.isVisible = !editing && prefs.dateTimeVisibility != Constants.DateTime.OFF
        // Text layout is slow with the pixel fonts (several ms), so the fixed hint is never
        // re-set; only the picked-up line is, and only when its text actually changes
        val picked = items.getOrNull(selected)
        if (picked != null) {
            val moving = getString(R.string.home_edit_moving, picked.label)
            if (binding.editMoving.text?.toString() != moving) binding.editMoving.text = moving
        }
        binding.editHint.isVisible = picked == null
        binding.editMoving.isVisible = picked != null
        // Rename shows only with an app picked up; the dashed + slot adds apps
        binding.editAdd.isVisible = picked != null
        player?.enabled = !editing && prefs.showPlayer
        // Permission prompts: checked when edit mode opens or closes and after a trip away
        // from Home (onResume clears promptsFor), not on every tap
        if (promptsFor != editing) {
            promptsFor = editing
            binding.editMusicPrompt.isVisible = editing && (prefs.showPlayer || prefs.showNotices) &&
                    !MediaNotificationListener.isEnabled(requireContext())
            binding.editWeatherPrompt.isVisible = editing && prefs.showWeather && !Weather.hasPermission(requireContext())
        }
        // The widgets and notices only change with edit mode itself, not with each tap inside it
        if (renderedEditing != editing) {
            renderedEditing = editing
            widgets?.enabled = !editing
            renderNotices()
        }
    }

    // ---- Weather ----

    private fun askForLocation() {
        requireContext().showToast(getString(R.string.weather_permission_reason), Toast.LENGTH_LONG)
        locationPermission.launch(android.Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    /** Fetches weather when Home is shown and the last fetch is over 30 minutes old. */
    private fun refreshWeather(force: Boolean = false) {
        if (!prefs.showWeather || !Weather.hasPermission(requireContext())) return
        if (weatherJob?.isActive == true) return
        val cached = Weather.cached(prefs)
        if (!force && cached != null && !WeatherRules.isStale(cached.fetchedAt, System.currentTimeMillis())) return
        val context = requireContext().applicationContext
        weatherJob = viewLifecycleOwner.lifecycleScope.launch {
            if (Weather.refresh(context, prefs) != null) renderWeather()
        }
    }

    private fun renderWeather() {
        if (_binding == null) return
        val weather = Weather.cached(prefs)?.takeIf {
            prefs.showWeather && Weather.hasPermission(requireContext()) &&
                    !WeatherRules.isTooOld(it.fetchedAt, System.currentTimeMillis())
        }
        binding.weatherLine.isVisible = weather != null
        binding.weatherPlace.isVisible = weather != null
        if (weather == null) return
        val condition = WeatherRules.condition(weather.code)
        binding.weatherIcon.setImageResource(weatherIcon(condition, weather.isDay))
        binding.weatherText.text = getString(R.string.weather_line, weather.temperature, getString(weatherLabel(condition)))
        binding.weatherPlace.text = weather.city
            ?.let { getString(R.string.weather_place, it, weather.high, weather.low) }
            ?: getString(R.string.weather_high_low, weather.high, weather.low)
    }

    private fun weatherIcon(condition: WeatherRules.Condition, isDay: Boolean): Int = when (condition) {
        WeatherRules.Condition.CLEAR, WeatherRules.Condition.MAINLY_CLEAR ->
            if (isDay) R.drawable.ic_pixel_sun else R.drawable.ic_pixel_moon
        WeatherRules.Condition.PARTLY_CLOUDY -> if (isDay) R.drawable.ic_pixel_partly_cloudy else R.drawable.ic_pixel_cloud
        WeatherRules.Condition.FOG -> R.drawable.ic_pixel_fog
        WeatherRules.Condition.DRIZZLE, WeatherRules.Condition.RAIN, WeatherRules.Condition.SHOWERS -> R.drawable.ic_pixel_rain
        WeatherRules.Condition.SNOW -> R.drawable.ic_pixel_snow
        WeatherRules.Condition.THUNDER -> R.drawable.ic_pixel_storm
        else -> R.drawable.ic_pixel_cloud
    }

    private fun weatherLabel(condition: WeatherRules.Condition): Int = when (condition) {
        WeatherRules.Condition.CLEAR -> R.string.weather_clear
        WeatherRules.Condition.MAINLY_CLEAR -> R.string.weather_mainly_clear
        WeatherRules.Condition.PARTLY_CLOUDY -> R.string.weather_partly_cloudy
        WeatherRules.Condition.FOG -> R.string.weather_fog
        WeatherRules.Condition.DRIZZLE -> R.string.weather_drizzle
        WeatherRules.Condition.RAIN -> R.string.weather_rain
        WeatherRules.Condition.SHOWERS -> R.string.weather_showers
        WeatherRules.Condition.SNOW -> R.string.weather_snow
        WeatherRules.Condition.THUNDER -> R.string.weather_thunder
        else -> R.string.weather_overcast
    }

    // ---- Calls and messages ----

    private fun renderNotices() {
        if (_binding == null) return
        val list = binding.noticeList
        val rows = if (viewModel.homeEditing || !prefs.showNotices) emptyList() else notices
        list.removeAllViews()
        list.isVisible = rows.isNotEmpty()
        val timeFormat = android.text.format.DateFormat.getTimeFormat(requireContext())
        val dateFormat = SimpleDateFormat("d MMM", Locale.getDefault())
        val startOfToday = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        rows.forEach { notice ->
            val row = ItemHomeNoticeBinding.inflate(layoutInflater, list, true)
            row.noticeIcon.setImageResource(
                if (notice.kind == NoticeRules.Kind.CALL) R.drawable.ic_pixel_phone else R.drawable.ic_pixel_chat
            )
            row.noticeSender.text = notice.sender
            row.noticePreview.text = notice.preview
            row.noticeTime.text = Date(notice.time).let {
                if (notice.time >= startOfToday) timeFormat.format(it) else dateFormat.format(it)
            }
            row.root.setOnTouchListener(cellTouchListener(row.root, { Notices.open(requireContext(), notice) }, {}))
        }
    }

    /** Opens the system screen where Olauncher can be given notification access, for the player. */
    private fun openNotificationAccess() {
        requireContext().showToast(getString(R.string.player_access_explained))
        val component = MediaNotificationListener.component(requireContext())
        val detail = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component.flattenToString())
        else null
        val list = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        try {
            startActivity(detail ?: list)
        } catch (_: Exception) {
            try {
                startActivity(list)
            } catch (_: Exception) {
            }
        }
    }

    private fun renameSelected() {
        val index = selected
        val item = items.getOrNull(index) ?: return
        requireContext().showTextInputDialog(
            title = R.string.home_rename_title,
            action = R.string.home_rename_save,
            initial = item.label,
        ) { name ->
            if (name.isNotEmpty() && index in items.indices && items[index].key == item.key) {
                items[index] = item.copy(label = name)
                HomeApps.save(prefs, items)
            }
            selected = -1
            renderEditMode()
            renderGrid()
        }
    }

    private fun openAddApps() {
        if (items.size >= HomeApps.max(prefs)) {
            requireContext().showToast(getString(R.string.home_full))
            return
        }
        selected = -1
        showAppList(Constants.FLAG_ADD_HOME_APP)
    }

    private fun openSettings() {
        viewModel.homeEditing = false
        try {
            findNavController().navigate(R.id.action_mainFragment_to_settingsFragment)
            viewModel.firstOpen(false)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun openDrawer() {
        if (viewModel.homeEditing) openAddApps()
        else showAppList(Constants.FLAG_LAUNCH_APP)
    }

    // ---- Launching ----

    private fun launchItem(item: HomeItem) {
        if (item.isShortcut && item.shortcutId.isNotEmpty())
            launchShortcut(item.shortcutId, item.pkg, item.label, item.user)
        else
            launchApp(item.label, item.pkg, item.activity, item.user)
    }

    private fun launchAppOrShortcut(
        appName: String,
        packageName: String,
        activityClassName: String?,
        shortcutId: String?,
        isShortcut: Boolean,
        userString: String,
        fallback: (() -> Unit)? = null,
    ) {
        if (isShortcut && !shortcutId.isNullOrEmpty()) {
            launchShortcut(
                packageName = packageName,
                shortcutId = shortcutId,
                shortcutLabel = appName,
                userString = userString
            )
        } else if (packageName.isNotEmpty()) {
            launchApp(
                appName = appName,
                packageName = packageName,
                activityClassName = activityClassName,
                userString = userString
            )
        } else {
            fallback?.invoke()
        }
    }

    private fun launchShortcut(shortcutId: String, packageName: String, shortcutLabel: String, userString: String) {
        viewModel.selectedApp(
            AppModel.PinnedShortcut(
                shortcutId = shortcutId,
                appLabel = shortcutLabel,
                user = getUserHandleFromString(requireContext(), userString),
                key = null,
                appPackage = packageName,
                isNew = false,
            ),
            Constants.FLAG_LAUNCH_APP
        )
    }

    private fun launchApp(appName: String, packageName: String, activityClassName: String?, userString: String) {
        viewModel.selectedApp(
            AppModel.App(
                appLabel = appName,
                key = null,
                appPackage = packageName,
                activityClassName = activityClassName,
                isNew = false,
                user = getUserHandleFromString(requireContext(), userString)
            ),
            Constants.FLAG_LAUNCH_APP
        )
    }

    private fun openSwipeRightApp() {
        if (!prefs.swipeRightEnabled) return
        launchAppOrShortcut(
            appName = prefs.appNameSwipeRight,
            packageName = prefs.appPackageSwipeRight,
            activityClassName = prefs.appActivityClassNameRight,
            shortcutId = prefs.shortcutIdSwipeRight,
            isShortcut = prefs.isShortcutSwipeRight,
            userString = prefs.appUserSwipeRight,
            fallback = { openDialerApp(requireContext()) }
        )
    }

    private fun openSwipeLeftApp() {
        if (!prefs.swipeLeftEnabled) return
        launchAppOrShortcut(
            appName = prefs.appNameSwipeLeft,
            packageName = prefs.appPackageSwipeLeft,
            activityClassName = prefs.appActivityClassNameSwipeLeft,
            shortcutId = prefs.shortcutIdSwipeLeft,
            isShortcut = prefs.isShortcutSwipeLeft,
            userString = prefs.appUserSwipeLeft,
            fallback = { openCameraApp(requireContext()) }
        )
    }

    private fun showAppList(flag: Int, rename: Boolean = false, includeHiddenApps: Boolean = false) {
        viewModel.getAppList(includeHiddenApps)
        try {
            findNavController().navigate(
                R.id.action_mainFragment_to_appListFragment,
                bundleOf(
                    Constants.Key.FLAG to flag,
                    Constants.Key.RENAME to rename
                )
            )
        } catch (e: Exception) {
            findNavController().navigate(
                R.id.appListFragment,
                bundleOf(
                    Constants.Key.FLAG to flag,
                    Constants.Key.RENAME to rename
                )
            )
            e.printStackTrace()
        }
    }

    private fun lockPhone() {
        requireActivity().runOnUiThread {
            try {
                deviceManager.lockNow()
            } catch (e: SecurityException) {
                requireContext().showToast(getString(R.string.please_turn_on_double_tap_to_unlock), Toast.LENGTH_LONG)
                findNavController().navigate(R.id.action_mainFragment_to_settingsFragment)
            } catch (e: Exception) {
                requireContext().showToast(getString(R.string.launcher_failed_to_lock_device), Toast.LENGTH_LONG)
                prefs.lockModeOn = false
            }
        }
    }

    private fun showStatusBar() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            requireActivity().window.insetsController?.show(WindowInsets.Type.statusBars())
        else
            @Suppress("DEPRECATION", "InlinedApi")
            requireActivity().window.decorView.apply {
                systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            }
    }

    private fun hideStatusBar() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            requireActivity().window.insetsController?.hide(WindowInsets.Type.statusBars())
        else {
            @Suppress("DEPRECATION")
            requireActivity().window.decorView.apply {
                systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE or View.SYSTEM_UI_FLAG_FULLSCREEN
            }
        }
    }

    // ---- Gestures ----

    private fun swipeUp() = openDrawer()

    private fun swipeDown() = expandNotificationDrawer(requireContext())

    private fun getSwipeGestureListener(context: Context): View.OnTouchListener {
        return object : OnSwipeTouchListener(context) {
            override fun onSwipeLeft() {
                super.onSwipeLeft()
                openSwipeLeftApp()
            }

            override fun onSwipeRight() {
                super.onSwipeRight()
                openSwipeRightApp()
            }

            override fun onSwipeUp() {
                super.onSwipeUp()
                swipeUp()
            }

            override fun onSwipeDown() {
                super.onSwipeDown()
                swipeDown()
            }

            // Long-press on an empty part of home opens edit mode
            override fun onLongClick() {
                super.onLongClick()
                if (!viewModel.homeEditing) setEditing(true)
            }

            override fun onDoubleClick() {
                super.onDoubleClick()
                if (!prefs.lockModeOn) return
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
                    binding.lock.performClick()
                else
                    lockPhone()
            }

            override fun onClick() {
                super.onClick()
                if (viewModel.homeEditing) {
                    if (selected >= 0) {
                        selected = -1
                        renderEditMode()
                        renderGrid()
                    }
                } else viewModel.checkForMessages.call()
            }
        }
    }

    private fun cellTouchListener(view: View, onTap: () -> Unit, onHold: () -> Unit): View.OnTouchListener {
        return object : ViewSwipeTouchListener(requireContext(), view) {
            override fun onSwipeLeft() {
                super.onSwipeLeft()
                openSwipeLeftApp()
            }

            override fun onSwipeRight() {
                super.onSwipeRight()
                openSwipeRightApp()
            }

            override fun onSwipeUp() {
                super.onSwipeUp()
                swipeUp()
            }

            override fun onSwipeDown() {
                super.onSwipeDown()
                swipeDown()
            }

            override fun onLongClick(view: View) {
                super.onLongClick(view)
                onHold()
            }

            override fun onClick(view: View) {
                super.onClick(view)
                onTap()
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        loadJob?.cancel()
        player?.stop()
        player = null
        cellViews.clear()
        rowViews.clear()
        addCellView = null
        promptsFor = null
        renderedEditing = null
        _binding = null
    }
}
