package app.olauncher.helper

import android.os.Trace
import android.util.Log
import app.olauncher.BuildConfig

/**
 * Times [block] in debug builds: a systrace section plus a log line under the "OlPerf" tag
 * (adb logcat -s OlPerf). Release builds just run the block.
 */
inline fun <T> perf(name: String, block: () -> T): T {
    if (!BuildConfig.DEBUG) return block()
    Trace.beginSection(name)
    val start = System.nanoTime()
    try {
        return block()
    } finally {
        Trace.endSection()
        Log.d("OlPerf", "$name ${(System.nanoTime() - start) / 1000} µs")
    }
}
