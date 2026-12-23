package com.streamflixreborn.streamflix

import android.app.Application
import android.os.Process
import android.util.Log
import com.streamflixreborn.streamflix.utils.UserPreferences

class StreamFlixApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        // Main process only, before anything starts WebView.
        // (A secondary process such as a service must never stop the main one, which holds the lock.)
        val processName = runCatching { java.io.File("/proc/self/cmdline").readText().trim('\u0000', ' ', '\n') }.getOrNull()
        if (processName == packageName) StaleWebViewLock.release(this)
        UserPreferences.setup(this)
        installUncaughtExceptionHandler()
    }

    /** Installs a global uncaught exception handler that logs diagnostic details before
     *  delegating to the system default handler, so crashes are captured even off-device. */
    private fun installUncaughtExceptionHandler() {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val writer = java.io.StringWriter()
                val printWriter = java.io.PrintWriter(writer)
                throwable.printStackTrace(printWriter)
                Log.e("TvSamaCrash", "Uncaught exception in thread ${thread.name}:\n${writer.toString()}")
            } catch (_: Exception) {
                Log.e("TvSamaCrash", "Uncaught exception (failed to log): ${throwable.message}")
            }
            defaultHandler?.uncaughtException(thread, throwable)
            // Ensure the process terminates even if the default handler does not.
            Process.killProcess(Process.myPid())
        }
    }

    companion object {
        @JvmStatic
        lateinit var instance: StreamFlixApp
            private set
    }
}
