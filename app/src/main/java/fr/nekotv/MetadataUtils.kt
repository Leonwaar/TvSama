package fr.nekotv

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Central resolver for content synopses to ensure they are always in French.
 */
object SynopsisResolver {
    // "an" and "in" are left out: "un an", "in extremis" are ordinary French.
    private val ENGLISH_COMMON_WORDS = setOf("the", "and", "with", "this", "that", "from", "which", "is", "english", "of", "to", "for", "his", "her", "their", "who")
    private val FRENCH_COMMON_WORDS = setOf("le", "la", "les", "un", "une", "des", "et", "est", "dans", "ceci", "qui", "pour", "en", "du", "au", "aux", "français", "son", "sa", "ses", "il", "elle")
    /** Prefix written by older versions, which never translated anything. */
    private const val LEGACY_MACHINE_PREFIX = "Traduction automatique de : "

    fun stripLegacyPrefix(text: String): String {
        var value = text.trim()
        while (value.startsWith(LEGACY_MACHINE_PREFIX)) value = value.removePrefix(LEGACY_MACHINE_PREFIX).trim()
        return clean(value)
    }

    private val CREDIT = Regex("""(?i)\s*[\(\[]\s*(source|sources|written by|écrit par|ecrit par|traduit par|via)\b[^\)\]]*[\)\]]\s*""")
    private val TRAILING_CREDIT = Regex("""(?i)\s*(source|sources)\s*:\s*[^.!?]{1,60}$""")
    // A site's search-engine blurb is not a synopsis: "Voir Inception Film Complet En Ligne, ✓ Regardez…".
    private val SITE_BLURB = Regex("""(?i)(film|série|serie|saison|episode|épisode)s? complet(e|s)? en (ligne|streaming)|regardez vos (films|séries)|en streaming (vf|gratuit|hd)|streaming gratuit""")
    private val NO_SYNOPSIS = Regex("""(?i)(n'avons pas de synopsis|n’avons pas de synopsis|pas de synopsis|aucun synopsis|synopsis (non )?disponible|synopsis n.est pas disponible|no overview|we don't have an overview)""")

    /** Provider synopses arrive with HTML, credits and placeholders: keep only the text. */
    fun clean(text: String): String {
        if (text.isBlank()) return ""
        var value = text.replace(Regex("(?i)<br\\s*/?>|</p>"), " ").replace(Regex("<[^>]+>"), " ")
            .replace("&nbsp;", " ").replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&rsquo;", "’").replace("&hellip;", "…")
        value = CREDIT.replace(value, " ")
        value = TRAILING_CREDIT.replace(value, "")
        value = value.replace(Regex("(?i)\\s*(lire la suite|read more|voir plus)\\s*…?\\s*$"), "")
        value = value.replace(Regex("\\s+"), " ").trim()
        return if ((NO_SYNOPSIS.containsMatchIn(value) || SITE_BLURB.containsMatchIn(value)) && value.length < 160) "" else value
    }

    /**
     * Resolves the best French synopsis for the given anime:
     * 1. primary description when French (TMDb fr-FR is merged there during enrichment);
     * 2. another source's French description;
     * 3. the original-language text, labelled as such ("original"): no translation service
     *    is wired, so it is never presented as a translation;
     * 4. a "not available" message.
     */
    fun resolveOverview(anime: Anime): ResolvedOverview {
        return try {
            resolveOverviewUnsafe(anime)
        } catch (e: Exception) {
            // A malformed description map or unexpected field must never crash the
            // detail screen composition.
            val fallback = stripLegacyPrefix(anime.description)
            if (fallback.isNotBlank()) ResolvedOverview(fallback, "native")
            else ResolvedOverview("", "none")
        }
    }

    /** French synopsis only, or null: used when merging metadata so a better source can win. */
    fun frenchOverview(anime: Anime): String? = resolveOverview(anime).takeIf { it.source == "native" }?.text

    private fun resolveOverviewUnsafe(anime: Anime): ResolvedOverview {
        val primary = stripLegacyPrefix(anime.description)
        if (primary.isNotBlank() && isFrench(primary)) return ResolvedOverview(primary, "native")
        anime.descriptions.values.map(::stripLegacyPrefix).firstOrNull { it.isNotBlank() && isFrench(it) }
            ?.let { return ResolvedOverview(it, "native") }
        if (primary.isNotBlank()) return ResolvedOverview(primary, "original")
        return ResolvedOverview("", "none")
    }

    // Words common in each language and rare in French: a Spanish or Italian synopsis from a
    // catalogue must not pass for French because it has no English words.
    private val FOREIGN_COMMON_WORDS = listOf(
        setOf("el", "los", "las", "del", "con", "por", "una", "para", "sus", "y", "al", "lo", "como", "más", "pero", "su", "muy", "cuando", "está", "este", "esta", "entre", "sobre", "también", "después", "hasta", "mientras"),
        setOf("il", "gli", "della", "delle", "degli", "che", "con", "per", "una", "sono", "nel", "nella", "è", "non", "anche", "questo", "alla", "suo", "sua", "dopo", "quando"),
        setOf("der", "die", "das", "und", "ist", "mit", "nicht", "ein", "eine", "sich", "auf", "für", "dem", "den", "von", "zu", "wird", "nach", "wie"),
        setOf("os", "dos", "não", "com", "uma", "mais", "ele", "ela", "seu", "pelo", "pela", "quando", "depois"))

