package app.olauncher.helper

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.os.Build

/**
 * Sends another app's PendingIntent (a notification's or a media session's) from the launcher.
 * From Android 14 the sender must opt in to lend its right to start activities, or the
 * system may block the launch. Returns false if the intent was cancelled.
 */
fun Context.sendFromLauncher(intent: PendingIntent): Boolean {
    val options = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        ActivityOptions.makeBasic().apply {
            @Suppress("DEPRECATION")
            setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        }.toBundle()
    } else null
    return try {
        intent.send(this, 0, null, null, null, null, options)
        true
    } catch (_: PendingIntent.CanceledException) {
        false
    }
}
