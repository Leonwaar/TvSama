package fr.nekotv

/** Keep the viewer's chosen player for the next episode: same provider, same server and
 *  therefore the same subtitle/quality behaviour. Falls back to the ranked list. */
internal fun choosePlaybackSource(sources: List<VideoSource>, preferred: VideoSource?, language: String? = null): VideoSource? {
    if (sources.isEmpty()) return null
    val wanted = language?.takeIf { it.isNotBlank() }
    val usable = sources.filter { wanted == null || it.language == wanted }
    if (usable.isEmpty()) return null
    val validPreference = preferred?.takeUnless { it.provider == "Torrentio" && it.seeders < 5 }
    if (validPreference == null) {
        // Prefer a verified HD stream; 4K stays below 720p on small projectors.
        fun quality(source: VideoSource) = when {
            source.quality.contains("1080", true) -> 4
            source.quality.contains("720", true) -> 3
            source.quality.contains("4K", true) || source.quality.contains("2160", true) -> 2
            source.quality.contains("480", true) -> 1
            else -> 0
        }
        fun score(source: VideoSource): Int = quality(source) * 10 + if (source.provider == "Torrentio") when {
            source.seeders >= 50 -> 15
            source.seeders >= 20 -> 10
            source.seeders >= 5 -> 5
            source.seeders >= 1 -> -15
            else -> -20
        } else if (source.latencyMs >= 0) 20 else 10
        return usable.sortedWith(
            compareBy<VideoSource> { !it.reachable }
                .thenByDescending(::score)
                .thenBy { it.latencyMs.takeIf { latency -> latency >= 0 } ?: Long.MAX_VALUE }
        ).firstOrNull()
    }
    return usable.firstOrNull { it.url == validPreference.url }
        // Same torrent (a season pack): the kept session and its preloaded start serve it at once.
        ?: sameTorrent(usable, validPreference)
        ?: usable.firstOrNull {
            it.provider == validPreference.provider && it.name == validPreference.name &&
                it.serverId == validPreference.serverId && it.quality == validPreference.quality
        }
        ?: usable.firstOrNull { it.provider == validPreference.provider && it.name == validPreference.name }
        ?: usable.firstOrNull { it.provider == validPreference.provider }
        ?: usable.firstOrNull()
}

private fun sameTorrent(sources: List<VideoSource>, preferred: VideoSource): VideoSource? {
    if (preferred.mimeType != "application/x-bittorrent") return null
    val hash = fr.nekotv.torrent.TorrentKeeper.infoHash(preferred.url) ?: return null
    return sources.firstOrNull { it.mimeType == "application/x-bittorrent" && fr.nekotv.torrent.TorrentKeeper.infoHash(it.url) == hash }
}
