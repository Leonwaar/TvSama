package androidx.media3.common

import android.net.Uri

/** Élément de lecture (adresse, type, sous-titres), comme Media3. */
class MediaItem private constructor(val uri: Uri?, val mimeType: String?, val subtitleConfigurations: List<SubtitleConfiguration>) {
    class SubtitleConfiguration private constructor(val uri: Uri, val mimeType: String?, val language: String?, val label: String?, val selectionFlags: Int) {
        class Builder(private val uri: Uri) {
            private var mimeType: String? = null; private var language: String? = null; private var label: String? = null; private var flags = 0
            fun setMimeType(value: String?) = apply { mimeType = value }
            fun setLanguage(value: String?) = apply { language = value }
            fun setLabel(value: String?) = apply { label = value }
            fun setSelectionFlags(value: Int) = apply { flags = value }
            fun build() = SubtitleConfiguration(uri, mimeType, language, label, flags)
        }
    }
    class Builder {
        private var uri: Uri? = null; private var mimeType: String? = null; private var subtitles: List<SubtitleConfiguration> = emptyList()
        fun setUri(value: Uri?) = apply { uri = value }
        fun setUri(value: String?) = apply { uri = value?.let(Uri::parse) }
        fun setMimeType(value: String?) = apply { mimeType = value }
        fun setSubtitleConfigurations(value: List<SubtitleConfiguration>) = apply { subtitles = value }
        fun build() = MediaItem(uri, mimeType, subtitles)
    }
    companion object { @JvmStatic fun fromUri(uri: String) = Builder().setUri(uri).build() }
}
