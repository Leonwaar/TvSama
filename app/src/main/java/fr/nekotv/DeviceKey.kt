package fr.nekotv

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings

/**
 * The identifier the system gives this app on this device (ANDROID_ID, Android 8 and later: one
 * per signing key and user). It stays when the cache or the app data is wiped and when the app is
 * uninstalled and installed again; a factory reset draws a new one. Never sent as it is: see
 * [UsageStats.stableId]. The desktop port has its own (machine-id, MachineGuid).
 */
internal object DeviceKey {
    /** A value some old or broken builds return for every device. */
    private const val SHARED_VALUE = "9774d56d682e549c"

    @SuppressLint("HardwareIds")
    fun raw(context: Context): String? = runCatching {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
    }.getOrNull()?.trim()?.lowercase()?.takeIf { it.length >= 8 && it != SHARED_VALUE && it.any { c -> c != '0' } }
}
