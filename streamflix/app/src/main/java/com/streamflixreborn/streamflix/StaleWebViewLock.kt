package com.streamflixreborn.streamflix

import android.content.Context
import android.os.Process
import android.util.Log
import java.io.File

/**
 * When Android's system server restarts (seen on Waydroid), an old TvSama process can survive it
 * while still holding WebView's data-directory lock. Every new launch then died at once with
 * "Using WebView from more than one process at once" until that orphan went away. Chromium writes
 * the owner's "pid,process" in the lock file: if that owner is an older TvSama process, it is
 * stopped before WebView starts. Only a process of this very app (same user id) can be stopped.
 */
internal object StaleWebViewLock {
    /** The pid written by Chromium in `app_webview/webview_data.lock`, if any. */
    fun ownerPid(contents: String): Int? = contents.trim().substringBefore(',').trim().toIntOrNull()?.takeIf { it > 0 }

    /** True when [owner] is another live process running this app's main process. */
    fun isStale(owner: Int?, myPid: Int, ownerCommandLine: String?, packageName: String): Boolean =
        owner != null && owner != myPid && ownerCommandLine?.trim('\u0000', ' ', '\n') == packageName

    fun release(context: Context) {
        try {
            val lock = File(context.applicationInfo.dataDir, "app_webview/webview_data.lock")
            if (!lock.isFile || lock.length() > 256) return
            val owner = ownerPid(lock.readText())
            val commandLine = owner?.let { runCatching { File("/proc/$it/cmdline").readText() }.getOrNull() }
            if (!isStale(owner, Process.myPid(), commandLine, context.packageName)) return
            Log.w("TvSama", "Ancien processus TvSama $owner encore actif : arrêt avant WebView")
            Process.killProcess(owner!!)
            // Give the kernel a moment to free the lock (only in this rare case).
            repeat(20) { if (!File("/proc/$owner").exists()) return; Thread.sleep(25) }
        } catch (_: Exception) {
            // Never block the launch for this.
        }
    }
}
