package app.olauncher.ui

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.bundleOf
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.fragment.findNavController
import app.olauncher.BuildConfig
import app.olauncher.MainViewModel
import app.olauncher.R
import app.olauncher.data.Constants
import app.olauncher.data.PixelTheme
import app.olauncher.helper.LockArtWallpaper
import app.olauncher.helper.PixelIcons
import app.olauncher.helper.SystemColors
import androidx.core.view.isVisible
import app.olauncher.data.Prefs
import app.olauncher.databinding.DialogNotWorkingBinding
import app.olauncher.databinding.FragmentSettingsBinding
import app.olauncher.helper.appUsagePermissionGranted
import app.olauncher.helper.createDialog
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.hideStatusBar
import app.olauncher.helper.isAccessServiceEnabled
import app.olauncher.helper.isDarkThemeOn
import app.olauncher.helper.isEinkDisplay
import app.olauncher.helper.isOlauncherDefault
import app.olauncher.helper.isTablet
import app.olauncher.helper.openAppInfo
import app.olauncher.helper.openUrl
import app.olauncher.helper.rateApp
import app.olauncher.helper.setPlainWallpaper
import app.olauncher.helper.shareApp
import app.olauncher.helper.OlDialog
import app.olauncher.helper.showPopupMenu
import app.olauncher.helper.showStatusBar
import app.olauncher.helper.showToast
import app.olauncher.listener.DeviceAdmin

class SettingsFragment : BaseFragment(), View.OnClickListener, View.OnLongClickListener {

    private lateinit var prefs: Prefs
    private lateinit var viewModel: MainViewModel
    private lateinit var deviceManager: DevicePolicyManager
    private lateinit var componentName: ComponentName

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!
    private val showPentastic = System.currentTimeMillis() % 2 == 0L
    private var dialog: OlDialog? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        prefs = Prefs(requireContext())
        viewModel = activity?.run {
            ViewModelProvider(this)[MainViewModel::class.java]
        } ?: throw Exception("Invalid Activity")
        // With a tint, Settings sits on the same flat ground as home; the shade is for photo wallpapers
        if (PixelTheme.tint(prefs.tint) != null) binding.root.background = null
        viewModel.isOlauncherDefault()

        deviceManager = requireContext().getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        componentName = ComponentName(requireContext(), DeviceAdmin::class.java)
        checkAdminPermission()

