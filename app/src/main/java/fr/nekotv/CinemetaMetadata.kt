package fr.nekotv

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Relais de TMDb : le catalogue public de Stremio (Cinemeta, sans clé) donne affiche, fond, année,
 * genres, note IMDb et identifiants. Utilisé quand aucune clé TMDb n'est utilisable ou que TMDb ne
 * répond pas : une fiche reste complète même si la clé disparaît un jour.
 *
 * Cinemeta écrit ses résumés en anglais : le résumé français du site reste prioritaire, l'anglais ne
 * sert que s'il n'y a rien d'autre. Seul un titre reconnu sans ambiguïté (même nom, même année) est
 * utilisé : une fiche ne reçoit jamais l'affiche d'une autre œuvre.
 */
internal object CinemetaMetadata {
    const val BASE = "https://v3-cinemeta.strem.io"

    fun fetch(url: String): String? = runCatching {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 4_000; readTimeout = 6_000
            setRequestProperty("Accept", "application/json"); setRequestProperty("User-Agent", "TvSama/1.0")
        }
        try { if (connection.responseCode == 200) connection.inputStream.bufferedReader().use { it.readText() } else null }
        finally { connection.disconnect() }
    }.getOrNull()

    private fun type(anime: Anime) = if (anime.tag == "Film") "movie" else "series"

    fun enrich(anime: Anime, get: (String) -> String? = ::fetch): Anime = runCatching {
        if (anime.title.isBlank() || anime.isLiveContent()) return anime
        val imdb = anime.imdbId?.takeIf { it.matches(Regex("tt\\d{5,10}")) }
            ?: get("$BASE/catalog/${type(anime)}/top/search=${URLEncoder.encode(anime.title, "UTF-8")}.json")
                ?.let { JSONObject(it).optJSONArray("metas") }?.let { choose(anime, it) }
            ?: return anime
        val meta = get("$BASE/meta/${type(anime)}/$imdb.json")?.let { JSONObject(it).optJSONObject("meta") } ?: return anime
        apply(anime, meta)
    }.getOrDefault(anime)

    /** The one candidate with the card's name (any known title) and year; none if two could fit. */
    fun choose(anime: Anime, metas: JSONArray): String? {
        val names = (anime.aliases + anime.localizedTitles.values + TitleAliases.exactVariants(anime.title) + anime.title)
            .map(CatalogIdentity::title).filter(String::isNotBlank).toSet()
        val year = CatalogIdentity.effectiveYear(anime)
        return (0 until metas.length()).mapNotNull(metas::optJSONObject).filter { meta ->
            CatalogIdentity.title(meta.optString("name")) in names &&
                (year == null || meta.optString("releaseInfo").ifBlank { meta.optString("year") }.take(4).toIntOrNull() == year)
        }.mapNotNull { it.optString("imdb_id").ifBlank { it.optString("id") }.takeIf { id -> id.matches(Regex("tt\\d{5,10}")) } }
            .distinct().singleOrNull()
    }

    fun apply(anime: Anime, meta: JSONObject): Anime {
        val imdb = meta.optString("imdb_id").ifBlank { meta.optString("id") }.takeIf { it.matches(Regex("tt\\d{5,10}")) }
        val released = meta.optString("released").take(10).takeIf { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) }
        val year = meta.optString("releaseInfo").ifBlank { meta.optString("year") }.take(4).toIntOrNull()
        val genres = (meta.optJSONArray("genres") ?: meta.optJSONArray("genre"))?.let { array ->
            (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }.map(::frenchGenre).distinct()
        }.orEmpty()
        val name = meta.optString("name").trim()
        val english = meta.optString("description").trim()
        return anime.copy(
            imdbId = anime.imdbId ?: imdb,
            tmdbId = anime.tmdbId ?: meta.optString("moviedb_id").toIntOrNull(),
            poster = anime.poster.ifBlank { meta.optString("poster").takeIf { it.startsWith("https://") }.orEmpty() },
            banner = anime.banner.ifBlank { meta.optString("background").takeIf { it.startsWith("https://") }.orEmpty() },
            year = anime.year ?: year,
            genres = anime.genres.ifEmpty { genres },
            rating = if (anime.rating > 0) anime.rating else meta.optString("imdbRating").toDoubleOrNull() ?: 0.0,
            firstAired = anime.firstAired ?: released,
            status = anime.status ?: when (meta.optString("status")) {
                "Ended" -> "terminee"; "Continuing", "Returning Series" -> "en_cours"; else -> null
            },
            // A French synopsis (the site's) always wins; Cinemeta's English one only fills a blank.
            description = SynopsisResolver.frenchOverview(anime)
                ?: SynopsisResolver.stripLegacyPrefix(anime.description).ifBlank { english },
            metadataUrl = anime.metadataUrl ?: imdb?.let { "https://www.imdb.com/title/$it/" },
            aliases = (anime.aliases + name).filter(String::isNotBlank).distinct(),
            localizedTitles = if (name.isBlank()) anime.localizedTitles else anime.localizedTitles.mergeTitles(mapOf("en" to name)),
        )
    }

    /** Search order from Cinemeta (most popular first), as a score: ranks results when TMDb is out. */
    fun popularity(query: String, get: (String) -> String? = ::fetch): Map<String, Double> = runCatching {
        if (query.isBlank()) return emptyMap()
        val scores = mutableMapOf<String, Double>()
        for (kind in listOf("movie", "series")) {
            val metas = get("$BASE/catalog/$kind/top/search=${URLEncoder.encode(query, "UTF-8")}.json")
                ?.let { JSONObject(it).optJSONArray("metas") } ?: continue
            for (i in 0 until metas.length()) {
                val title = CatalogIdentity.title(metas.optJSONObject(i)?.optString("name").orEmpty())
                if (title.isNotBlank()) scores[title] = maxOf(scores[title] ?: 0.0, (metas.length() - i).toDouble())
            }
        }
        scores
    }.getOrDefault(emptyMap())

    private val GENRES = mapOf("Action" to "Action", "Adventure" to "Aventure", "Animation" to "Animation",
        "Comedy" to "Comédie", "Crime" to "Crime", "Documentary" to "Documentaire", "Drama" to "Drame",
        "Family" to "Familial", "Fantasy" to "Fantastique", "History" to "Histoire", "Horror" to "Horreur",
        "Music" to "Musique", "Musical" to "Musique", "Mystery" to "Mystère", "Romance" to "Romance",
        "Sci-Fi" to "Science-Fiction", "Science Fiction" to "Science-Fiction", "Thriller" to "Thriller",
        "War" to "Guerre", "Western" to "Western", "Sport" to "Sport", "Biography" to "Biographie")
    fun frenchGenre(value: String) = GENRES[value.trim()] ?: value.trim()
}