    internal fun isFrench(text: String): Boolean {
        if (text.isBlank()) return false
        val words = text.lowercase().split(Regex("[^\\p{L}]+")).filter { it.isNotBlank() }
        val french = words.count { it in FRENCH_COMMON_WORDS }
        val other = (listOf(ENGLISH_COMMON_WORDS) + FOREIGN_COMMON_WORDS).maxOf { set -> words.count { it in set } }
        if (other == 0) return words.isNotEmpty()
        return french > other
    }

    data class ResolvedOverview(val text: String, val source: String)
}

/**
 * Standardized release date formatting.
 */
/**
 * Many catalogues publish only a year, which becomes 1 January once parsed. Such a date is kept as
 * a year and never hides a day-precise date known elsewhere (TMDb, AlloCiné).
 */
internal fun yearOnlyDate(date: String?) = date != null && (date.length == 4 || date.matches(Regex("\\d{4}-01-01")))

/** The first day-precise date, otherwise the first known one. */
internal fun preciseReleaseDate(vararg dates: String?): String? {
    val known = dates.filter { !it.isNullOrBlank() && !it.equals("null", true) }
    return known.firstOrNull { !yearOnlyDate(it) } ?: known.firstOrNull()
}

object ReleaseInfoFormatter {
    private val DATE_FORMAT_FULL = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.FRANCE)
    private val DATE_FORMAT_YEAR = DateTimeFormatter.ofPattern("yyyy", Locale.FRANCE)

    fun formatReleaseInfo(anime: Anime, variant: String = "full"): String {
        val start = parseDate(anime.firstAired)
        val end = parseDate(anime.endDate ?: anime.lastAired)
        val status = anime.status

        if (anime.tag == "Film") {
            return if (start != null) {
                if (yearOnlyDate(anime.firstAired)) {
                    start.format(DATE_FORMAT_YEAR)
                } else {
                    "Sortie le ${start.format(DATE_FORMAT_FULL)}"
                }
            } else {
                "Date non communiquée"
            }
        }

        // Series logic
        return when {
            start == null -> "Date non communiquée"
            status == "annulee" -> {
                "${start.format(DATE_FORMAT_YEAR)} · Annulée"
            }
            end == null && status == "en_cours" -> {
                "${start.format(DATE_FORMAT_YEAR)} – en cours"
            }
            end != null -> {
                if (variant == "compact") {
                    "${start.format(DATE_FORMAT_YEAR)} – ${end.format(DATE_FORMAT_YEAR)}"
                } else {
                    "Du ${start.format(DATE_FORMAT_FULL)} au ${end.format(DATE_FORMAT_FULL)}"
                }
            }
            status == "a_venir" -> {
                if (start != null) "Prévue le ${start.format(DATE_FORMAT_FULL)}" else "À venir"
            }
            else -> "${start.format(DATE_FORMAT_YEAR)}"
        }
    }

    /**
     * The one date line of a detail page: "2016 – 2018 · Comédie", "12 mars 2024 · Action",
     * "2021 – en cours". Replaces the year, the "Du … au …" line and the raw ISO dates that
     * used to repeat the same information three times.
     */
    fun detailLine(anime: Anime): String =
        (listOfNotNull(detailPeriod(anime)) + detailGenres(anime)).joinToString(" · ")

    /** The genres shown beside the date on a detail page (three at most). */
    fun detailGenres(anime: Anime): List<String> = anime.genres.filter { it.isNotBlank() }.distinct().take(3)

    /** The date part of [detailLine] alone: "2016 – 2018", "12 mars 2024", "2021 – en cours". */
    fun detailPeriod(anime: Anime): String? {
        val start = parseDate(anime.firstAired)
        val end = parseDate(anime.endDate ?: anime.lastAired)
        val year = start?.year ?: CatalogIdentity.effectiveYear(anime)
        val period = if (anime.tag == "Film") {
            if (start != null && !yearOnlyDate(anime.firstAired)) start.format(DATE_FORMAT_FULL) else year?.toString()
        } else when (anime.status) {
            "en_cours" -> year?.let { "$it – en cours" }
            "a_venir" -> start?.let { "Prévue le ${it.format(DATE_FORMAT_FULL)}" } ?: "À venir"
            else -> {
                val span = if (year != null && end != null && end.year > year) "$year – ${end.year}" else year?.toString()
                if (anime.status == "annulee") listOfNotNull(span, "annulée").joinToString(" · ") else span
            }
        }
        return period
    }

    private fun parseDate(date: String?): LocalDate? {
        if (date == null || date.isBlank()) return null
        // Catalogues write "2014", "2014-11", "2014-11-05T00:00:00Z" or "05/11/2014".
        val text = date.trim()
        Regex("^(\\d{4})-(\\d{1,2})-(\\d{1,2})").find(text)?.destructured?.let { (y, m, d) ->
            return runCatching { LocalDate.of(y.toInt(), m.toInt(), d.toInt()) }.getOrNull() }
        Regex("^(\\d{1,2})[/.](\\d{1,2})[/.](\\d{4})$").find(text)?.destructured?.let { (d, m, y) ->
            return runCatching { LocalDate.of(y.toInt(), m.toInt(), d.toInt()) }.getOrNull() }
        Regex("^(\\d{4})-(\\d{1,2})$").find(text)?.destructured?.let { (y, m) ->
            return runCatching { LocalDate.of(y.toInt(), m.toInt(), 1) }.getOrNull() }
        return Regex("^(19|20)\\d{2}$").find(text)?.let { LocalDate.of(it.value.toInt(), 1, 1) }
    }
}