        populateKeyboardText()
        populateLockSettings()
        // Home button for recents feature disabled
        // populateHomeButtonRecents()
        populateAppThemeText()
        populatePixelLook()
        buildSwatchesAndPreviews()
        populateBoldFont()
        populateSwipeApps()
        initClickListeners()
        initObservers()
    }

    override fun onClick(view: View) {
        when (view.id) {
            R.id.hiddenApps -> showHiddenApps()
            R.id.setLauncher -> viewModel.resetLauncherLiveData.call()
            R.id.toggleLock -> toggleLockMode()
            // Home button for recents feature disabled
            // R.id.homeButtonRecents -> toggleHomeButtonRecents()
            R.id.autoShowKeyboard -> toggleKeyboardText()
            R.id.musicPlayer -> toggleMusicPlayer()
            R.id.callsAndMessages -> toggleCallsAndMessages()
            R.id.weatherToggle -> toggleWeather()
            R.id.homeArtToggle -> toggleHomeArt()
            R.id.lockAnimToggle -> toggleLockAnimation()
            R.id.calendarToggle -> { prefs.showCalendar = !prefs.showCalendar; populateWidgetToggles() }
            R.id.checklistToggle -> { prefs.showChecklist = !prefs.showChecklist; populateWidgetToggles() }
            R.id.boldFont -> toggleBoldFont()

            R.id.swipeLeftApp -> showAppListIfEnabled(Constants.FLAG_SET_SWIPE_LEFT_APP)
            R.id.swipeRightApp -> showAppListIfEnabled(Constants.FLAG_SET_SWIPE_RIGHT_APP)



        }
    }

    override fun onLongClick(view: View): Boolean {
        when (view.id) {

            R.id.swipeLeftApp -> toggleSwipeLeft()
            R.id.swipeRightApp -> toggleSwipeRight()
            R.id.toggleLock -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                // Turning the service off needs no disclosure, turning it on does
                if (isAccessServiceEnabled(requireContext()))
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                else
                    showAccessibilityDialog()
            }
        }
        return true
    }

    private fun initClickListeners() {
        binding.hiddenApps.setOnClickListener(this)
        binding.setLauncher.setOnClickListener(this)
        binding.autoShowKeyboard.setOnClickListener(this)
        binding.toggleLock.setOnClickListener(this)
        // Home button for recents feature disabled
        // binding.homeButtonRecents.setOnClickListener(this)
        binding.swipeLeftApp.setOnClickListener(this)
        binding.swipeRightApp.setOnClickListener(this)
        binding.musicPlayer.setOnClickListener(this)
        binding.callsAndMessages.setOnClickListener(this)
        binding.weatherToggle.setOnClickListener(this)
        binding.homeArtToggle.setOnClickListener(this)
        binding.lockAnimToggle.setOnClickListener(this)
        binding.calendarToggle.setOnClickListener(this)
        binding.checklistToggle.setOnClickListener(this)
        binding.boldFont.setOnClickListener(this)


        binding.swipeLeftApp.setOnLongClickListener(this)
        binding.swipeRightApp.setOnLongClickListener(this)
        binding.toggleLock.setOnLongClickListener(this)
    }

    private fun initObservers() {
        if (prefs.firstSettingsOpen) {
            prefs.firstSettingsOpen = false
        }
        viewModel.isOlauncherDefault.observe(viewLifecycleOwner) {
            if (it) {
                binding.setLauncher.text = getString(R.string.change_default_launcher)
                prefs.toShowHintCounter += 1
            }
        }
        viewModel.updateSwipeApps.observe(viewLifecycleOwner) {
            populateSwipeApps()
        }
    }

    // Popup menus





    // Dialogs

    private fun showDialog(newDialog: OlDialog) {
        dialog?.dismiss()
        dialog = newDialog
        newDialog.showRespectingStatusBar()
    }


    // Play policy: prominent disclosure and an explicit Accept before sending the user to
    // accessibility settings. Not now, the close icon, back or tapping outside never count as consent.
    private fun showAccessibilityDialog() {
        showDialog(
            requireContext().createDialog(
                title = R.string.accessibility_permission,
                action = R.string.accept,
                message = R.string.accessibility_disclosure,
                neutral = R.string.not_now,
                onAction = { openAccessibilityService() },
            ) { container ->
                DialogNotWorkingBinding.inflate(layoutInflater, container, false).root.apply {
                    setOnClickListener { requireContext().openUrl(Constants.URL_DOUBLE_TAP) }
                }
            }
        )
    }

    private fun toggleSwipeLeft() {
        prefs.swipeLeftEnabled = !prefs.swipeLeftEnabled
        if (prefs.swipeLeftEnabled) {
            binding.swipeLeftApp.setTextColor(requireContext().getColorFromAttr(R.attr.primaryColor))
            requireContext().showToast(getString(R.string.swipe_left_app_enabled))
        } else {
            binding.swipeLeftApp.setTextColor(requireContext().getColorFromAttr(R.attr.primaryColorTrans50))
            requireContext().showToast(getString(R.string.swipe_left_app_disabled))
        }
    }

    private fun toggleSwipeRight() {
        prefs.swipeRightEnabled = !prefs.swipeRightEnabled
        if (prefs.swipeRightEnabled) {
            binding.swipeRightApp.setTextColor(requireContext().getColorFromAttr(R.attr.primaryColor))
            requireContext().showToast(getString(R.string.swipe_right_app_enabled))
        } else {
            binding.swipeRightApp.setTextColor(requireContext().getColorFromAttr(R.attr.primaryColorTrans50))
            requireContext().showToast(getString(R.string.swipe_right_app_disabled))
        }
    }

    private fun populateWidgetToggles() {
        binding.calendarToggle.text = getString(if (prefs.showCalendar) R.string.on else R.string.off)
        binding.checklistToggle.text = getString(if (prefs.showChecklist) R.string.on else R.string.off)
    }

    /** On: the system picker sets the live wallpaper (the user taps Set). Off: the still pictures go back. */
    private fun toggleLockAnimation() {
        if (LockArtWallpaper.isActive(requireContext())) {
            viewModel.applyTintWallpapers(replaceLive = true)
            binding.lockAnimToggle.text = getString(R.string.off)
        } else try {
            startActivity(LockArtWallpaper.pickerIntent(requireContext()))
        } catch (e: Exception) {
            requireContext().showToast(getString(R.string.lock_art_wallpaper_missing))
        }
    }

    private fun toggleHomeArt() {
        prefs.homeArt = !prefs.homeArt
        binding.homeArtToggle.text = getString(if (prefs.homeArt) R.string.on else R.string.off)
    }

    private fun toggleWeather() {
        prefs.showWeather = !prefs.showWeather
        binding.weatherToggle.text = getString(if (prefs.showWeather) R.string.on else R.string.off)
    }

    private fun toggleCallsAndMessages() {
        prefs.showNotices = !prefs.showNotices
        binding.callsAndMessages.text = getString(if (prefs.showNotices) R.string.on else R.string.off)
    }

    private fun toggleMusicPlayer() {
        prefs.showPlayer = !prefs.showPlayer
        binding.musicPlayer.text = getString(if (prefs.showPlayer) R.string.on else R.string.off)
    }





    private fun showHiddenApps() {
        if (prefs.hiddenApps.isEmpty()) {
            requireContext().showToast(getString(R.string.no_hidden_apps))
            return
        }
        viewModel.getHiddenApps()
        findNavController().navigate(
            R.id.action_settingsFragment_to_appListFragment,
            bundleOf(Constants.Key.FLAG to Constants.FLAG_HIDDEN_APPS)
        )
    }

    private fun checkAdminPermission() {
        val isAdmin: Boolean = deviceManager.isAdminActive(componentName)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P)
            prefs.lockModeOn = isAdmin
    }

    private fun openAccessibilityService() {
        // prefs.lockModeOn = true
        populateLockSettings()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun toggleLockMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            if (!prefs.lockModeOn && !isAccessServiceEnabled(requireContext())) {
                showAccessibilityDialog()
                return
            }
            prefs.lockModeOn = !prefs.lockModeOn
        } else {
            val isAdmin: Boolean = deviceManager.isAdminActive(componentName)
            if (isAdmin) {
                removeActiveAdmin("Admin permission removed.")
                prefs.lockModeOn = false
            } else {
                val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                intent.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, componentName)
                intent.putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    getString(R.string.admin_permission_message)
                )
                requireActivity().startActivityForResult(intent, Constants.REQUEST_CODE_ENABLE_ADMIN)
            }
        }
        populateLockSettings()
    }

    private fun removeActiveAdmin(toastMessage: String? = null) {
        try {
            deviceManager.removeActiveAdmin(componentName) // for backward compatibility
            requireContext().showToast(toastMessage)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }



    private fun showWallpaperToasts() {
        if (isOlauncherDefault(requireContext()))
            requireContext().showToast(getString(R.string.your_wallpaper_will_update_shortly))
        else
            requireContext().showToast(getString(R.string.olauncher_is_not_default_launcher), Toast.LENGTH_LONG)
    }


    private fun formatScale(scale: Float): String = String.format("%.1f", scale)



    private fun toggleKeyboardText() {
        if (prefs.autoShowKeyboard && prefs.keyboardMessageShown.not()) {
            viewModel.showDialog.postValue(Constants.Dialog.KEYBOARD)
            prefs.keyboardMessageShown = true
        } else {
            prefs.autoShowKeyboard = !prefs.autoShowKeyboard
            populateKeyboardText()
        }
    }

    private fun updateTheme(appTheme: Int) {
        if (AppCompatDelegate.getDefaultNightMode() == appTheme) return
        if (prefs.dailyWallpaper) applyTheme(appTheme)
        else showThemeWallpaperDialog(appTheme)
    }

    private fun applyTheme(appTheme: Int) {
        prefs.appTheme = appTheme
        populateAppThemeText(appTheme)
        setAppTheme(appTheme)
    }

    // Daily wallpaper off: keep the user's own wallpaper, or switch to a plain one matching the theme.
    // Closing the dialog (X or back) cancels the theme change.
    private fun showThemeWallpaperDialog(appTheme: Int) {
        val dark = when (appTheme) {
            AppCompatDelegate.MODE_NIGHT_YES -> true
            AppCompatDelegate.MODE_NIGHT_NO -> false
            else -> Resources.getSystem().configuration.uiMode and
                    Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        }
        val color = if (dark) android.R.color.black else android.R.color.white
        showDialog(
            requireContext().createDialog(
                title = R.string.wallpaper,
                action = if (dark) R.string.black else R.string.white,
                message = R.string.theme_wallpaper_message,
                neutral = R.string.keep_current,
                onNeutral = { applyTheme(appTheme) },
                onAction = {
                    setPlainWallpaper(requireContext(), color)
                    applyTheme(appTheme)
                },
            )
        )
    }

    private fun setAppTheme(theme: Int) {
        if (AppCompatDelegate.getDefaultNightMode() == theme) return
        if (prefs.dailyWallpaper) {
            setPlainWallpaper(theme)
            viewModel.setWallpaperWorker()
        }
        requireActivity().recreate()
    }

    private fun setPlainWallpaper(appTheme: Int) {
        when (appTheme) {
            AppCompatDelegate.MODE_NIGHT_YES -> setPlainWallpaper(requireContext(), android.R.color.black)
            AppCompatDelegate.MODE_NIGHT_NO -> setPlainWallpaper(requireContext(), android.R.color.white)
            else -> {
                if (requireContext().isDarkThemeOn())
                    setPlainWallpaper(requireContext(), android.R.color.black)
                else setPlainWallpaper(requireContext(), android.R.color.white)
            }
        }
    }

    // Pixel look: tint, typeface, lock-screen art


    private fun applyTint(id: String) {
        if (id == prefs.tint) return
        prefs.tint = id
        if (id == PixelTheme.TINT_NONE) {
            // Back to Olauncher's look: a plain black or white wallpaper to match
            setPlainWallpaper(prefs.appTheme)
        } else viewModel.applyTintWallpapers()
        if (prefs.systemColors) {
            val tint = PixelTheme.tint(id)
            if (tint != null) SystemColors.apply(requireContext(), prefs, tint)
            else SystemColors.restore(requireContext(), prefs)
        }
        requireActivity().recreate()
    }

    private var lockPreview: ThemePreview? = null

    /** Tint swatches in rows of 4, then side-by-side lock and home previews. */
    private fun buildSwatchesAndPreviews() {
        val context = requireContext()
        val gap = (8 * resources.displayMetrics.density).toInt()
        PixelTheme.tints.chunked(4).forEachIndexed { r, rowTints ->
            val row = android.widget.LinearLayout(context).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                if (r > 0) setPadding(0, gap, 0, 0)
            }
            rowTints.forEachIndexed { c, tint ->
                val swatch = TintSwatch(context, tint).apply {
                    isSelected = tint.id == prefs.tint
                    setOnClickListener { applyTint(tint.id) }
                }
                row.addView(swatch, android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (c > 0) marginStart = gap
                })
            }
            binding.tintSwatches.addView(row)
        }
        val previews = binding.themePreviews
        lockPreview = ThemePreview(context, lock = true)
        previews.addView(lockPreview, android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        previews.addView(ThemePreview(context, lock = false), android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = gap * 2
        })
    }



    private fun iconDetailLabel(n: Int) =
        if (n == 8) getString(R.string.icon_detail_chunky) else getString(R.string.icon_detail_pixels, n)


    // ---- Selects: the options laid out as buttons, the current one filled ----

    private fun buildSelects() {
        val typefaces = PixelTheme.typefaces.map { it.id to it.label } + (PixelTheme.TYPEFACE_SYSTEM to getString(R.string.system_font))
        select(binding.typefaceSelect, typefaces, prefs.typeface, columns = 3, contextFor = { id ->
            // Each typeface button is drawn in its own typeface
            PixelTheme.typeface(id)?.let { android.view.ContextThemeWrapper(requireContext(), it.style) }
        }) { id ->
            prefs.typeface = id
            requireActivity().recreate()
        }

        select(binding.iconDetailSelect, PixelIcons.DETAILS.map { it.toString() to iconDetailLabel(it) },
            prefs.iconDetail.toString(), columns = PixelIcons.DETAILS.size) { id ->
            prefs.iconDetail = id.toInt()
            buildSelects()
        }

        select(binding.lockArtSelect, PixelTheme.arts.map { it.id to it.label }, prefs.lockArt, columns = 4) { id ->
            prefs.lockArt = id
            viewModel.applyTintWallpapers()
            lockPreview?.art = id
            buildSelects()
        }

        val sizes = listOf(0.8f, 0.9f, 1.0f, 1.1f, 1.2f, 1.3f)
        val currentSize = sizes.minBy { kotlin.math.abs(it - prefs.textSizeScale) }
        select(binding.textSizeSelect, sizes.map { formatScale(it) to formatScale(it) }, formatScale(currentSize), columns = 3) { id ->
            prefs.textSizeScale = id.toFloat()
            requireActivity().recreate()
        }

        select(binding.gridRowsSelect, (2..5).map { it.toString() to it.toString() }, prefs.gridRows.toString(), columns = 4) { id ->
            prefs.gridRows = id.toInt()
            viewModel.refreshHome(true)
            buildSelects()
        }

        buildPhoneColors()
    }

    /** Phone colours: keep the phone's own Material You colours, or set them from the tint. */
    private fun buildPhoneColors() {
        val tint = PixelTheme.tint(prefs.tint)
        val shown = SystemColors.isSupported() && tint != null
        binding.phoneColorsLayout.isVisible = shown
        binding.phoneColorsSelect.isVisible = shown
        val needsGrant = shown && prefs.systemColors && !SystemColors.canWrite(requireContext())
        binding.phoneColorsHint.isVisible = needsGrant
        if (!shown) return
        if (needsGrant) {
            val command = SystemColors.grantCommand(requireContext())
            binding.phoneColorsHint.text = getString(R.string.phone_colors_needs_grant, command)
            binding.phoneColorsHint.setOnClickListener {
                val clipboard = requireContext().getSystemService(android.content.ClipboardManager::class.java)
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("adb", command))
                requireContext().showToast(getString(R.string.phone_colors_copied))
            }
        } else if (prefs.systemColors && prefs.systemColorsBackup == null && tint != null) {
            // Turned on before the grant: apply now that it is there
            SystemColors.apply(requireContext(), prefs, tint)
        }
        val options = listOf("keep" to getString(R.string.phone_colors_keep), "match" to getString(R.string.phone_colors_match))
        select(binding.phoneColorsSelect, options, if (prefs.systemColors) "match" else "keep", columns = 2) { id ->
            prefs.systemColors = id == "match"
            if (prefs.systemColors) PixelTheme.tint(prefs.tint)?.let { SystemColors.apply(requireContext(), prefs, it) }
            else SystemColors.restore(requireContext(), prefs)
            buildPhoneColors()
        }
    }

    /** Lays [options] (id to label) out in rows of [columns] equal buttons; the selected one is filled with ink. */
    private fun select(
        container: android.widget.LinearLayout,
        options: List<Pair<String, String>>,
        selected: String,
        columns: Int,
        contextFor: (String) -> Context? = { null },
        onPick: (String) -> Unit,
    ) {
        val context = requireContext()
        val gap = (8 * resources.displayMetrics.density).toInt()
        val height = (44 * resources.displayMetrics.density).toInt()
        container.removeAllViews()
        options.chunked(columns).forEachIndexed { r, chunk ->
            val row = android.widget.LinearLayout(context).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                setPadding(0, gap, 0, 0)
            }
            for (c in 0 until columns) {
                val params = android.widget.LinearLayout.LayoutParams(0, height, 1f).apply { if (c > 0) marginStart = gap }
                val option = chunk.getOrNull(c)
                if (option == null) {
                    row.addView(android.widget.Space(context), params)
                    continue
                }
                val (id, label) = option
                val on = id == selected
                val button = android.widget.TextView(contextFor(id) ?: context, null, 0, R.style.TextSmall).apply {
                    text = label
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    isSelected = on
                    setBackgroundResource(if (on) R.drawable.bg_pixel_box_filled else R.drawable.bg_pixel_button)
                    if (on) setTextColor(context.getColorFromAttr(R.attr.primaryInverseColor))
                    else setTextColor(androidx.appcompat.content.res.AppCompatResources.getColorStateList(context, R.drawable.text_colors_pixel_button))
                    setOnClickListener { if (!on) onPick(id) }
                }
                row.addView(button, params)
            }
            container.addView(row)
        }
    }

    private fun populatePixelLook() {
        buildSelects()
        binding.musicPlayer.text = getString(if (prefs.showPlayer) R.string.on else R.string.off)
        binding.callsAndMessages.text = getString(if (prefs.showNotices) R.string.on else R.string.off)
        binding.weatherToggle.text = getString(if (prefs.showWeather) R.string.on else R.string.off)
        populateWidgetToggles()
        // Lock art is drawn on the tint's wallpaper, so it only applies while a tint is on
        binding.lockArtLayout.visibility = if (PixelTheme.tint(prefs.tint) != null) View.VISIBLE else View.GONE
        binding.lockArtSelect.visibility = binding.lockArtLayout.visibility
        binding.lockAnimLayout.visibility = binding.lockArtLayout.visibility
        binding.lockAnimHint.visibility = binding.lockArtLayout.visibility
        binding.lockAnimToggle.text = getString(if (LockArtWallpaper.isActive(requireContext())) R.string.on else R.string.off)
        binding.homeArtLayout.visibility = if (HomeArtView.ENABLED) binding.lockArtLayout.visibility else View.GONE
        binding.homeArtToggle.text = getString(if (prefs.homeArt) R.string.on else R.string.off)
        val hidden = prefs.hiddenApps.size
        binding.hiddenApps.text = if (hidden > 0) getString(R.string.hidden_apps_count, hidden) else getString(R.string.hidden_apps)
    }

    private fun populateAppThemeText(appTheme: Int = prefs.appTheme) {
        PixelTheme.tint(prefs.tint)?.let {
            binding.appThemeText.text = it.label
            return
        }
        when (appTheme) {
            AppCompatDelegate.MODE_NIGHT_YES -> binding.appThemeText.text = getString(R.string.dark)
            AppCompatDelegate.MODE_NIGHT_NO -> binding.appThemeText.text = getString(R.string.light)
            else -> binding.appThemeText.text = getString(R.string.system_default)
        }
    }


    private fun toggleBoldFont() {
        prefs.boldFont = !prefs.boldFont
        populateBoldFont()
        requireActivity().recreate()
    }

    private fun populateBoldFont() {
        binding.boldFont.text = getString(if (prefs.boldFont) R.string.on else R.string.off)
    }


    private fun populateKeyboardText() {
        if (prefs.autoShowKeyboard) binding.autoShowKeyboard.text = getString(R.string.on)
        else binding.autoShowKeyboard.text = getString(R.string.off)
    }




    // Home button for recents feature disabled
    // private fun toggleHomeButtonRecents() {
    //     if (!prefs.homeButtonShowRecents && !isAccessServiceEnabled(requireContext())) {
    //         showAccessibilityDialog()
    //         return
    //     }
    //     prefs.homeButtonShowRecents = !prefs.homeButtonShowRecents
    //     populateHomeButtonRecents()
    // }

    // private fun populateHomeButtonRecents() {
    //     binding.homeButtonRecents.text = getString(
    //         if (prefs.homeButtonShowRecents && isAccessServiceEnabled(requireContext())) R.string.on
    //         else R.string.off
    //     )
    // }

    private fun populateLockSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            binding.toggleLock.text = getString(
                if (prefs.lockModeOn && isAccessServiceEnabled(requireContext())) R.string.on
                else R.string.off
            )
        } else {
            binding.toggleLock.text = getString(
                if (prefs.lockModeOn) R.string.on
                else R.string.off
            )
        }
    }

    private fun populateSwipeApps() {
        binding.swipeLeftApp.text = prefs.appNameSwipeLeft
        binding.swipeRightApp.text = prefs.appNameSwipeRight
        if (!prefs.swipeLeftEnabled)
            binding.swipeLeftApp.setTextColor(requireContext().getColorFromAttr(R.attr.primaryColorTrans50))
        if (!prefs.swipeRightEnabled)
            binding.swipeRightApp.setTextColor(requireContext().getColorFromAttr(R.attr.primaryColorTrans50))
    }

