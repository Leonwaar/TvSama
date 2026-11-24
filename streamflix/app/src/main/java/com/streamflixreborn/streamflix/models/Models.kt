package com.streamflixreborn.streamflix.models

import com.streamflixreborn.streamflix.adapters.AppAdapter
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

data class Genre(
    val id: String,
    val name: String,
)

data class Category(
    val name: String,
    val list: List<AppAdapter.Item>,
)

data class Movie(
    val id: String,
    var title: String,
    val overview: String? = null,
    val released: Calendar? = null,
    val runtime: Int? = null,
    val trailer: String? = null,
    val quality: String? = null,
    val rating: Double? = null,
    val poster: String? = null,
    val banner: String? = null,
    val imdbId: String? = null,
    val genres: List<Genre> = emptyList(),
) : AppAdapter.Item {
    constructor(id: String, title: String, released: String?) : this(
        id = id,
        title = title,
        released = parseDate(released),
    )

    companion object {
        private fun parseDate(raw: String?): Calendar? {
            if (raw.isNullOrBlank()) return null
            val formats = listOf("yyyy-MM-dd", "yyyy")
            for (pattern in formats) {
                val parsed = runCatching { SimpleDateFormat(pattern, Locale.ROOT).parse(raw.trim()) }.getOrNull()
                if (parsed != null) {
                    return Calendar.getInstance().apply { time = parsed }
                }
            }
            return null
        }
    }
}

data class TvShow(
    val id: String,
    var title: String,
    val overview: String? = null,
    val released: Calendar? = null,
    val runtime: Int? = null,
    val trailer: String? = null,
    val quality: String? = null,
    val rating: Double? = null,
    val poster: String? = null,
    val banner: String? = null,
    val imdbId: String? = null,
    val genres: List<Genre> = emptyList(),
    val seasons: List<Season> = emptyList(),
) : AppAdapter.Item

data class Season(
    val id: String,
    val number: Int,
    val title: String? = null,
    val poster: String? = null,
    val episodes: List<Episode> = emptyList(),
)

data class Episode(
    val id: String,
    val number: Int,
    val title: String? = null,
    val released: Calendar? = null,
    val poster: String? = null,
    val overview: String? = null,
    val tvShow: TvShow? = null,
    val season: Season? = null,
) : AppAdapter.Item

data class StreamflixAnime(
    val title: String,
    val tag: String,
    val year: Int? = null,
    val aliases: List<String> = emptyList(),
    val imdbId: String? = null,
    val episodes: List<Episode> = emptyList(),
    val tmdbId: Int? = null,
)

data class Video(
    val source: String,
    val subtitles: List<Subtitle> = emptyList(),
    val headers: Map<String, String>? = null,
    val type: String? = null,
) {
    data class Subtitle(
        val label: String,
        val file: String,
        val default: Boolean = false,
    )

    data class Server(
        val id: String,
        val name: String,
        val src: String = "",
    )

    sealed class Type {
        data class Movie(
            val id: String,
            val title: String,
            val releaseDate: String? = null,
            val poster: String? = null,
            val imdbId: String? = null,
        ) : Type()

        data class Episode(
            val id: String,
            val number: Int,
            val title: String? = null,
            val poster: String? = null,
            val overview: String? = null,
            val tvShow: TvShow,
            val season: Season,
        ) : Type() {
            data class TvShow(
                val id: String,
                val title: String,
                val poster: String? = null,
                val banner: String? = null,
                val releaseDate: String? = null,
                val imdbId: String? = null,
            )

            data class Season(
                val number: Int,
                val title: String? = null,
            )
        }
    }
}
