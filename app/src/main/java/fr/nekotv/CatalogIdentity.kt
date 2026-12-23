package fr.nekotv

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

object CatalogIdentity {
    /** One provider URL is one reference; keep its season when another catalogue card knows it. */
    internal fun coalesceReferences(references: List<MediaReference>): List<MediaReference> {
        val merged = linkedMapOf<Triple<String, String, String>, MediaReference>()
        references.forEach { reference ->
            val key = Triple(reference.provider, reference.id, reference.tag)
            val previous = merged[key]
            if (previous == null || previous.seasonHint == null && reference.seasonHint != null)
                merged[key] = reference
        }
        return merged.values.toList()
    }

    /** Providers publish IMDb ids bare ("tt0111161") or inside a URL; keep only the id. */
    private val imdbToken = Regex("tt\\d{6,}")
    // Asked for both cards of every pair a merge compares: no regex unless the value can hold an id.
    internal fun imdbId(value: String?): String? =
        if (value == null || value.length < 8 || !value.contains("tt")) null else imdbToken.find(value)?.value

    /** Two cards with differing external IDs (TMDB or IMDb) represent distinct works and NEVER merge. */
    fun haveConflictingExternalIds(a: Anime, b: Anime): Boolean {
        val tmdbA = a.tmdbId?.takeIf { it > 0 }
        val tmdbB = b.tmdbId?.takeIf { it > 0 }
        if (tmdbA != null && tmdbB != null && tmdbA != tmdbB) return true
        val imdbA = imdbId(a.imdbId)
        val imdbB = imdbId(b.imdbId)
        if (imdbA != null && imdbB != null && imdbA != imdbB) return true
        return false
    }

    /** Two cards sharing TMDB or IMDb ID describe the exact same work. */
    fun shareExternalId(a: Anime, b: Anime): Boolean {
        val tmdbA = a.tmdbId?.takeIf { it > 0 }
        val tmdbB = b.tmdbId?.takeIf { it > 0 }
        if (tmdbA != null && tmdbB != null && tmdbA == tmdbB) return true
        val imdbA = imdbId(a.imdbId)
        val imdbB = imdbId(b.imdbId)
        if (imdbA != null && imdbB != null && imdbA == imdbB) return true
        return false
    }

    /** External ids are stronger than a title: they group the same film across providers. */
    private fun idKeys(item: Anime): List<String> = listOfNotNull(
        item.tmdbId?.takeIf { it > 0 }?.let { "${item.tag}|tmdb:$it" },
        imdbId(item.imdbId)?.let { "${item.tag}|imdb:$it" }
    )

    /** A provider may list a film as a series. IMDb/TMDB ids are safe across that mislabelling. */
    private fun globalIdKeys(item: Anime): List<String> = listOfNotNull(
        item.tmdbId?.takeIf { it > 0 }?.let { "tmdb:$it" },
        imdbId(item.imdbId)?.let { "imdb:$it" }
    )

    private val movieMarker = Regex("(?i)(?<![a-z])(?:(?:the|le|la|les)\\s+)?(?:movie|film)(\\s*(?:n[°o]?\\s*)?(\\d+))?(?![a-z])")
    private val yearToken = Regex("(?<!\\d)(19[0-9]{2}|20[0-9]{2})(?!\\d)")

    /** Some catalogues publish a film as a series ("Hunter x Hunter Movie 1"). */
    fun isMovieTitle(value: String): Boolean = movieMarker.containsMatchIn(value)

    /** Canonicalises "Movie 1" / "The Movie" without erasing a distinguishing number:
     *  numbered films must never collapse into each other, but "Movie 2: The Last Mission"
     *  still has to meet the same film published under its real title. */
    fun filmTitle(value: String): String {
        val marker = movieMarker.find(value)
        if (marker == null) return title(value)
        val number = marker.groupValues.getOrNull(2).orEmpty()
        val before = value.substring(0, marker.range.first)
        val after = value.substring(marker.range.last + 1)
        // The number only carries the identity when no real title follows the marker.
        val remainder = title(after)
        val rebuilt = if (remainder.isBlank()) "$before movie $number" else "$before $remainder"
        val stripped = title(rebuilt)
        return stripped.ifBlank { title(value) }
    }

