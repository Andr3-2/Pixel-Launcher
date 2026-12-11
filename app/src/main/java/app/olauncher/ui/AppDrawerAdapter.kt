package app.olauncher.ui

import android.content.Context
import android.content.pm.LauncherApps
import android.os.UserHandle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Filter
import android.widget.Filterable
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import app.olauncher.R
import app.olauncher.data.AppModel
import app.olauncher.data.Constants
import app.olauncher.databinding.AdapterAppDrawerBinding
import app.olauncher.databinding.AdapterAppDrawerMenuBinding
import app.olauncher.databinding.AdapterAppDrawerRenameBinding
import app.olauncher.databinding.AdapterPrivateSpaceHeaderBinding
import app.olauncher.helper.appLabelMatches
import app.olauncher.helper.hideKeyboard
import app.olauncher.helper.isSystemApp
import app.olauncher.helper.showKeyboard
import app.olauncher.helper.PixelIcons
import app.olauncher.data.HomeItem
import app.olauncher.data.Prefs
import android.graphics.drawable.BitmapDrawable
import java.util.concurrent.Executors

class AppDrawerAdapter(
    private var flag: Int,
    private val appLabelGravity: Int,
    private val appClickListener: (AppModel) -> Unit,
    private val appInfoListener: (AppModel) -> Unit,
    private val appDeleteListener: (AppModel) -> Unit,
    private val appHideListener: (AppModel, Int) -> Unit,
    private val appRenameListener: (AppModel, String) -> Unit,
    private val privateSpaceToggleListener: () -> Unit = {},
    private val privateSpaceSettingsListener: () -> Unit = {},
) : ListAdapter<AppModel, RecyclerView.ViewHolder>(DIFF_CALLBACK), Filterable {

    companion object {
        const val VIEW_TYPE_APP = 0
        const val VIEW_TYPE_PRIVATE_HEADER = 1

        val DIFF_CALLBACK = object : DiffUtil.ItemCallback<AppModel>() {
            override fun areItemsTheSame(oldItem: AppModel, newItem: AppModel): Boolean = when {
                oldItem is AppModel.App && newItem is AppModel.App ->
                    oldItem.appPackage == newItem.appPackage && oldItem.user == newItem.user

                oldItem is AppModel.PinnedShortcut && newItem is AppModel.PinnedShortcut ->
                    oldItem.identity == newItem.identity

                oldItem is AppModel.PrivateSpaceHeader && newItem is AppModel.PrivateSpaceHeader -> true

                else -> false
            }

            override fun areContentsTheSame(oldItem: AppModel, newItem: AppModel): Boolean =
                oldItem == newItem
        }
    }

    private var autoLaunch = true
    private var isBangSearch = false
    private var autoLaunchedQuery: String? = null
    var allowAutoLaunch = true
    private val appFilter = createAppFilter()
    private val myUserHandle = android.os.Process.myUserHandle()

    var appsList: MutableList<AppModel> = mutableListOf()
    var appFilteredList: MutableList<AppModel> = mutableListOf()

    override fun getItemViewType(position: Int): Int {
        return when (appFilteredList.getOrNull(position)) {
            is AppModel.PrivateSpaceHeader -> VIEW_TYPE_PRIVATE_HEADER
            else -> VIEW_TYPE_APP
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        return when (viewType) {
            VIEW_TYPE_PRIVATE_HEADER -> PrivateSpaceHeaderViewHolder(
                AdapterPrivateSpaceHeaderBinding.inflate(
                    LayoutInflater.from(parent.context),
                    parent,
                    false
                )
            )

            else -> ViewHolder(
                                AdapterAppDrawerBinding.inflate(
                    LayoutInflater.from(parent.context),
                    parent,
                    false
                )
            )
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        try {
            if (appFilteredList.isEmpty() || position == RecyclerView.NO_POSITION) return
            val appModel = appFilteredList[holder.bindingAdapterPosition]
            when (holder) {
                is PrivateSpaceHeaderViewHolder -> {
                    holder.bind(
                        appLabelGravity,
                        privateSpaceToggleListener,
                        privateSpaceSettingsListener,
                    )
                }

                is ViewHolder -> holder.bind(
                    flag,
                    appLabelGravity,
                    myUserHandle,
                    appModel,
                    appClickListener,
                    appDeleteListener,
                    appInfoListener,
                    appHideListener,
                    appRenameListener
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override fun getFilter(): Filter = this.appFilter

    private fun createAppFilter(): Filter {
        return object : Filter() {
            override fun performFiltering(charSearch: CharSequence?): FilterResults {
                isBangSearch = charSearch?.startsWith("!") ?: false
                autoLaunch = allowAutoLaunch && (charSearch?.startsWith(" ")?.not() ?: true)

                val appFilteredList = (if (charSearch.isNullOrBlank()) appsList
                else appsList.filter { app ->
                    app !is AppModel.PrivateSpaceHeader && appLabelMatches(app.appLabel, charSearch)
                } as MutableList<AppModel>)

                val filterResults = FilterResults()
                filterResults.values = appFilteredList
                return filterResults
            }

            @Suppress("UNCHECKED_CAST")
            override fun publishResults(constraint: CharSequence?, results: FilterResults?) {
                results?.values?.let {
                    val items = it as MutableList<AppModel>
                    appFilteredList = items
                    submitList(appFilteredList) {
                        autoLaunch(constraint?.toString())
                    }
                }
            }
        }
    }

    private fun autoLaunch(query: String?) {
        // App list refreshes re-run the current query, so launch only once until it changes
        if (query == autoLaunchedQuery) return
        autoLaunchedQuery = null
        try {
            if (itemCount == 1
                && autoLaunch
                && isBangSearch.not()
                && flag == Constants.FLAG_LAUNCH_APP
                && appFilteredList.isNotEmpty()
                && appFilteredList[0] !is AppModel.PrivateSpaceHeader
                // Skip the empty bottom-padding item, left alone when the app list is empty
                && appFilteredList[0].appPackage.isNotEmpty()
            ) {
                autoLaunchedQuery = query
                appClickListener(appFilteredList[0])
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun setAppList(appsList: MutableList<AppModel>) {
        // Add empty app for bottom padding in recyclerview and assign to list
        appsList.add(
            AppModel.App(
                appLabel = "",
                key = null,
                appPackage = "",
                activityClassName = "",
                isNew = false,
                user = android.os.Process.myUserHandle()
            )
        )
        this.appsList = appsList
        this.appFilteredList = appsList
        submitList(appsList)
    }

    fun launchFirstInList() {
        val first = appFilteredList.firstOrNull { it !is AppModel.PrivateSpaceHeader && it.appPackage.isNotEmpty() }
        if (first != null) appClickListener(first)
    }

    class PrivateSpaceHeaderViewHolder(private val binding: AdapterPrivateSpaceHeaderBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(
            appLabelGravity: Int,
            toggleListener: () -> Unit,
            settingsListener: () -> Unit,
        ) = with(binding) {
            privateSpaceTitle.gravity = appLabelGravity
            privateSpaceTitle.setOnClickListener { toggleListener() }
            privateSpaceTitle.setOnLongClickListener {
                settingsListener()
                true
            }
        }
    }

    class ViewHolder(private val binding: AdapterAppDrawerBinding) :
        RecyclerView.ViewHolder(binding.root) {
        /** Shows the app's pixel icon, from the same cache as Home; rows that scrolled on ignore late results. */
        private fun loadIcon(appModel: AppModel) {
            val icon = binding.appIcon
            val item = HomeItem.from(appModel)
            icon.setImageDrawable(null)
            icon.tag = item?.key
            if (item == null) return
            val context = icon.context.applicationContext
            val detail = Prefs(context).iconDetail
            ICON_LOADER.execute {
                val bitmap = PixelIcons.get(context, item, detail) ?: return@execute
                icon.post {
                    if (icon.tag != item.key) return@post
                    // Same 28 dp box at every detail level (set in the layout); unsmoothed scaling
                    icon.setImageDrawable(BitmapDrawable(icon.resources, bitmap).apply {
                        isFilterBitmap = false
                        setAntiAlias(false)
                    })
                }
            }
        }

        companion object {
            private val ICON_LOADER = Executors.newFixedThreadPool(2)
        }

        // What the row shows now; the menu and rename listeners are set once and read these
        private var appModel: AppModel? = null
        private var flag = Constants.FLAG_LAUNCH_APP
        private var appDeleteListener: (AppModel) -> Unit = {}
        private var appInfoListener: (AppModel) -> Unit = {}
        private var appHideListener: (AppModel, Int) -> Unit = { _, _ -> }
        private var appRenameListener: (AppModel, String) -> Unit = { _, _ -> }

        // Inflated from their ViewStubs the first time a row needs them
        private var menu: AdapterAppDrawerMenuBinding? = null
        private var rename: AdapterAppDrawerRenameBinding? = null

        fun bind(
            flag: Int,
            appLabelGravity: Int,
            myUserHandle: UserHandle,
            appModel: AppModel,
            clickListener: (AppModel) -> Unit,
            appDeleteListener: (AppModel) -> Unit,
            appInfoListener: (AppModel) -> Unit,
            appHideListener: (AppModel, Int) -> Unit,
            appRenameListener: (AppModel, String) -> Unit,
        ) = with(binding) {
            this@ViewHolder.appModel = appModel
            this@ViewHolder.flag = flag
            this@ViewHolder.appDeleteListener = appDeleteListener
            this@ViewHolder.appInfoListener = appInfoListener
            this@ViewHolder.appHideListener = appHideListener
            this@ViewHolder.appRenameListener = appRenameListener

            menu?.root?.visibility = View.GONE
            rename?.root?.visibility = View.GONE
            showName(true)

            // Show indicators in title based on app type and state
            appTitle.text = buildString {
                append(appModel.appLabel)
                if (appModel.isNew) append(" ✦")
            }
            appTitle.gravity = appLabelGravity
            otherProfileIndicator.isVisible = appModel.user != myUserHandle
            loadIcon(appModel)

            appTitle.setOnClickListener { clickListener(appModel) }
            appTitle.setOnLongClickListener {
                if (appModel.appPackage.isNotEmpty()) showMenu(appModel)
                true
            }
        }

        private fun showMenu(appModel: AppModel) {
            val m = menu()
            val context = binding.root.context
            m.appDelete.alpha =
                if (appModel is AppModel.PinnedShortcut || !context.isSystemApp(appModel.appPackage, appModel.user)) 1.0f
                else 0.5f
            m.appDelete.text = context.getString(
                if (appModel is AppModel.PinnedShortcut) R.string.remove else R.string.delete
            )
            m.appHide.text = context.getString(
                if (flag == Constants.FLAG_HIDDEN_APPS) R.string.adapter_show else R.string.adapter_hide
            )
            m.appHide.alpha = if (appModel is AppModel.PinnedShortcut) 0.5f else 1.0f
            // Only allow renaming non hidden apps
            m.appRename.isVisible = flag != Constants.FLAG_HIDDEN_APPS
            showName(false)
            m.root.visibility = View.VISIBLE
        }

        /** The name, icon and profile dot; hidden together while the menu or rename field shows. */
        private fun showName(show: Boolean) {
            val visibility = if (show) View.VISIBLE else View.INVISIBLE
            binding.appTitle.visibility = visibility
            binding.appIcon.visibility = visibility
            binding.otherProfileIndicator.visibility =
                if (show && appModel?.user != android.os.Process.myUserHandle()) View.VISIBLE else View.INVISIBLE
        }

        private fun menu(): AdapterAppDrawerMenuBinding = menu ?: AdapterAppDrawerMenuBinding
            .bind(binding.appMenuStub.inflate()).also { m ->
                menu = m
                m.appRename.setOnClickListener { startRename() }
                m.appInfo.setOnClickListener { appModel?.let(appInfoListener) }
                m.appDelete.setOnClickListener { appModel?.let(appDeleteListener) }
                m.appHide.setOnClickListener { appModel?.let { appHideListener(it, bindingAdapterPosition) } }
                m.appMenuClose.setOnClickListener {
                    m.root.visibility = View.GONE
                    showName(true)
                }
            }

        private fun startRename() {
            val appModel = appModel ?: return
            if (appModel.appPackage.isEmpty()) return
            val r = rename()
            r.etAppRename.hint = getAppName(r.etAppRename.context, appModel.appPackage, appModel.user)
            r.etAppRename.setText(appModel.appLabel)
            r.etAppRename.setSelectAllOnFocus(true)
            showName(false)
            r.root.visibility = View.VISIBLE
            menu?.root?.visibility = View.GONE
            r.etAppRename.showKeyboard()
            r.etAppRename.imeOptions = EditorInfo.IME_ACTION_DONE
        }

        private fun rename(): AdapterAppDrawerRenameBinding = rename ?: AdapterAppDrawerRenameBinding
            .bind(binding.appRenameStub.inflate()).also { r ->
                rename = r
                val field = r.etAppRename
                // Added once per row (it used to be added again on every bind)
                field.addTextChangedListener(object : TextWatcher {
                    override fun afterTextChanged(s: Editable?) {
                        val app = appModel ?: return
                        field.hint = getAppName(field.context, app.appPackage, app.user)
                    }

                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        field.hint = ""
                    }
                })
                field.setOnEditorActionListener { _, actionCode, _ ->
                    if (actionCode == EditorInfo.IME_ACTION_DONE) {
                        val app = appModel
                        val renameLabel = field.text.toString().trim()
                        if (app != null && renameLabel.isNotBlank() && app.appPackage.isNotBlank()) {
                            appRenameListener(app, renameLabel)
                            r.root.visibility = View.GONE
                            showName(true)
                        }
                        true
                    } else false
                }
                r.tvSaveRename.setOnClickListener {
                    val app = appModel ?: return@setOnClickListener
                    field.hideKeyboard()
                    val renameLabel = field.text.toString().trim()
                    appRenameListener(
                        app,
                        if (renameLabel.isNotBlank() && app.appPackage.isNotBlank()) renameLabel
                        else getAppName(field.context, app.appPackage, app.user)
                    )
                    r.root.visibility = View.GONE
                    showName(true)
                }
                r.appRenameClose.setOnClickListener {
                    r.root.visibility = View.GONE
                    showName(true)
                }
            }

        private fun getAppName(context: Context, appPackage: String, user: UserHandle): String {
            val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
            return try {
                val activityList = launcherApps.getActivityList(appPackage, user)
                if (activityList.isNotEmpty()) {
                    activityList.first().label.toString()
                } else {
                    val packageManager = context.packageManager
                    packageManager.getApplicationLabel(
                        packageManager.getApplicationInfo(appPackage, 0)
                    ).toString()
                }
            } catch (_: Exception) {
                "" // As a fallback, display an empty string.
            }
        }
    }
}
