package fr.nekotv.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class StremioManifestParserTest {
    @Test
    fun `movie torrent must name the requested film`() {
        val film = fr.nekotv.Anime("Inception", "Film", emptyList(), "inception")
        assertEquals(true, StremioManifestParser.matchesMovieRelease(film, "Inception.2010.TRUEFRENCH.1080p"))
        assertEquals(false, StremioManifestParser.matchesMovieRelease(film, "Profanation DVDRIP FRENCH 2010"))
    }

    @Test
    fun `rejects a different film in the same franchise`() {
        val film = fr.nekotv.Anime("Back to the Future", "Film", emptyList(), "bttf", "", imdbId = "tt0088763")
        val rejects = { title: String -> StremioManifestParser.conflictsWithFilmPart(film, title) }
        assertEquals(true, rejects("Retour vers le futur III True French"))
        assertEquals(true, rejects("Back.to.the.Future.Part.II.1080p"))
        assertEquals(false, rejects("Retour vers le futur I 1985 VFF"))
        assertEquals(false, rejects("Retour vers le futur Trilogie\nRetour vers le futur I.mkv"))
    }
    @Test
    fun `rejects a different series file published under the requested episode`() {
        val series = fr.nekotv.Anime("The Walking Dead", "Série", emptyList(), "twd", "", imdbId = "tt1520211")
        val rejects = { title: String -> StremioManifestParser.conflictsWithSeriesTitle(series, title) }
        assertEquals(true, rejects("The Flemish Bandits Saison 1 FRENCH HDTV\nThieves.of.the.Wood.S01E01.FRENCH.avi"))
        assertEquals(false, rejects("The Walking Dead Saison 1 FRENCH HDTV\nThe.Walking.Dead.S01E01.avi"))
        assertEquals(false, rejects("The Walking Dead Saison 1 FRENCH HDTV\nDF1.01.avi"))
        assertEquals(false, rejects("The Walking Dead Saison 1 FRENCH HDTV\nTWD.S01E01.avi"))
    }
    @Test
    fun `Cinemeta ignores homonyms from a different year`() {
        val anime = fr.nekotv.Anime("Dune", "Film", emptyList(), "dune", "", year = 2021)
        val candidates = com.google.gson.JsonParser.parseString(
            """[{"name":"Dune","year":1984,"id":"tt0087182"},{"name":"Dune","releaseInfo":"2021","id":"tt1160419"}]"""
        ).asJsonArray.map { it.asJsonObject }
        assertEquals("tt1160419", StremioManifestParser.selectCinemetaId(anime, candidates))
        assertEquals(null, StremioManifestParser.selectCinemetaId(anime.copy(year = null), candidates))
    }

    @Test
    fun `test parseManifest parses valid JSON correctly`() {
        val json = """
            {
                "streams": [
                    {
                        "title": "Torrent [1080p] [VF]",
                        "infoHash": "hash123",
                        "behaviorHints": { "filename": "movie.mkv" }
                    },
                    {
                        "title": "Torrent [720p] [Original]",
                        "infoHash": "hash456"
                    }
                ]
            }
        """.trimIndent()

        val parser = StremioManifestParser(null)
        val sources = parser.parseManifest(json)

        assertEquals(1, sources.size)
        assertEquals("VF", sources[0].language)
        assertEquals("1080p", sources[0].quality)
        assertEquals(true, sources[0].url.contains("tr=udp://tracker.opentrackr.org:1337/announce"))
    }

    @Test
    fun `test parseManifest rejects unknown language`() {
        val json = """
            {
                "streams": [
                    {
                        "title": "Torrent [1080p] [EN]",
                        "infoHash": "hash123"
                    }
                ]
            }
        """.trimIndent()

        val parser = StremioManifestParser(null)
        val sources = parser.parseManifest(json)

        assertEquals(0, sources.size)
    }

    @Test
    fun `test parseManifest handles empty streams`() {
        val json = """{"streams": []}"""

        val parser = StremioManifestParser(null)
        val sources = parser.parseManifest(json)

        assertEquals(0, sources.size)
    }

    @Test
    fun `test parseManifest handles invalid JSON`() {
        val parser = StremioManifestParser(null)
        val sources = parser.parseManifest("not json")

        assertEquals(0, sources.size)
    }

    @Test
    fun `test detectLanguage`() {
        val parser = StremioManifestParser(null)
        // VF
        assertEquals(listOf("VF"), parser.parseManifest("""{"streams":[{"title":"Movie VF","infoHash":"abc"}]}""").map { it.language }.toList())
        // VOSTFR
        assertEquals(listOf("VOSTFR"), parser.parseManifest("""{"streams":[{"title":"Movie VOSTFR","infoHash":"abc"}]}""").map { it.language }.toList())
        // VO without French subtitles must not appear.
        assertEquals(emptyList<String>(), parser.parseManifest("""{"streams":[{"title":"Movie Original","infoHash":"abc"}]}""").map { it.language }.toList())
        // Unknown rejected
        assertEquals(emptyList<String>(), parser.parseManifest("""{"streams":[{"title":"Movie EN","infoHash":"abc"}]}""").map { it.language }.toList())
        assertEquals(emptyList<String>(), parser.parseManifest("""{"streams":[{"title":"Movie Multi Subs / 🇬🇧 / 🇫🇷","infoHash":"abc"}]}""").map { it.language }.toList())
        assertEquals("VOSTFR", parser.parseManifest("""{"streams":[{"title":"Film.FRENCH.FANSUB.1080p","infoHash":"abc"}]}""").single().language)
        assertEquals(emptyList<String>(), parser.parseManifest("""{"streams":[{"title":"Film.English.1080p\nSub FR","infoHash":"abc"}]}""").map { it.language })
    }

    @Test
    fun `VO torrent is only a candidate when subtitle matching is requested`() {
        val json = """{"streams":[{"title":"Movie Original 1080p","infoHash":"abc"}]}"""
        val parser = StremioManifestParser(null)
        assertTrue(parser.parseManifest(json).isEmpty())
        assertEquals("VO", parser.parseManifest(json, includeVo = true).single().language)
    }

    @Test fun `torrentio seed count is retained for playback ranking`() {
        val source = StremioManifestParser(null).parseManifest("""{"streams":[{"title":"Film.FRENCH.1080p\n👤 57 💾 7 GB","infoHash":"abc"}]}""").single()
        assertEquals(57, source.seeders)
    }
}