    /** A year written in the title is only trusted when the provider has no release year. */
    private val years = java.util.concurrent.ConcurrentHashMap<String, Int>()
    /** Card keys ask for the year of the same titles on every frame: each title is searched once. */
    fun titleYear(value: String): Int? = (years[value] ?: (yearToken.find(value)?.value?.toIntOrNull()?.takeIf { it in 1900..2100 } ?: 0)
        .also { if (years.size >= 4096) years.clear(); years[value] = it }).takeIf { it != 0 }
    fun effectiveYear(item: Anime): Int? = item.year
        ?: (listOf(item.title) + item.aliases + listOfNotNull(item.firstAired)).firstNotNullOfOrNull { titleYear(it) }

    /** Update cards in place, then append discoveries; never move a focused poster. */
    fun appendStable(existing: List<Anime>, incoming: List<Anime>): List<Anime> {
        val result = existing.toMutableList()
        val byTitle = mutableMapOf<String, MutableSet<Int>>()
        fun keys(item: Anime): List<String> {
            val titles = (listOf(item.title) + item.aliases).map(::identityTitle).filter(String::isNotBlank).distinct()
            val filmish = item.tag == "Film" || (listOf(item.title) + item.aliases).any(::isMovieTitle)
            val filmTitles = (listOf(item.title) + item.aliases).filter(::isMovieTitle).map { identityTitle(filmTitle(it)) }
                .filter(String::isNotBlank).distinct()
            return titles.map { "${item.tag}|$it" } + idKeys(item) + globalIdKeys(item) +
                (if (filmish) titles.map { "*|$it" } + filmTitles.map { "*|film:$it" } else emptyList())
        }
        fun register(item: Anime, index: Int) { keys(item).forEach { byTitle.getOrPut(it) { linkedSetOf() }.add(index) } }
        result.forEachIndexed { index, item -> register(item, index) }
        for (item in merge(existing + incoming)) {
            val candidates = keys(item).flatMap { byTitle[it].orEmpty() }.distinct()
                .filterNot { haveConflictingExternalIds(result[it], item) }
            val distinctYears = candidates.mapNotNull { effectiveYear(result[it]) }.distinct()
            val distinctExtIds = candidates.mapNotNull { r ->
                result[r].tmdbId?.takeIf { it > 0 }?.let { "tmdb:$it" } ?: imdbId(result[r].imdbId)?.let { "imdb:$it" }
            }.distinct()
            val ambiguous = (item.year == null && distinctYears.size > 1 && (distinctYears.max() - distinctYears.min() > 1)) ||
                (item.tmdbId == null && imdbId(item.imdbId) == null && distinctExtIds.size > 1)
            val index = if (ambiguous) null else candidates.firstOrNull { idx ->
                val old = result[idx]
                if (shareExternalId(old, item)) return@firstOrNull true
                val itemYear = effectiveYear(item)
                val oldYear = effectiveYear(old)
                oldYear == null || itemYear == null || abs(oldYear - itemYear) <= 1
            }
            if (index == null) { result += item; register(item, result.lastIndex) } else {
                val old = result[index]
                result[index] = old.copy(
                    year = old.year ?: item.year,
                    tmdbId = old.tmdbId ?: item.tmdbId, imdbId = old.imdbId ?: item.imdbId,
                    popularity = maxOf(old.popularity, item.popularity), rating = if (item.voteCount > old.voteCount) item.rating else old.rating, voteCount = maxOf(old.voteCount, item.voteCount),
                    description = old.description.ifBlank { item.description }, genres = (old.genres + item.genres).distinct(), firstAired = preciseReleaseDate(old.firstAired, item.firstAired),
                    poster = old.poster.ifBlank { item.poster },
                    aliases = (old.aliases + item.aliases + item.title).distinct(),
                    localizedTitles = old.localizedTitles + item.localizedTitles,
                    references = coalesceReferences(old.references + item.references +
                        MediaReference(old.provider, old.id, old.tag) + MediaReference(item.provider, item.id, item.tag)))
                register(result[index], index)
            }
        }
        return result
    }

    private val seasonSuffix = Regex(
        "(?i)\\s*[-–:(]?\\s*(?:\\b(?:saison|season)\\s*(?:\\d+|[ivx]{1,4})|\\bs\\s*0?\\d{1,2}|\\b\\d+(?:st|nd|rd|th)\\s+season|\\b(?:part|partie|cour)\\s*(?:\\d+|[ivx]{1,4}))\\s*[)]?\\s*$"
    )
    private val languageSuffix = Regex("(?i)\\s*[(\\[]?(?:VF|VOSTFR|VFF|VFQ|FR)[)\\]]?\\s*$")
    private val numberedSuffix = Regex("\\s+([1-9][0-9]?)$")
    private val combiningMarks = Regex("\\p{M}")
    private val languageWords = Regex("(?i)(?<![a-z])(truefrench|french|vfq|vff|vostfr|vost|vf|vo)(?![a-z])")
    private val nonLetters = Regex("[^\\p{L}\\p{N}]")

