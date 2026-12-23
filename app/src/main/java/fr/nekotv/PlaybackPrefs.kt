package fr.nekotv

import android.content.Context

/** Viewer choices from Réglages that drive automatic decisions (shared prefs "tvsama_settings"). */
internal object PlaybackPrefs {
    private fun prefs(context: Context) = context.getSharedPreferences("tvsama_settings", Context.MODE_PRIVATE)
    /** When the chosen version has no source, look for the other one (VF ↔ VOSTFR). */
    fun alternateVersion(context: Context) = prefs(context).getBoolean("alternate_version", true)
    fun setAlternateVersion(context: Context, value: Boolean) = prefs(context).edit().putBoolean("alternate_version", value).apply()
    /** "Télécharger" picks the source itself: best quality first, then fastest. */
    fun autoDownloadSource(context: Context) = prefs(context).getBoolean("auto_download_source", true)
    fun setAutoDownloadSource(context: Context, value: Boolean) = prefs(context).edit().putBoolean("auto_download_source", value).apply()
}

internal fun otherVersion(language: String) = if (language == "VF") "VOSTFR" else "VF"

/** The app switched away from [wanted] because [season] had no source in that version. */
internal data class VersionSwitch(val wanted: String, val season: Int?)

/** A dub is often released for some seasons only: the version asked for is tried again on another
 *  season, or when the sources are refreshed, instead of staying on the replacement for good. */
internal fun versionForEpisode(current: String, switched: VersionSwitch?, season: Int?, retry: Boolean): String =
    if (switched != null && (retry || switched.season != season)) switched.wanted else current
