package fr.nekotv.torrent

import fr.nekotv.VideoSource

/**
 * Filtre et trie les sources torrent par qualité selon la préférence utilisateur.
 * Garde uniquement les pistes VF/VOSTFR sélectionnées et rejette
 * les torrents explicitement sous 480p.
 */
object StreamQualityPicker {

    /**
     * Qualité minimale acceptable (480p, 720p, 1080p, 4K).
     * Retourne une valeur numérique pour comparaison.
     */
    private fun qualityRank(quality: String): Int = when (quality.uppercase()) {
        "4K", "2160P" -> 4
        "1080P" -> 3
        "720P" -> 2
        "480P" -> 1
        "360P", "240P" -> -1
        else -> 0
    }

    /**
     * Filtre les sources :
     * - Garde VF et VOSTFR
     * - Rejette toute autre langue
     * - Trie par qualité décroissante
     */
    fun filterAndRank(
        sources: List<VideoSource>,
        allowedLanguages: Set<String> = setOf("VF", "VOSTFR"),
        minQuality: String = "480P"
    ): List<VideoSource> {
        val minRank = qualityRank(minQuality)
        return sources
            .filter { it.language in allowedLanguages }
            .filter { it.seeders != 0 && !Regex("(?i)(?<![a-z])(hdcam|camrip|hdts|telesync)(?![a-z])").containsMatchIn(it.name) }
            // An unlabelled release (HDTV, DVDRip…) is kept, ranked last; only a known low resolution is rejected.
            .filter { qualityRank(it.quality).let { rank -> rank == 0 || rank >= minRank } }
            .sortedWith(compareByDescending<VideoSource> { when {
                it.seeders >= 50 -> 4
                it.seeders >= 20 -> 3
                it.seeders >= 5 -> 2
                it.seeders >= 1 -> 1
                else -> 0
            } }.thenByDescending { when (it.quality) {
                "1080p" -> 4; "720p" -> 3; "4K" -> 2; "480p" -> 1; else -> 0
            } }.thenByDescending { it.seeders })
    }

    /**
     * Vérifie si une liste de sources contient au moins une piste VF.
     * Si non, le contenu ne doit pas être proposé (règle métier : "Si parmi la liste des torrents il n'y a pas la VF n'affiche pas le torrent comme une source").
     */
    fun hasVF(sources: List<VideoSource>): Boolean {
        return sources.any { it.language == "VF" }
    }
}