    private val seriesTitles = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun seriesTitle(value: String): String = seriesTitles[value] ?: computeSeriesTitle(value).also {
        if (seriesTitles.size >= 4096) seriesTitles.clear()
        seriesTitles[value] = it
    }

    private fun computeSeriesTitle(value: String): String {
        var current = value.trim()
        repeat(3) {
            val next = current.replace(languageSuffix, "").replace(seasonSuffix, "").trim()
            if (next == current) return current
            current = next
        }
        return current
    }

    fun numberedBase(value: String): String = seriesTitle(value).replace(numberedSuffix, "").trim()

    private val explicitSeason = Regex("(?i)(?:saison|season)\\s*([0-9]+)|\\bs\\s*0?([0-9]{1,2})\\b|([0-9]+)(?:st|nd|rd|th)\\s+season|(?:part|partie|cour)\\s*([0-9]+)")
    fun seasonNumber(value: String, series: String): Int? {
        val clean = value.replace(languageSuffix, "").trim()
        val explicit = explicitSeason.find(clean)
        if (explicit != null) return explicit.groupValues.drop(1).firstNotNullOfOrNull { it.toIntOrNull() }
        TitleAliases.seasonNumber(value)?.let { return it }
        return numberedSuffix.find(clean)?.groupValues?.get(1)?.toIntOrNull()
            ?.takeIf { title(numberedBase(clean)) == title(seriesTitle(series)) }
    }

    /** Card keys, de-duplication and ranking ask for the same few hundred titles on every frame of a scroll. */
    private val titles = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun title(value: String): String = titles[value] ?: computeTitle(value).also {
        if (titles.size >= 4096) titles.clear()
        titles[value] = it
    }

