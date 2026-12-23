package fr.nekotv.torrent

import android.content.Context
import android.content.SharedPreferences

internal const val MULTI_AUDIO = "MULTI_AUDIO"
internal const val UNVERIFIED_FRENCH_AUDIO = "Piste FR vérifiée à la lecture"

/**
 * Real audio/subtitle languages of a torrent release, recorded once the player has read
 * its container. Torrent names often say only "Multi-Audio": the first playback confirms
 * the French track (or rules it out) for the whole release, episodes of a pack included.
 */
internal data class TrackVerdict(val audio: Set<String>, val subtitles: Set<String>) {
    val frenchAudio get() = "fr" in audio
    val frenchSubtitles get() = "fr" in subtitles
    val originalAudio get() = audio.any { it != "fr" }
}

internal object TorrentTrackVerdicts {
    private const val MAX_ENTRIES = 400
    @Volatile private var preferences: SharedPreferences? = null
    private val memory = fr.nekotv.BoundedCache<String, TrackVerdict>(200)

    fun attach(context: Context) {
        if (preferences == null) preferences = context.applicationContext.getSharedPreferences("torrent_tracks", 0)
    }

    fun infoHash(magnet: String): String? =
        Regex("(?i)urn:btih:([a-z0-9]{32,40})").find(magnet)?.groupValues?.get(1)?.lowercase()

    fun get(infoHash: String): TrackVerdict? {
        val key = infoHash.lowercase()
        memory[key]?.let { return it }
        val stored = preferences?.getString(key, null) ?: return null
        return decode(stored)?.also { memory[key] = it }
    }

    fun record(infoHash: String, audio: Collection<String>, subtitles: Collection<String>) {
        if (audio.isEmpty()) return
        val verdict = TrackVerdict(audio.map(::normalize).toSet(), subtitles.map(::normalize).toSet())
        val key = infoHash.lowercase()
        memory[key] = verdict
        preferences?.let { prefs ->
            val editor = prefs.edit()
            if (prefs.all.size >= MAX_ENTRIES) prefs.all.keys.take(prefs.all.size - MAX_ENTRIES + 1).forEach(editor::remove)
            editor.putString(key, "${verdict.audio.joinToString(",")}|${verdict.subtitles.joinToString(",")}").apply()
        }
    }

    internal fun clearForTests() = memory.clear()

    private fun decode(value: String): TrackVerdict? {
        val parts = value.split('|')
        if (parts.size != 2) return null
        fun set(text: String) = text.split(',').filter(String::isNotBlank).toSet()
        return TrackVerdict(set(parts[0]), set(parts[1]))
    }

    /** ISO 639-1/2 (fr, fra, fre, fr-FR…) to a two-letter tag. */
    fun normalize(language: String): String {
        val tag = language.trim().lowercase().substringBefore('-').substringBefore('_')
        return when (tag) {
            "fra", "fre", "french", "français", "francais" -> "fr"
            "eng", "english" -> "en"
            "jpn", "japanese" -> "ja"
            else -> tag
        }
    }
}