/** Real Torrentio titles for "The Disastrous Life of Saiki K." (2026-12-17). */
class TorrentioSaikiLanguageTest {
    private fun stream(title: String, hash: String) =
        """{"title":${com.google.gson.Gson().toJson(title)},"infoHash":"$hash","fileIdx":0}"""
    private val erai = "[Erai-raws] Saiki Kusuo no Psi Nan - 01 ~ 24 [1080p][Multiple Subtitle]\n[Erai-raws] Saiki Kusuo no Psi Nan - 01 [1080p][Multiple Subtitle].mkv\n👤 11 💾 187.31 MB ⚙️ NyaaSi\nMulti Subs / 🇬🇧 / 🇮🇹 / 🇫🇷 / 🇩🇪"
    private val dragster = "[DragsterPS] The Disastrous Life of Saiki K. - Reawakened S01 [1080p] [Multi-Audio] [Multi-Subs]\n[DragsterPS] The Disastrous Life of Saiki K. - Reawakened S01E01 [1080p] [Multi-Audio] [Multi-Subs] [F2A7D388].mkv\n👤 45 💾 577.48 MB ⚙️ NyaaSi\nDubbed / Multi Audio / Multi Subs"
    private val dual = "[DB] Saiki Kusuo no Ψ-nan [Dual Audio 10bit BD1080p][HEVC-x265]\n[DB]Saiki_-_01.mkv\n👤 164 💾 335 MB ⚙️ 1337x\nDubbed / Dual Audio / 🇬🇧"

