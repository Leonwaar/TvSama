package com.streamflixreborn.streamflix.models

data class StreamflixAnime(
    val title: String, 
    val tag: String, 
    val episodes: List<StreamflixEpisode>, 
    val id: String = "", 
    val poster: String = "",
    val description: String = "", 
    val year: Int? = null, 
    val genres: List<String> = emptyList(), 
    val provider: String = "",
    val banner: String = "", 
    val references: List<MediaReference> = emptyList(), 
    val imdbId: String? = null,
    val firstAired: String? = null, 
    val lastAired: String? = null, 
    val status: String? = null, 
    val seriesStatus: String? = null, 
    val endDate: String? = null, 
    val overviewSource: String? = null, 
    val metadataUrl: String? = null,
    val aliases: List<String> = emptyList(), 
    val popularity: Double = 0.0, 
    val rating: Double = 0.0, 
    val voteCount: Int = 0,
    val isLive: Boolean = false, 
    val tmdbId: Int? = null, 
    val originalLanguage: String? = null,
    val descriptions: Map<String, String> = emptyMap(),
    val localizedTitles: Map<String, String> = emptyMap()
)

data class StreamflixEpisode(
    val title: String, 
    val description: String, 
    val sources: List<StreamflixVideoSource>, 
    val id: String = "",
    val number: Int = 1, 
    val seasonNumber: Int = 1, 
    val poster: String = "", 
    val language: String = "UNKNOWN", 
    val introSeason: Int? = null, 
    val introNumber: Int? = null
)

data class MediaReference(val provider: String, val id: String, val tag: String)

data class VideoSubtitle(val url: String, val language: String = "fr", val label: String = "Français", val mimeType: String = "text/vtt")

data class StreamflixVideoSource(
    val name: String, 
    val url: String, 
    val language: String, 
    val quality: String, 
    val provider: String,
    val headers: Map<String, String> = emptyMap(), 
    val subtitles: List<VideoSubtitle> = emptyList(), 
    val mimeType: String? = null,
    val latencyMs: Long = -1, 
    val reachable: Boolean = true, 
    val serverId: String = "",
    val originalLanguage: String? = null
)