    private fun computeTitle(value: String): String {
        val normalized = Normalizer.normalize(TitleAliases.canonical(seriesTitle(value).replace(languageWords, " ").trim()).lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(combiningMarks, "")
            .replace(languageWords, " ")
            .replace(nonLetters, "")

        return when (normalized) {
            "classroomofelite", "classroomoftheelite", "youkosojitsuryokushijoushuginokyoushitsue", "youkosojitsuryokushijoushuginokyoushitsueyoujitsu" -> "classroomoftheelite"
            else -> normalized
        }
    }

    private val yearInBrackets = Regex("(?i)\\s*[\\(\\[]\\s*(?:19|20)\\d{2}\\s*[\\)\\]]\\s*$")
    private val yearAfterDash = Regex("(?i)\\s+[-–—]\\s+(?:19|20)\\d{2}\\s*$")
    private val bareTrailingYear = Regex("(?i)\\s+(?:19|20)\\d{2}\\s*$")
    private val knownVariantSuffix = Regex("(?i)\\s+(?:kai)\\s*$")

    private val identityTitles = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun identityTitle(value: String): String = identityTitles[value] ?: computeIdentityTitle(value).also {
        if (identityTitles.size >= 4096) identityTitles.clear()
        identityTitles[value] = it
    }

    private fun computeIdentityTitle(value: String): String {
        val bracketed = value.replace(yearInBrackets, " ").replace(yearAfterDash, " ").trim()
        val candidate = bracketed.replace(bareTrailingYear, " ").replace(knownVariantSuffix, " ").trim()
        val isKnownFamily = TitleAliases.variants(candidate).isNotEmpty() ||
            TitleAliases.variants(value).isNotEmpty()
        return title(if (isKnownFamily && candidate.isNotBlank()) candidate else bracketed)
    }

    private fun isSeriesLikeTag(tag: String) = tag != "Film" && tag != "Direct" && tag != "Flux personnel"

    private fun hasExplicitSeasonMarker(title: String): Boolean =
        seasonSuffix.containsMatchIn(title.replace(languageSuffix, "").trim()) ||
            TitleAliases.seasonNumber(title) != null

    fun merge(items: List<Anime>): List<Anime> {
        val bases = items.filter { isSeriesLikeTag(it.tag) }.map { title(seriesTitle(it.title)) }.toSet()
        val cleaned = items.map { item ->
            if (isSeriesLikeTag(item.tag)) {
                val explicit = seriesTitle(item.title)
                val base = numberedBase(explicit)
                val clean = if (title(base) in bases ||
                    title(base) == "tokyorevengers" && numberedSuffix.containsMatchIn(explicit)) base else explicit
                val seasonAdjusted = hasExplicitSeasonMarker(item.title) || clean != explicit
                item.copy(
                    title = clean,
                    aliases = (listOf(item.title) + item.aliases).distinct(),
                    year = if (seasonAdjusted) null else item.year
                )
            } else item
        }

        val parents = mutableMapOf<String, String>()
        fun root(key: String): String {
            val parent = parents[key] ?: return key.also { parents[key] = it }
            return if (parent == key) key else root(parent).also { parents[key] = it }
        }
        cleaned.forEach { item ->
            val keys = (listOf(item.title) + item.aliases).map(::identityTitle).filter { it.isNotBlank() }.map { "${item.tag}|$it" } +
                // Same curated work under another published name (exact alias group only).
                (listOf(item.title) + item.aliases).mapNotNull { TitleAliases.exactVariants(it).firstOrNull() }
                    .distinct().map { "${item.tag}|alias:${identityTitle(it)}" } +
                idKeys(item)
            val first = keys.firstOrNull()?.let(::root) ?: return@forEach
            keys.drop(1).forEach { parents[root(it)] = root(first) }
        }

        return cleaned.groupBy { root("${it.tag}|${identityTitle(it.title)}") }.values.flatMap { bucket ->
            if (bucket.size <= 1) return@flatMap listOf(bucket)
            val p = IntArray(bucket.size) { it }
            fun r(i: Int): Int = if (p[i] == i) i else r(p[i]).also { p[i] = it }

            fun clusterCompatibility(cA: List<Anime>, cB: List<Anime>): Boolean {
                for (a in cA) for (b in cB) {
                    if (haveConflictingExternalIds(a, b)) return false
                }
                val shareId = cA.any { a -> cB.any { b -> shareExternalId(a, b) } }
                if (shareId) return true
                // A curated series alias group spans several air years (seasons, sequels).
                fun aliasGroup(c: List<Anime>) = c.filter { isSeriesLikeTag(it.tag) }
                    .flatMap { listOf(it.title) + it.aliases }.mapNotNull { TitleAliases.exactVariants(it).firstOrNull() }.toSet()
                if (cA.all { isSeriesLikeTag(it.tag) } && cB.all { isSeriesLikeTag(it.tag) } &&
                    aliasGroup(cA).intersect(aliasGroup(cB)).isNotEmpty()) return true
                val yearsA = cA.mapNotNull(::effectiveYear)
                val yearsB = cB.mapNotNull(::effectiveYear)
                if (yearsA.isNotEmpty() && yearsB.isNotEmpty()) {
                    return yearsA.any { yA -> yearsB.any { yB -> abs(yA - yB) <= 1 } }
                }
                // Only let an undated entry join a dated edition when the bucket has a single clear edition.
                val bucketKnownYears = bucket.mapNotNull(::effectiveYear).distinct()
                val bucketSpan = if (bucketKnownYears.size > 1) bucketKnownYears.max() - bucketKnownYears.min() else 0
                val bucketDistinctIds = bucket.mapNotNull { item ->
                    item.tmdbId?.takeIf { it > 0 }?.let { "tmdb:$it" } ?: imdbId(item.imdbId)?.let { "imdb:$it" }
                }.distinct()
                if (bucketSpan > 1 || bucketDistinctIds.size > 1) {
                    return yearsA.isEmpty() && yearsB.isEmpty()
                }
                return true
            }

            // First merge items sharing external IDs, then merge compatible fuzzily matched editions.
            for (pass in 0..1) {
                for (i in bucket.indices) for (j in i + 1 until bucket.indices.last + 1) {
                    val ri = r(i); val rj = r(j)
                    if (ri == rj) continue
                    val cA = bucket.indices.filter { r(it) == ri }.map { bucket[it] }
                    val cB = bucket.indices.filter { r(it) == rj }.map { bucket[it] }
                    val shouldTry = if (pass == 0) cA.any { a -> cB.any { b -> shareExternalId(a, b) } } else true
                    if (shouldTry && clusterCompatibility(cA, cB)) {
                        p[rj] = ri
                    }
                }
            }
            bucket.indices.groupBy(::r).values.map { indices -> indices.map { bucket[it] } }
        }.let(::coalesceFilms).map(::combine)
    }

    /** Providers disagree on whether a film is a "Film" or a "Série"/"Animation" card.
     *  Merge copies that share TMDB/IMDb ID or an identical film title without conflicting IDs or distant years. */
    private fun coalesceFilms(groups: List<List<Anime>>): List<List<Anime>> {
        if (groups.size < 2) return groups
        data class Info(
            val items: List<Anime>,
            val tags: Set<String>,
            val years: Set<Int>,
            val titles: Set<String>,
            val ids: Set<String>,
            val marker: Boolean
        )
        val info = groups.map { group ->
            Info(
                items = group,
                tags = group.map { it.tag }.toSet(),
                years = group.mapNotNull(::effectiveYear).toSet(),
                titles = group.flatMap { listOf(it.title) + it.aliases }.map { identityTitle(filmTitle(it)) }.filter { it.isNotBlank() }.toSet(),
                ids = group.flatMap(::globalIdKeys).toSet(),
                marker = group.any { item -> (listOf(item.title) + item.aliases).any(::isMovieTitle) }
            )
        }
        val parents = IntArray(groups.size) { it }
        fun root(index: Int): Int = if (parents[index] == index) index else root(parents[index]).also { parents[index] = it }
        fun union(a: Int, b: Int) { parents[root(a)] = root(b) }
        fun yearsCompatible(a: Info, b: Info) =
            a.years.isEmpty() || b.years.isEmpty() || a.years.any { yA -> b.years.any { yB -> abs(yA - yB) <= 1 } }

        for (i in groups.indices) for (j in i + 1 until groups.size) {
            val a = info[i]
            val b = info[j]
            if ("Direct" in a.tags || "Direct" in b.tags || "Flux personnel" in a.tags || "Flux personnel" in b.tags) continue
            val conflicts = a.items.any { x -> b.items.any { y -> haveConflictingExternalIds(x, y) } }
            if (conflicts) continue
            val sharedId = a.ids.any { it in b.ids }
            if (!sharedId && !yearsCompatible(a, b)) continue
            val sharedTitle = a.titles.any { it in b.titles }
            val sameEdition = a.years.isNotEmpty() && b.years.isNotEmpty() &&
                a.years.any { yA -> b.years.any { yB -> abs(yA - yB) <= 1 } }
            // Also unify Animation vs Série cards describing the same series
            val crossSeriesTag = a.tags.none { it == "Film" } && b.tags.none { it == "Film" } && a.tags != b.tags && yearsCompatible(a, b)
            if (sharedId || sharedTitle && (a.marker || b.marker || (a.tags != b.tags && sameEdition) || crossSeriesTag)) {
                union(i, j)
            }
        }
        return groups.indices.groupBy(::root).values.map { indices -> indices.flatMap { groups[it] } }
    }

    private fun combine(group: List<Anime>): Anime {
        val preferredTag = when {
            group.any { it.tag == "Film" } -> "Film"
            group.any { it.tag == "Série" } -> "Série"
            else -> group.first().tag
        }
        val first = group.firstOrNull { item ->
            item.tag == preferredTag && !hasExplicitSeasonMarker(item.aliases.firstOrNull().orEmpty())
        } ?: group.firstOrNull { it.tag == preferredTag } ?: group.first()
        return first.copy(
            year = group.firstNotNullOfOrNull { it.year },
            tmdbId = group.firstNotNullOfOrNull { it.tmdbId },
            imdbId = group.firstNotNullOfOrNull { imdbId(it.imdbId) },
            popularity = group.maxOf { it.popularity },
            rating = group.maxByOrNull { it.voteCount }?.rating ?: first.rating,
            voteCount = group.maxOf { it.voteCount },
            description = group.firstNotNullOfOrNull { it.description.takeIf(String::isNotBlank) }.orEmpty(),
            genres = group.flatMap { it.genres }.distinct(),
            firstAired = preciseReleaseDate(*group.map { it.firstAired }.toTypedArray()),
            poster = first.poster.ifBlank { group.firstNotNullOfOrNull { it.poster.takeIf(String::isNotBlank) }.orEmpty() },
            aliases = group.flatMap { listOf(it.title) + it.aliases }.distinct(),
            localizedTitles = group.fold(emptyMap<String, String>()) { acc, item -> acc + item.localizedTitles },
            references = coalesceReferences(group.flatMap { it.references + MediaReference(it.provider, it.id, it.tag) })
        )
    }
}

fun AdapterMatching.decide(fiche: Anime, candidate: AdapterMatching.Candidate): AdapterMatching.Decision =
    decide(
        com.streamflixreborn.streamflix.models.StreamflixAnime(
            title = fiche.title,
            tag = fiche.tag,
            year = fiche.year,
            aliases = fiche.aliases,
            imdbId = fiche.imdbId,
            episodes = emptyList(),
            tmdbId = fiche.tmdbId
        ),
        candidate
    )