    @org.junit.Before fun reset() = TorrentTrackVerdicts.clearForTests()

    @Test fun `French subtitles published by Torrentio make a VOSTFR release`() {
        val source = StremioManifestParser(null).parseManifest("""{"streams":[${stream(erai, "aa11")}]}""").single()
        assertEquals("VOSTFR", source.language)
        assertEquals(erai, source.name)
    }

    @Test fun `multi audio without languages is a French candidate to confirm`() {
        val source = StremioManifestParser(null).parseManifest("""{"streams":[${stream(dragster, "bb22")}]}""").single()
        assertEquals("VF", source.language)
        assertTrue(source.name.endsWith(UNVERIFIED_FRENCH_AUDIO))
        assertEquals("Reawakened · 1080p · 45 pairs · VF", fr.nekotv.sourceLabel(source, "VF", "Reawakened"))
    }

    @Test fun `dual audio with only an English flag is never VF`() {
        assertTrue(StremioManifestParser(null).parseManifest("""{"streams":[${stream(dual, "cc33")}]}""").none { it.language == "VF" })
    }

    @Test fun `recorded tracks confirm or rule out the French version`() {
        // Reawakened pack: French dub + French subtitles (verified from the MKV header).
        TorrentTrackVerdicts.record("BB22", listOf("eng", "fre", "jpn"), listOf("fre", "eng"))
        val confirmed = StremioManifestParser(null).parseManifest("""{"streams":[${stream(dragster, "bb22")}]}""")
        assertEquals(listOf("VF", "VOSTFR"), confirmed.map { it.language })
        assertTrue(confirmed.none { it.name.endsWith(UNVERIFIED_FRENCH_AUDIO) })
        // Season 1 pack: English + Japanese audio, French subtitles only.
        TorrentTrackVerdicts.record("dd44", listOf("eng", "jpn"), listOf("fre"))
        val subtitled = StremioManifestParser(null).parseManifest("""{"streams":[${stream(dragster, "dd44")}]}""")
        assertEquals(listOf("VOSTFR"), subtitled.map { it.language })
    }

    @Test fun `info hash is read from a magnet`() {
        assertEquals("4609705fa980cb0bcbb63d332b95c64d3d160951",
            TorrentTrackVerdicts.infoHash("magnet:?xt=urn:btih:4609705FA980CB0BCBB63D332B95C64D3D160951&tr=udp://x"))
    }
}

class CinemetaLocalizedTitleTest {
    private fun meta(id: String, name: String, year: String) =
        com.google.gson.JsonParser.parseString("""{"id":"$id","name":"$name","releaseInfo":"$year"}""").asJsonObject

    @Test fun `a single same-year answer for a localized title is accepted`() {
        val card = fr.nekotv.Anime("Saiki Kusuo no Ψ Nan : Le retour", "Série", emptyList(), "97009", year = 2019)
        assertEquals("tt11163352", StremioManifestParser.singleSameYear(card,
            listOf(meta("tt11163352", "The Disastrous Life of Saiki K.: Reawakened", "2019"))))
    }

    @Test fun `several answers or another year stay unresolved`() {
        val card = fr.nekotv.Anime("Saiki Kusuo no Ψ Nan : Le retour", "Série", emptyList(), "97009", year = 2019)
        assertEquals(null, StremioManifestParser.singleSameYear(card, listOf(meta("tt6354518", "The Disastrous Life of Saiki K.", "2016"))))
        assertEquals(null, StremioManifestParser.singleSameYear(card, listOf(
            meta("tt11163352", "Reawakened", "2019"), meta("tt1", "Other", "2019"))))
    }
}

class TmdbImdbLinkTest {
    @Test fun `the IMDb title is read from the public TMDb page`() {
        val html = """<a class="social_link" href="https://www.imdb.com/title/tt11163352/" title="Visiter IMDb">"""
        assertEquals("tt11163352", StremioManifestParser.imdbFromTmdbPage(html))
        assertEquals(null, StremioManifestParser.imdbFromTmdbPage("<html>no link</html>"))
    }
}

