package com.streamflixreborn.streamflix.adapters.core

import com.streamflixreborn.streamflix.models.MediaReference
import com.streamflixreborn.streamflix.models.StreamflixAnime
import com.streamflixreborn.streamflix.models.StreamflixEpisode
import com.streamflixreborn.streamflix.models.StreamflixVideoSource

/** Deterministic matching policy used before attaching a provider result to a fiche. */
object AdapterMatching {
    const val MIN_SCORE = 0.78

    data class Candidate(
        val title: String,
        val year: Int? = null,
        val type: String? = null,
        val externalId: String? = null,
    )

    data class Decision(val accepted: Boolean, val score: Double, val reason: String)

    fun decide(fiche: StreamflixAnime?, candidate: Candidate): Decision {
        if (!candidate.externalId.isNullOrBlank() && candidate.externalId == fiche?.imdbId) {
            return Decision(true, 1.0, "external-id")
        }
        val candidateAnime = StreamflixAnime(
            title = candidate.title,
            tag = candidate.type ?: "Série",
            year = candidate.year,
            episodes = emptyList()
        )
        val decision = decide(fiche = fiche, candidate = candidateAnime)
        if (candidate.type != null && fiche?.tag != null && candidate.type != fiche.tag) {
            return Decision(false, decision.score, "type-mismatch")
        }
        return decision
    }

    fun decide(fiche: StreamflixAnime?, candidate: StreamflixAnime?): Decision {
        val ficheTitles = mutableSetOf<String>()
        fiche?.title?.let { ficheTitles.add(normalize(it)) }
        fiche?.aliases?.forEach { ficheTitles.add(normalize(it)) }
        val candidateTitle = normalize(candidate?.title ?: "")
        if (candidateTitle.isBlank()) return Decision(false, 0.0, "empty-title")

        val exact = ficheTitles.any { it == candidateTitle }
        val targetNumbers = ficheTitles.flatMap { Regex("\\d+").findAll(it).map { m -> m.value } }.toSet()
        val candidateNumbers = Regex("\\d+").findAll(candidateTitle).map { it.value }.toSet()
        val numberMismatch = candidateNumbers.isNotEmpty() && !targetNumbers.containsAll(candidateNumbers)

        val similarity = ficheTitles.maxOfOrNull { jaccard(it, candidateTitle) } ?: 0.0
        val titleScore = if (exact) 1.0 else similarity
        val ficheYear = fiche?.year
        val candidateYear = candidate?.year
        val yearScore = when {
            ficheYear == null || candidateYear == null -> 1.0
            kotlin.math.abs(ficheYear - candidateYear) <= 1 -> 1.0
            else -> 0.0
        }
        val typeScore = 1.0
        val score = titleScore * 0.65 + yearScore * 0.2 + typeScore * 0.15
        val accepted = !numberMismatch && yearScore > 0.0 && typeScore > 0.0 && (exact || score >= MIN_SCORE)
        return Decision(accepted, score, when {
            numberMismatch -> "sequel-or-season-mismatch"
            !accepted && yearScore == 0.0 -> "year-mismatch"
            !accepted && typeScore == 0.0 -> "type-mismatch"
            !accepted -> "similarity-below-threshold"
            else -> "normalized-title"
        })
    }

    internal fun normalize(value: String): String = java.text.Normalizer.normalize(value.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}"), "")
        .replace(Regex("(?i)\\b(?:season|saison|vf|vostfr|vo|film|movie)\\b"), " ")
        .replace(Regex("[^\\p{L}\\p{N}]"), "")

    private fun jaccard(a: String, b: String): Double {
        if (a == b) return 1.0
        val left = a.toSet(); val right = b.toSet()
        return left.intersect(right).size.toDouble() / left.union(right).size.coerceAtLeast(1)
    }
}