//    private fun populateDigitalWellbeing() {
//        binding.digitalWellbeing.isVisible = requireContext().isPackageInstalled(Constants.DIGITAL_WELLBEING_PACKAGE_NAME).not()
//                && requireContext().isPackageInstalled(Constants.DIGITAL_WELLBEING_SAMSUNG_PACKAGE_NAME).not()
//                && prefs.hideDigitalWellbeing.not()
//    }

    private fun showAppListIfEnabled(flag: Int) {
        if ((flag == Constants.FLAG_SET_SWIPE_LEFT_APP) and !prefs.swipeLeftEnabled) {
            requireContext().showToast(getString(R.string.long_press_to_enable))
            return
        }
        if ((flag == Constants.FLAG_SET_SWIPE_RIGHT_APP) and !prefs.swipeRightEnabled) {
            requireContext().showToast(getString(R.string.long_press_to_enable))
            return
        }
        viewModel.getAppList(true)
        findNavController().navigate(
            R.id.action_settingsFragment_to_appListFragment,
            bundleOf(Constants.Key.FLAG to flag)
        )
    }



    override fun onDestroyView() {
        dialog?.dismiss()
        dialog = null
        super.onDestroyView()
        _binding = null
    }

    override fun onDestroy() {
        viewModel.checkForMessages.call()
        super.onDestroy()
    }
}
