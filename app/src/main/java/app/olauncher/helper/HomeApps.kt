package app.olauncher.helper

import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Process
import android.provider.AlarmClock
import android.provider.MediaStore
import app.olauncher.data.HomeItem
import app.olauncher.data.Prefs

/** The ordered list of apps on the home grid: 4 columns, [Prefs.gridRows] rows, never scrolls. */
object HomeApps {
    const val COLUMNS = 4

    fun max(prefs: Prefs) = COLUMNS * prefs.gridRows

    /** Stored list; on first use migrates Olauncher's 8 slots, or seeds the device's default apps. */
    fun load(context: Context, prefs: Prefs): MutableList<HomeItem> {
        prefs.homeItemsJson?.let { return HomeItem.decode(it) }
        val items = legacyItems(prefs).ifEmpty { defaultItems(context) }
        save(prefs, items)
        return items
    }

    fun save(prefs: Prefs, items: List<HomeItem>) {
        prefs.homeItemsJson = HomeItem.encode(items)
    }

    /** Whether the app or pinned shortcut can still be opened. */
    fun isAvailable(context: Context, item: HomeItem): Boolean {
        if (!item.isShortcut) return isPackageInstalled(context, item.pkg, item.user)
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        return try {
            val query = LauncherApps.ShortcutQuery().apply {
                setPackage(item.pkg)
                setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
            }
            launcherApps.getShortcuts(query, getUserHandleFromString(context, item.user))
                ?.any { it.id == item.shortcutId } == true
        } catch (e: Exception) {
            false
        }
    }

    /** Full-colour launcher icon. Step 4 turns these into pixel icons. Call off the main thread. */
    fun loadIcon(context: Context, item: HomeItem): Drawable? {
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        val user = getUserHandleFromString(context, item.user)
        return try {
            if (item.isShortcut) {
                val query = LauncherApps.ShortcutQuery().apply {
                    setPackage(item.pkg)
                    setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
                }
                val shortcut = launcherApps.getShortcuts(query, user)?.find { it.id == item.shortcutId }
                shortcut?.let { launcherApps.getShortcutIconDrawable(it, context.resources.displayMetrics.densityDpi) }
                    ?: context.packageManager.getApplicationIcon(item.pkg)
            } else {
                val activities = launcherApps.getActivityList(item.pkg, user)
                val activity = activities.find { it.componentName.className == item.activity } ?: activities.firstOrNull()
                activity?.getBadgedIcon(0)
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun legacyItems(prefs: Prefs): MutableList<HomeItem> {
        val items = mutableListOf<HomeItem>()
        for (slot in 1..prefs.homeAppsNum.coerceIn(0, 8)) {
            val pkg = prefs.getAppPackage(slot)
            val name = prefs.getAppName(slot)
            if (pkg.isEmpty() || name.isEmpty()) continue
            items += HomeItem(
                label = name,
                pkg = pkg,
                activity = prefs.getAppActivityClassName(slot).ifEmpty { null },
                user = prefs.getAppUser(slot),
                isShortcut = prefs.getIsShortcut(slot),
                shortcutId = prefs.getShortcutId(slot),
            )
        }
        return items.distinctBy { it.key }.toMutableList()
    }

    /** Phone, Messages, Camera, Maps, Mail, Browser, Calendar, Clock: whichever the device has a default for. */
    private fun defaultItems(context: Context): MutableList<HomeItem> {
        val intents = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING),
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MAPS),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_EMAIL),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR),
            Intent(AlarmClock.ACTION_SHOW_ALARMS),
        )
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        val user = Process.myUserHandle()
        val items = mutableListOf<HomeItem>()
        for (intent in intents) {
            try {
                val pkg = context.packageManager
                    .resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
                    ?.activityInfo?.packageName ?: continue
                if (pkg == "android" || pkg == context.packageName) continue // chooser, or us
                val activity = launcherApps.getActivityList(pkg, user).firstOrNull() ?: continue
                items += HomeItem(
                    label = activity.label.toString(),
                    pkg = pkg,
                    activity = activity.componentName.className,
                    user = user.toString(),
                )
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        return items.distinctBy { it.pkg }.toMutableList()
    }
}
