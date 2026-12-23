package fr.nekotv

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.text.Normalizer
import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/** Canonical genre keys shared by TMDb ids and the French / English names the sites publish. */
internal object Genres {
    const val ACTION = "action"; const val ADVENTURE = "adventure"; const val ANIMATION = "animation"
    const val COMEDY = "comedy"; const val CRIME = "crime"; const val DOCUMENTARY = "documentary"
    const val DRAMA = "drama"; const val FAMILY = "family"; const val FANTASY = "fantasy"
    const val HISTORY = "history"; const val HORROR = "horror"; const val MUSIC = "music"
    const val MYSTERY = "mystery"; const val ROMANCE = "romance"; const val SCIFI = "scifi"
    const val THRILLER = "thriller"; const val WAR = "war"; const val WESTERN = "western"
    const val REALITY = "reality"; const val KIDS = "kids"
    // Television formats: never suggested (talk shows, news, daily soaps, sport broadcasts).
    const val TALK = "talk"; const val NEWS = "news"; const val SOAP = "soap"; const val SPORT = "sport"

    /** TMDb movie and TV genre ids (stable, documented by TMDb). */
    private val byTmdbId = mapOf(
        28 to listOf(ACTION), 12 to listOf(ADVENTURE), 16 to listOf(ANIMATION), 35 to listOf(COMEDY),
        80 to listOf(CRIME), 99 to listOf(DOCUMENTARY), 18 to listOf(DRAMA), 10751 to listOf(FAMILY),
        14 to listOf(FANTASY), 36 to listOf(HISTORY), 27 to listOf(HORROR), 10402 to listOf(MUSIC),
        9648 to listOf(MYSTERY), 10749 to listOf(ROMANCE), 878 to listOf(SCIFI), 53 to listOf(THRILLER),
        10752 to listOf(WAR), 37 to listOf(WESTERN),
        10759 to listOf(ACTION, ADVENTURE), 10762 to listOf(KIDS), 10764 to listOf(REALITY),
        10763 to listOf(NEWS), 10766 to listOf(SOAP), 10767 to listOf(TALK),
        10765 to listOf(SCIFI, FANTASY), 10768 to listOf(WAR, HISTORY))

    val frenchLabel = mapOf(ACTION to "Action", ADVENTURE to "Aventure", ANIMATION to "Animation", COMEDY to "Comédie",
        CRIME to "Policier", DOCUMENTARY to "Documentaire", DRAMA to "Drame", FAMILY to "Familial", FANTASY to "Fantastique",
        HISTORY to "Histoire", HORROR to "Horreur", MUSIC to "Musique", MYSTERY to "Mystère", ROMANCE to "Romance",
        SCIFI to "Science-fiction", THRILLER to "Thriller", WAR to "Guerre", WESTERN to "Western", REALITY to "Téléréalité",
        KIDS to "Jeunesse", TALK to "Talk-show", NEWS to "Information", SOAP to "Feuilleton", SPORT to "Sport")

    private val byWord = listOf(
        ACTION to "action combat arts martiaux", ADVENTURE to "aventure adventure", ANIMATION to "animation anime animes manga dessin anime",
        COMEDY to "comedie comedy humour", CRIME to "crime policier criminel polar gangster", DOCUMENTARY to "documentaire documentary",
        DRAMA to "drame drama", FAMILY to "familial famille family", FANTASY to "fantastique fantasy fantaisie surnaturel supernatural magie",
        HISTORY to "histoire historique history", HORROR to "horreur horror epouvante gore", MUSIC to "musique musical musicale music",
        MYSTERY to "mystere mystery enquete", ROMANCE to "romance romantique romantic", SCIFI to "science fiction science-fiction scifi sf sci-fi",
        THRILLER to "thriller suspense", WAR to "guerre war", WESTERN to "western", REALITY to "realite reality telerealite", KIDS to "jeunesse kids enfants",
        TALK to "talk talkshow emission emissions varietes", NEWS to "news actualite actualites information journal",
        SOAP to "soap feuilleton telenovela", SPORT to "sport sports catch wrestling")
        .map { (key, words) -> key to words.split(' ').toSet() }

    fun ofTmdb(id: Int): List<String> = byTmdbId[id].orEmpty()

    private val marks = Regex("\\p{M}")
    private val nonLetters = Regex("[^a-z]+")

    fun fold(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFD).replace(marks, "")
        .lowercase(Locale.ROOT).replace('-', ' ').trim()

    /** A catalogue repeats a few dozen genre names thousands of times: each is read once. */
    private val names = java.util.concurrent.ConcurrentHashMap<String, Set<String>>()

