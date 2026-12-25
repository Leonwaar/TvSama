package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.extractors.Extractor
import com.streamflixreborn.streamflix.models.Video
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI

/**
 * Lecture de secours d'une page de lecteur, quand l'adaptateur d'un site ne reconnaît plus sa mise
 * en page (thème changé, lecteurs déplacés) : chaque lien vers un hébergeur vidéo que l'app sait
 * lire nativement, avec la marque de langue écrite à côté.
 *
 * Prudente : un lien sans marque prend la langue écrite dans l'adresse ou le titre de la page ; sinon
 * il n'est repris que si la page ne parle jamais de VOSTFR ni de VO (il suit alors la langue
 * habituelle du site). Un lien entouré de deux marques différentes est écarté,
 * et chaque vidéo passe encore par l'extracteur natif, le filtrage VF/VOSTFR et la vérification du
 * flux. Un lecteur web n'est jamais proposé tel quel.
 */
object PlayerPageScan {
    const val MAX_SERVERS = 12
    private val direct = Regex("(?i)\\.(m3u8|mpd|mp4)(?:[?#]|$)")
    private val vostfr = Regex("(?i)(?<![a-z])(vostfr|vost|sous[- ]titr[ée]s?)(?![a-z])")
    private val vf = Regex("(?i)(?<![a-z])(vf|vff|vfq|truefrench|version fran[cç]aise)(?![a-z])")
    private val vo = Regex("(?i)(?<![a-z])(vo|version originale)(?![a-z])")
    private val scriptUrl = Regex("""https?:\\?/\\?/[^"'\s<>\\]+(?:\\?/[^"'\s<>\\]*)*""")
    private val urlAttributes = listOf("src", "data-src", "data-lazy-src", "data-url", "data-link", "data-embed", "data-video", "data-iframe", "href", "value")

    private fun host(url: String) = runCatching { URI(url).host.orEmpty().lowercase().removePrefix("www.") }.getOrDefault("")

    /** VF, VOSTFR or VO when the text names exactly one; null when it names none or several. */
    internal fun marker(text: String): String? = listOfNotNull(
        "VOSTFR".takeIf { vostfr.containsMatchIn(text) },
        "VF".takeIf { vf.containsMatchIn(text) },
        "VO".takeIf { vo.containsMatchIn(text.replace(vostfr, " ")) },
    ).singleOrNull()

    /** A whole address, not a script template cut before its id ("…/embed-" + id). */
    internal fun complete(url: String): Boolean {
        if (url.last() in "-_=?+.&") return false
        val last = runCatching { URI(url).path.orEmpty() }.getOrDefault("").trimEnd('/').substringAfterLast('/')
        return last.length >= 5 || url.substringAfter('?', "").length >= 5
    }

    private fun named(text: String) = vostfr.containsMatchIn(text) || vf.containsMatchIn(text) || vo.containsMatchIn(text.replace(vostfr, " "))

    /** The element's own words and attributes, then its four nearest parents' (not their whole text). */
    private fun context(element: Element): String = buildString {
        var current: Element? = element
        var depth = 0
        while (current != null && depth < 5) {
            append(' ').append(current.ownText())
            current.attributes().forEach { if (it.key !in urlAttributes) append(' ').append(it.value) }
            if (named(toString())) return@buildString
            current = current.parent(); depth++
        }
    }

    fun servers(doc: Document, readable: (String) -> Boolean = { Extractor.find(it) != null || direct.containsMatchIn(it) }): List<Video.Server> {
        val own = host(doc.location())
        // The page itself often says which version it plays: "/vostfr/episode-11/", "… VF" in its title.
        val pagePath = runCatching { URI(doc.location()).path.orEmpty().replace('-', ' ').replace('/', ' ') }.getOrDefault("")
        val pageLanguage = marker(pagePath)
            ?: (if (named(pagePath)) null else marker("${doc.title()} ${doc.selectFirst("h1")?.text().orEmpty()}"))
        val pageNamesOtherVersions = vostfr.containsMatchIn(doc.text()) || vo.containsMatchIn(doc.text().replace(vostfr, " "))
        val found = linkedMapOf<String, String?>()
        fun consider(raw: String, label: String) {
            val url = raw.trim().replace("\\/", "/").replace("&amp;", "&").let { if (it.startsWith("//")) "https:$it" else it }
            if (!url.startsWith("https://") && !url.startsWith("http://")) return
            val h = host(url)
            if (h.isBlank() || (h == own && !direct.containsMatchIn(url)) || url in found || !complete(url) || !readable(url)) return
            val names = named(label)
            val language = marker(label)
            when {
                language != null -> found[url] = language
                names -> return                       // several versions around the link: ambiguous
                pageLanguage != null -> found[url] = pageLanguage
                !pageNamesOtherVersions -> found[url] = null
            }
        }
        for (element in doc.select(urlAttributes.joinToString(", ") { "[$it]" })) {
            for (key in urlAttributes) element.attr(key).takeIf(String::isNotBlank)?.let {
                val absolute = if (key == "value" || it.startsWith("//") || it.startsWith("http")) it else element.absUrl(key)
                consider(absolute, context(element))
            }
        }
        for (script in doc.select("script")) {
            val text = script.data()
            var previous = 0
            for (match in scriptUrl.findAll(text)) {
                // Only the words since the previous link name this one: "vostfr": "https://…".
                consider(match.value, text.substring(maxOf(previous, match.range.first - 80), match.range.first))
                previous = match.range.last + 1
            }
        }
        return found.entries.take(MAX_SERVERS).map { (url, language) ->
            val label = host(url).substringBeforeLast('.').substringAfterLast('.').ifBlank { host(url) }
            Video.Server(url, listOfNotNull(label.replaceFirstChar(Char::uppercase), language).joinToString(" "), url)
        }
    }
}
