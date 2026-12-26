package fr.nekotv.torrent

import fr.nekotv.VideoSource

/**
 * Filtre et classe les sources torrent.
 *
 * Garde la version demandée (VF/VOSTFR), écarte les copies filmées en salle, les résolutions
 * connues sous le minimum et les torrents sans aucune source. Le classement ne suit plus seulement
 * le nombre de sources publié : chaque torrent est comparé au débit qu'il faut pour le lire sans
 * attendre (taille du fichier ÷ durée), avec ce que l'essaim et la connexion peuvent donner. La
 * meilleure qualité tenable passe en tête ; sur une connexion légère, c'est une version plus
 * légère qui démarre vite plutôt qu'un 1080p qui s'arrête toutes les minutes.
 */
object StreamQualityPicker {
    /** Débit moyen qu'apporte une source d'un torrent public (octets/s), et un client en cours. */
    internal const val PER_SEEDER = 250_000L
    internal const val PER_LEECHER = 40_000L
    /** Sources supposées quand ni l'extension ni les trackers n'en donnent le nombre. */
    private const val UNKNOWN_SEEDERS = 5
    const val EPISODE_SECONDS = 45 * 60
    const val FILM_SECONDS = 110 * 60
    const val ANIME_EPISODE_SECONDS = 24 * 60

    private fun qualityRank(quality: String): Int = when (quality.uppercase()) {
        "4K", "2160P" -> 4
        "1080P" -> 3
        "720P" -> 2
        "480P" -> 1
        "360P", "240P" -> -1
        else -> 0
    }

    /** Ordre de préférence à débit tenable : le 4K vient après le 1080p (décodage des projecteurs). */
    private fun preference(quality: String): Int = when (quality) {
        "1080p" -> 4; "720p" -> 3; "4K" -> 2; "480p" -> 1; else -> 0
    }

    /** Débit d'une vidéo de cette qualité quand la taille n'est pas publiée (octets/s). */
    private fun nominalRate(quality: String): Long = when (quality) {
        "4K" -> 3_000_000L; "1080p" -> 1_000_000L; "720p" -> 500_000L; else -> 250_000L
    }

    /** Débit nécessaire pour lire le fichier au rythme de la vidéo (octets/s). */
    internal fun neededRate(source: VideoSource, runtimeSeconds: Int): Long =
        if (source.sizeBytes > 0) source.sizeBytes / runtimeSeconds.coerceAtLeast(60) else nominalRate(source.quality)

    /** Ce que l'essaim peut envoyer, borné par la connexion (octets/s). */
    internal fun expectedRate(source: VideoSource, connectionBytesPerSecond: Long): Long {
        val seeders = if (source.seeders < 0) UNKNOWN_SEEDERS else source.seeders
        val swarm = seeders * PER_SEEDER + source.leechers.coerceAtLeast(0) * PER_LEECHER
        return minOf(swarm, connectionBytesPerSecond)
    }

    /**
     * 3 confortable, 2 suffisant, 1 juste (quelques pauses), 0 improbable. Une seule source reste
     * « juste » quel que soit son débit : si cette machine s'éteint ou ne répond pas, rien n'arrive.
     */
    internal fun fit(source: VideoSource, connectionBytesPerSecond: Long, runtimeSeconds: Int): Int {
        val ratio = expectedRate(source, connectionBytesPerSecond).toDouble() / neededRate(source, runtimeSeconds)
        val fit = when {
            ratio >= 1.6 -> 3
            ratio >= 1.1 -> 2
            ratio >= 0.7 -> 1
            else -> 0
        }
        return if (source.seeders in 0..1) minOf(fit, 1) else fit
    }

    /** Aucune source : rien ne garantit que le fichier entier existe encore quelque part. */
    internal fun isDead(source: VideoSource) = source.seeders == 0 && source.leechers < 3

    fun filterAndRank(
        sources: List<VideoSource>,
        allowedLanguages: Set<String> = setOf("VF", "VOSTFR"),
        minQuality: String = "480P",
        connectionBytesPerSecond: Long = TorrentBandwidth.DEFAULT_BYTES_PER_SECOND,
        runtimeSeconds: Int = EPISODE_SECONDS
    ): List<VideoSource> {
        val minRank = qualityRank(minQuality)
        return sources
            .filter { it.language in allowedLanguages }
            .filter { !isDead(it) && !Regex("(?i)(?<![a-z])(hdcam|camrip|hdts|telesync)(?![a-z])").containsMatchIn(it.name) }
            // An unlabelled release (HDTV, DVDRip…) is kept; only a known low resolution is rejected.
            .filter { qualityRank(it.quality).let { rank -> rank == 0 || rank >= minRank } }
            .map { it.copy(playability = fit(it, connectionBytesPerSecond, runtimeSeconds)) }
            // Tenable (2 et 3) : la meilleure qualité d'abord. Sinon : celui qui a le plus de chances de passer.
            .sortedWith(compareByDescending<VideoSource> { minOf(it.playability, 2) }
                .thenByDescending { if (it.playability >= 2) preference(it.quality) else 0 }
                .thenByDescending { expectedRate(it, connectionBytesPerSecond).toDouble() / neededRate(it, runtimeSeconds) }
                .thenByDescending { it.seeders })
    }

    /** Durée supposée de la vidéo, pour comparer la taille d'un fichier au débit. */
    fun runtimeSeconds(tag: String, genres: List<String>): Int = when {
        tag == "Film" -> FILM_SECONDS
        genres.any { it.contains("anim", ignoreCase = true) } -> ANIME_EPISODE_SECONDS
        else -> EPISODE_SECONDS
    }

    /**
     * Vérifie si une liste de sources contient au moins une piste VF.
     * Si non, le contenu ne doit pas être proposé (règle métier : "Si parmi la liste des torrents il n'y a pas la VF n'affiche pas le torrent comme une source").
     */
    fun hasVF(sources: List<VideoSource>): Boolean {
        return sources.any { it.language == "VF" }
    }
}