    /** Canonical keys of one published genre name ("Science-Fiction", "Comédie dramatique"…). */
    fun ofName(name: String): Set<String> = names[name] ?: run {
        val folded = fold(name)
        val words = folded.split(nonLetters).filter { it.isNotBlank() }.toSet()
        byWord.filter { (_, vocabulary) -> vocabulary.any { it in words || (it.contains(' ') && folded.contains(it)) } }
            .map { it.first }.toSet()
    }.also { if (names.size < 512) names[name] = it }

    fun of(anime: Anime): Set<String> = when (anime.genres.size) {
        0 -> emptySet()
        1 -> ofName(anime.genres[0])
        else -> anime.genres.flatMapTo(HashSet(), ::ofName)
    }
}

/**
 * What the viewer showed interest in, on this device only: cards opened, played, downloaded or
 * added to the list. Each signal decays (half-life about a month) so tastes can change.
 */
internal class TasteProfile(context: Context) {
    enum class Signal(val weight: Double) { CLICK(1.0), FAVORITE(2.5), DOWNLOAD(2.5), WATCH(3.0) }
    data class Event(val title: String, val genres: List<String>, val tag: String, val year: Int?, val language: String?,
        val signal: String, val at: Long)

    private val prefs = context.getSharedPreferences("taste_profile", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val type = object : TypeToken<List<Event>>() {}.type

    fun events(): List<Event> = runCatching { gson.fromJson<List<Event>>(prefs.getString("events", null) ?: return emptyList(), type).orEmpty() }
        .getOrDefault(emptyList()).filter { it.title != null && it.genres != null }

    @Synchronized fun record(anime: Anime, signal: Signal, now: Long = System.currentTimeMillis()) {
        if (anime.isLiveContent() || anime.title.isBlank()) return
        val event = Event(anime.title, Genres.of(anime).toList(), anime.tag, CatalogIdentity.effectiveYear(anime),
            anime.originalLanguage, signal.name, now)
        // A repeated click on the same card within an hour counts once.
        val kept = events().filterNot { it.title == event.title && it.signal == event.signal && now - it.at < 3_600_000 }
        prefs.edit().putString("events", gson.toJson((kept + event).takeLast(LIMIT), type)).apply()
    }

    fun snapshot(now: Long = System.currentTimeMillis()): Taste = Taste.from(events(), now)

    companion object { const val LIMIT = 400 }
}

/** Normalised preferences computed from the events: genre, format, era and original language. */
internal data class Taste(val genres: Map<String, Double>, val films: Double, val recentEra: Double, val languages: Map<String, Double>,
    val known: Set<String>, val strength: Double) {
    /** Cosine similarity of [itemGenres] with the viewer's genres, 0 when nothing is known yet. */
    fun affinity(itemGenres: Collection<String>): Double {
        if (genres.isEmpty() || itemGenres.isEmpty()) return 0.0
        val dot = itemGenres.sumOf { genres[it] ?: 0.0 }
        return (dot / sqrt(itemGenres.size.toDouble())).coerceIn(0.0, 1.0)
    }

    companion object {
        val EMPTY = Taste(emptyMap(), .5, .5, emptyMap(), emptySet(), 0.0)
        private const val HALF_LIFE_DAYS = 30.0

        fun from(events: List<TasteProfile.Event>, now: Long): Taste {
            if (events.isEmpty()) return EMPTY
            val genres = mutableMapOf<String, Double>(); val languages = mutableMapOf<String, Double>()
            var films = 0.0; var total = 0.0; var recent = 0.0
            val currentYear = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneOffset.UTC).year
            events.forEach { event ->
                val days = (now - event.at).coerceAtLeast(0) / 86_400_000.0
                val weight = (runCatching { TasteProfile.Signal.valueOf(event.signal).weight }.getOrDefault(1.0)) * exp(-days * ln(2.0) / HALF_LIFE_DAYS)
                event.genres.forEach { genres[it] = (genres[it] ?: 0.0) + weight / sqrt(event.genres.size.toDouble()) }
                event.language?.let { languages[it] = (languages[it] ?: 0.0) + weight }
                if (event.tag == "Film") films += weight
                if ((event.year ?: 0) >= currentYear - 5) recent += weight
                total += weight
            }
            val norm = sqrt(genres.values.sumOf { it * it }).coerceAtLeast(1e-9)
            val langTotal = languages.values.sum().coerceAtLeast(1e-9)
            return Taste(genres.mapValues { it.value / norm }, films / total, recent / total,
                languages.mapValues { it.value / langTotal }, events.map { CatalogIdentity.title(it.title) }.toSet(),
                // How much the profile can be trusted: grows with the evidence, caps at 1.
                (1 - exp(-total / 6.0)).coerceIn(0.0, 1.0))
        }
    }
}
