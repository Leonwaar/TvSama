package com.streamflixreborn.streamflix.database.entities

data class DownloadJob(
    val id: String,
    val contentId: String,
    val type: String,
    val title: String,
    val quality: String,
    val language: String,
    val subtitles: String,
    val source: String,
    val status: String,
    val progress: Int,
    val speed: String,
    val error: String?,
    val attempts: Int,
    val localPath: String?,
    val priority: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val magnetUri: String? = null,
    val fileIndex: Int = -1,
    /** Card shown in Téléchargements: the film or series, its poster, and the episode. */
    val showTitle: String = "",
    val poster: String = "",
    val season: Int = 0,
    val episode: Int = 0,
    /** Bytes on disk (or expected total while downloading). */
    val sizeBytes: Long = 0,
)