class LocalizedSeriesTitleTest {
    private val release = "[DragsterPS] The Disastrous Life of Saiki K. - Reawakened S01 [1080p] [Multi-Audio] [Multi-Subs]\n" +
        "[DragsterPS] The Disastrous Life of Saiki K. - Reawakened S01E01 [1080p] [Multi-Audio] [Multi-Subs] [F2A7D388].mkv\n👤 45"

    @Test fun `a localized card rejects an English release until the IMDb name is known`() {
        val card = fr.nekotv.Anime("Saiki Kusuo no Ψ Nan : Le retour", "Série", emptyList(), "97009", tmdbId = 97009)
        assertTrue(StremioManifestParser.conflictsWithSeriesTitle(card, release))
        val named = card.copy(aliases = listOf("The Disastrous Life of Saiki K.: Reawakened"))
        assertEquals(false, StremioManifestParser.conflictsWithSeriesTitle(named, release))
    }
}

class WikidataImdbTest {
    @Test fun `Wikidata maps the TMDb series id to a single IMDb title`() {
        val json = """{"head":{"vars":["imdb"]},"results":{"bindings":[{"imdb":{"type":"literal","value":"tt11163352"}}]}}"""
        assertEquals("tt11163352", StremioManifestParser.imdbFromWikidata(json))
        assertEquals(null, StremioManifestParser.imdbFromWikidata("""{"results":{"bindings":[]}}"""))
        assertEquals(null, StremioManifestParser.imdbFromWikidata("<html>502</html>"))
    }
}

class CinemetaUndatedTitleTest {
    private fun meta(id: String, name: String, year: String) =
        com.google.gson.JsonParser.parseString("""{"id":"$id","name":"$name","releaseInfo":"$year"}""").asJsonObject

    @Test fun `an undated specific title accepts a single answer, a short one does not`() {
        val reawakened = listOf(meta("tt11163352", "The Disastrous Life of Saiki K.: Reawakened", "2019"))
        assertEquals("tt11163352", StremioManifestParser.singleSameYear(
            fr.nekotv.Anime("Saiki Kusuo no Ψ-nan: Shidou-hen", "Série", emptyList(), "x"), reawakened))
        assertEquals(null, StremioManifestParser.singleSameYear(fr.nekotv.Anime("Saiki", "Série", emptyList(), "x"), reawakened))
    }

    @Test fun aReleaseOfAnotherSeriesOfTheSameNameIsRejected() {
        val other = { release: String -> StremioManifestParser.conflictsWithSeriesEdition(release, 2005, 2005, "Doctor Who") }
        assertTrue("la série 2024 rangée sous celle de 2005", other("Doctor Who S01E01 (2024) Space Babies (1080p soft English subtitles)\n👤 12"))
        assertTrue("la série classique de 1963", other("Doctor Who Season 1 [ DVDRip Where Available ]\nDoctor Who 1963 - 01x01 - 100,000 BC 2 - The Cave of Skulls.avi"))
        assertFalse(other("Doctor.Who.2005.S01.Multi.1080p.BluRay.DTS.H.264-IMPERIUM\nDoctor.Who.2005.S01E01.Multi.1080p.BluRay.mkv"))
        assertFalse(other("Doctor Who Saison 1 FRENCH HDTV\nDr Who S01E01 Rose.avi"))
        assertFalse("une intégrale compte par sa première année", other("Doctor Who (2005) Seasons 1-13 2005-2022 1080p"))
        assertFalse("sans année de série connue, rien n'est écarté", StremioManifestParser.conflictsWithSeriesEdition("Doctor Who (1963) S01", null, null, "Doctor Who"))
        assertFalse("une année du titre lui-même", StremioManifestParser.conflictsWithSeriesEdition("1923 S01E01 1080p", 2022, 2022, "1923"))
    }
}
