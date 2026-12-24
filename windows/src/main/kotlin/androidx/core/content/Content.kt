package androidx.core.content

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import java.io.File

inline fun SharedPreferences.edit(commit: Boolean = false, action: SharedPreferences.Editor.() -> Unit) {
    val editor = edit()
    action(editor)
    if (commit) editor.commit() else editor.apply()
}

object ContextCompat {
    @JvmStatic fun checkSelfPermission(context: Context, permission: String): Int = context.checkSelfPermission(permission)
    @JvmStatic fun getColor(context: Context, id: Int): Int = context.getColor(id)
    @JvmStatic fun getDrawable(context: Context, id: Int) = context.getDrawable(id)
    @JvmStatic fun startForegroundService(context: Context, intent: android.content.Intent) { context.startForegroundService(intent) }
    @JvmStatic fun getMainExecutor(context: Context): java.util.concurrent.Executor = java.util.concurrent.Executor { java.awt.EventQueue.invokeLater(it) }
    @JvmStatic fun <T> getSystemService(context: Context, serviceClass: Class<T>): T? = context.getSystemService(serviceClass)
    @JvmStatic fun registerReceiver(context: Context, receiver: android.content.BroadcastReceiver?, filter: android.content.IntentFilter, flags: Int): android.content.Intent? =
        context.registerReceiver(receiver, filter, flags)
    const val RECEIVER_EXPORTED = 2
    const val RECEIVER_NOT_EXPORTED = 4
}

/** Sur le bureau, un fichier partagé est désigné par son URI file:. */
open class FileProvider {
    companion object {
        @JvmStatic fun getUriForFile(context: Context, authority: String, file: File): Uri = Uri.fromFile(file)
    }
}
