package fr.nekotv

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

/** Last "À découvrir" feed, shown at once on the next launch while the providers refresh quietly
 *  (stale-while-revalidate, like the release rows). Small on purpose: only the first screens. */
internal class HomeDiscoveryCache(context: Context) {
    private val prefs = context.getSharedPreferences("home_discovery", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val type = object : TypeToken<List<Anime>>() {}.type

    fun load(): List<Anime> = runCatching {
        gson.fromJson<List<Anime>>(prefs.getString("cards", null) ?: return emptyList(), type).orEmpty().map(::sanitize)
    }.getOrDefault(emptyList())

    fun save(cards: List<Anime>) {
        val kept = cards.take(LIMIT).map { it.copy(episodes = emptyList(), description = it.description.take(400)) }
        prefs.edit().putString("cards", gson.toJson(kept, type)).putLong("saved", System.currentTimeMillis()).apply()
    }

    companion object {
        const val LIMIT = 48
        /** Gson leaves non-null Kotlin fields null when a key is missing from an older entry. */
        @Suppress("SENSELESS_COMPARISON", "USELESS_ELVIS")
        internal fun sanitize(card: Anime): Anime = card.copy(
            aliases = card.aliases ?: emptyList(), references = card.references ?: emptyList(),
            genres = card.genres ?: emptyList(), episodes = card.episodes ?: emptyList(),
            localizedTitles = card.localizedTitles ?: emptyMap(), provider = card.provider ?: "",
            description = card.description ?: "", poster = card.poster ?: "", banner = card.banner ?: "",
            descriptions = card.descriptions ?: emptyMap())
    }
}
