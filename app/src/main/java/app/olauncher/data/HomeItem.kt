package app.olauncher.data

import org.json.JSONArray
import org.json.JSONObject

/** One app or pinned shortcut on the home grid. [user] is the UserHandle's toString(), as Olauncher stores it. */
data class HomeItem(
    val label: String,
    val pkg: String,
    val activity: String?,
    val user: String,
    val isShortcut: Boolean = false,
    val shortcutId: String = "",
) {
    /** Same app/shortcut for the same user, whatever its label. */
    val key: String get() = "$pkg|${activity.orEmpty()}|$user|$shortcutId"

    companion object {
        fun from(app: AppModel): HomeItem? = when (app) {
            is AppModel.App -> HomeItem(app.appLabel, app.appPackage, app.activityClassName, app.user.toString())
            is AppModel.PinnedShortcut -> HomeItem(
                app.appLabel, app.appPackage, null, app.user.toString(), true, app.shortcutId
            )
            is AppModel.PrivateSpaceHeader -> null
        }

        fun encode(items: List<HomeItem>): String = JSONArray().apply {
            items.forEach {
                put(JSONObject().apply {
                    put("label", it.label)
                    put("pkg", it.pkg)
                    put("activity", it.activity.orEmpty())
                    put("user", it.user)
                    put("shortcut", it.isShortcut)
                    put("shortcutId", it.shortcutId)
                })
            }
        }.toString()

        fun decode(json: String): MutableList<HomeItem> = try {
            val array = JSONArray(json)
            MutableList(array.length()) { i ->
                val o = array.getJSONObject(i)
                HomeItem(
                    label = o.optString("label"),
                    pkg = o.optString("pkg"),
                    activity = o.optString("activity").ifEmpty { null },
                    user = o.optString("user"),
                    isShortcut = o.optBoolean("shortcut"),
                    shortcutId = o.optString("shortcutId"),
                )
            }.filter { it.pkg.isNotEmpty() }.toMutableList()
        } catch (e: Exception) {
            e.printStackTrace()
            mutableListOf()
        }
    }
}
