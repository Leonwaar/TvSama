package fr.nekotv

import com.streamflixreborn.streamflix.models.StreamflixAnime
import kotlin.math.abs

object AdapterMatching {
    data class Candidate(
        val title: String,
        val year: Int? = null,
        val tag: String = "",
        val imdbId: String? = null,
        val tmdbId: Int? = null,
    )

    data class Decision(
        val accepted: Boolean,
        val reason: String = "",
    )

    fun decide(fiche: StreamflixAnime, candidate: Candidate): Decision {
        val ficheTmdb = fiche.tmdbId?.takeIf { it > 0 }
        val candTmdb = candidate.tmdbId?.takeIf { it > 0 }
        if (ficheTmdb != null && candTmdb != null) {
            return if (ficheTmdb == candTmdb) Decision(true, "external-id")
            else Decision(false, "external-id-mismatch")
        }
        val ficheImdb = CatalogIdentity.imdbId(fiche.imdbId)
        val candImdb = CatalogIdentity.imdbId(candidate.imdbId)
        if (ficheImdb != null && candImdb != null) {
            return if (ficheImdb == candImdb) Decision(true, "external-id")
            else Decision(false, "external-id-mismatch")
        }
        if (candidate.tag.isNotBlank() && fiche.tag.isNotBlank() && candidate.tag != fiche.tag) {
            return Decision(false, "type-mismatch")
        }
        val ficheYear = fiche.year ?: (listOf(fiche.title) + fiche.aliases).firstNotNullOfOrNull(CatalogIdentity::titleYear)
        val candYear = candidate.year ?: CatalogIdentity.titleYear(candidate.title)
        val isSeries = fiche.tag == "Série" || candidate.tag == "Série"
        if (!isSeries && ficheYear != null && candYear != null && abs(ficheYear - candYear) > 1) {
            return Decision(false, "year-mismatch")
        }
        if (isSeries && ficheYear != null && candYear != null && (candYear < ficheYear - 1 || candYear > ficheYear + 15)) {
            return Decision(false, "year-mismatch")
        }
        val expected = (listOf(fiche.title) + fiche.aliases)
            .map(CatalogIdentity::identityTitle)
            .filter(String::isNotBlank)
            .toSet()
        val actual = CatalogIdentity.identityTitle(candidate.title)
        return if (actual.isNotBlank() && actual in expected) {
            Decision(true, "title")
        } else {
            Decision(false, "title-mismatch")
        }
    }
}
