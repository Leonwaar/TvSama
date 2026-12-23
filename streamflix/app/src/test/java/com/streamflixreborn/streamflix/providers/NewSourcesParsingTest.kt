package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.models.Video
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class NewSourcesParsingTest {
    @Test fun mushokuSpecialDoesNotShiftTheWholeSeasonOrTheFollowingEpisode() {
        val page = Jsoup.parse("""<script>resetListe(); finirListe(1);</script>
          <script>/* resetListe(); finirListe(99); */ resetListe(); creerListe(1, 23);newSP("SP");finirListe(24);</script>""")
        val numbers = AnimeSamaProvider.episodeNumbers(page, 25)
        assertEquals((1..23).toList(), numbers.take(23))
        assertNull(numbers[23])
        assertEquals(24, numbers[24])
        assertEquals(listOf(13,14,15), AnimeSamaProvider.episodeNumbers(Jsoup.parse("<script>resetListe();finirListe(13);</script>"),3))
    }

    @Test fun voeFollowsOnlyAnExplicitRedirectForTheSameVideo() {
        val doc = Jsoup.parse("""<script src="https://ads.example/a.js"></script>
          <script>window.location.href = 'https://ads.example/'; window.location.href = 'https://next.example/e/video';</script>""", "https://voe.sx/e/video")
        assertEquals("https://next.example/e/video", com.streamflixreborn.streamflix.extractors.VoeSources.redirect(doc))
        assertNull(com.streamflixreborn.streamflix.extractors.VoeSources.redirect(Jsoup.parse("<script src='https://ads.example/e/video'></script>", doc.baseUri())))
    }

    @Test fun vostfreeKeepsEpisodeAndLanguageIdentityAndRejectsScripts() {
        val page = Jsoup.parse("""<h1>Naruto FRENCH</h1><select class="new_player_selector">
          <option value="buttons_1">Episode 01</option><option value="buttons_2">Episode 02</option></select>
          <div id="buttons_1"><div id="player_1" class="new_player_sibnet">Sibnet</div><div id="player_3">Pub</div></div>
          <div id="buttons_2"><div id="player_2" class="new_player_uqload">Uqload</div></div>
          <div id="content_player_1">1234</div><div id="content_player_2">other</div>
          <div id="content_player_3">javascript:alert(1)</div>""", "https://vostfree.ws/836-naruto.html")
        assertEquals(listOf(1, 2), VostfreeProvider.episodes(page).map { it.number })
        assertTrue(VostfreeProvider.episodes(page).all { it.title!!.endsWith("VF") })
        assertEquals("https://video.sibnet.ru/shell.php?videoid=1234", VostfreeProvider.servers(page, "buttons_1").single().src)
        assertEquals("https://uqload.io/embed-other.html", VostfreeProvider.servers(page, "buttons_2").single().src)
        assertTrue(VostfreeProvider.servers(page, "buttons_3").isEmpty())
    }
    @Test fun vostfreeCatalogueSeparatesMoviesAndSeries() {
        val page = Jsoup.parse("""<div class="search-result"><div class="title"><a href="/123-naruto.html">Naruto FRENCH</a></div></div>
          <div class="search-result"><div class="title"><a href="/456-film.html">Naruto le film VOSTFR</a></div><a href="/films-vf-vostfr/">Films</a></div>""", "https://vostfree.ws/")
        val cards = VostfreeProvider.catalogue(page)
        assertEquals("Naruto", (cards.first() as com.streamflixreborn.streamflix.models.TvShow).title)
        assertTrue(cards.last() is com.streamflixreborn.streamflix.models.Movie)
        assertTrue(SourceAddressValidation.compatible("Vostfree", page))
    }
    @Test fun challengeFramesRemainAllowedWithoutOpeningLocalOrScriptUrls() {
        listOf("about:blank", "about:srcdoc", "https://challenges.cloudflare.com/turnstile/").forEach {
            assertTrue(it, com.streamflixreborn.streamflix.utils.SourceWebSession.allowsNavigation(it))
        }
        listOf("file:///etc/passwd", "javascript:alert(1)", "intent://app", "https:").forEach {
            assertFalse(it, com.streamflixreborn.streamflix.utils.SourceWebSession.allowsNavigation(it))
        }
    }

    @Test fun animeSamaUsesPublishedLanguageLinksAndVersionedEpisodeScript() {
        val page = Jsoup.parse("""<script src="episodes.js?filever=1780"></script>
            <a id="switchVOSTFR" href="../vostfr">VOSTFR</a><a id="switchVF" href="../vf">VF</a>
            <a id="switchVA" href="../va">VA</a>""", "https://anime-sama.to/catalogue/classroom/saison1/vostfr/")
        assertEquals("https://anime-sama.to/catalogue/classroom/saison1/vostfr/episodes.js?filever=1780", AnimeSamaProvider.episodeScript(page))
        assertEquals(listOf("https://anime-sama.to/catalogue/classroom/saison1/vostfr/", "https://anime-sama.to/catalogue/classroom/saison1/vf/"), AnimeSamaProvider.languagePages(page))
    }
    @Test fun animeSamaDoesNotMixRecutEpisodesWithTheOriginalNumbering() {
        val page = Jsoup.parse("""<script>panneauAnime("Avec Fillers", "saison1/vostfr");
            panneauAnime("Sans Fillers", "saison1hs/vostfr"); panneauAnime("Kai", "kai/vostfr");</script>""",
            "https://anime-sama.to/catalogue/naruto/")
        assertEquals(listOf("https://anime-sama.to/catalogue/naruto/saison1/vostfr/"), AnimeSamaProvider.seasons(page).map { it.id })
    }

    @Test fun discoveredCataloguesCannotPointToPrivateOrReservedNetworks() {
        listOf("127.0.0.1", "10.0.0.1", "169.254.169.254", "192.168.1.1", "100.64.0.1", "198.18.0.1", "192.0.2.1", "::1", "fc00::1", "fe80::1")
            .forEach { assertFalse(it, SourceAddressValidation.publicAddress(java.net.InetAddress.getByName(it))) }
        listOf("1.1.1.1", "8.8.8.8", "2606:4700:4700::1111")
            .forEach { assertTrue(it, SourceAddressValidation.publicAddress(java.net.InetAddress.getByName(it))) }
    }
    @Test fun vidzyUsesTheUpstreamDomainBoundPlayerPayload() {
        val html = """<script>player.setup({src: (function(s){return s;})("r0vW4R227V2pWXioG3/YGGKAO5jAZd6iTJb5QLM=")});</script><style>width:calc(1in + 136px)</style>"""
        assertEquals("https://cdn.example/full.m3u8", com.streamflixreborn.streamflix.extractors.VidzySources.hls(Jsoup.parse(html, "https://vidzy.cc/embed-one.html")))
        assertNull(com.streamflixreborn.streamflix.extractors.VidzySources.hls(Jsoup.parse(html, "https://wrong.example/embed-one.html")))
    }
    @Test fun catalogueValidationStopsOnceThePublishedCardsArePresent() {
        val input = okio.Buffer().writeUtf8("""<title>Flemmix</title><div class="mov"><a href="https://flemmix.example/film-en-streaming/">Film</a></div>""" + " ".repeat(300_000))
        val html = SourceAddressValidation.validationHtml(input, "Wiflix", "https://flemmix.example/")
        assertTrue(SourceAddressValidation.compatible("Wiflix", Jsoup.parse(html)))
        assertEquals(16_384, html.length)
    }
    @Test fun wiflixCurrentAddressPortalUsesItsPublishedDestinationOnly() {
        val portal = Jsoup.parse("""<title>Flemmix - Adresses officielles</title>
            <a href="#" class="card-featured" onclick="return _goFlemmix(event)">Domaine actif</a>
            <script>const _SAFE_PAYLOAD = "aHR0cHM6Ly9mbGVtbWl4LnN0dWRpby8=";
            window._goFlemmix = function(e) { window.location.href = atob(_SAFE_PAYLOAD); };</script>""")
        assertEquals("https://flemmix.studio/", SourceAddressValidation.portalTarget(portal))
        portal.select("a").remove()
        assertNull(SourceAddressValidation.portalTarget(portal))
    }
    @Test fun coflixExtractsTheOriginalHostWhenTheApiPublishesAnIframe() {
        fun json(value: String) = com.google.gson.JsonParser.parseString(value).asJsonObject
        assertEquals("https://host.example/original", CoflixProvider.mediaAddress(json("""{"mode":"iframe","url":"https://host.example/original","play":"https://cdn.example/promo.m3u8"}""")))
        assertEquals("https://cdn.example/full.m3u8", CoflixProvider.mediaAddress(json("""{"mode":"direct","play":null,"url":"https://cdn.example/full.m3u8"}""")))
        assertTrue(runCatching { CoflixProvider.mediaAddress(json("""{"mode":"iframe","url":null,"play":"https://cdn.example/promo.m3u8"}""")) }.isFailure)
    }
    @Test fun coflixDirectoryPortalUsesOnlyItsExplicitAvailableCatalogueAddresses() {
        val page = Jsoup.parse("""<title>Coflix — adresses</title>
            <a href="https://coflix.next/">Coflix Adresse disponible</a>
            <a href="https://coflix.old/">Coflix Bloqué</a>
            <a href="https://ad.example/">Adresse disponible</a>
            <a href="javascript:alert(1)">Adresse disponible</a>""", "https://coflix.domains/")
        assertEquals(listOf("https://coflix.next/"), SourceAddressValidation.coflixPortalTargets(page))
        assertFalse(SourceAddressValidation.compatible("Coflix", page))
    }
    @Test fun coflixKeepsEveryPublishedReaderAndDownloadWithoutInventingMediaLinks() {
        val json = com.google.gson.JsonParser.parseString("""{"servers":[
          {"i":0,"src":1,"host":"Uqload","lang":"VF","active":true,"direct":true},
          {"i":6,"src":1,"host":"Uqload","lang":"VFQ","active":false,"direct":true}],
          "downloads":[{"name":"Voe","lang":"VF","url":"https://voe.sx/published"},
          {"name":"Fichier","lang":"VF","url":"https://media.example/film.mkv"},
          {"name":"Pub","url":"javascript:alert(1)"}]}""").asJsonObject
        val servers = CoflixProvider.publishedServers(json, "https://coflix.example/film/title/")
        assertEquals(4, servers.size)
        assertTrue(servers.any { it.name.contains("VFQ") })
        assertEquals("https://voe.sx/published", servers.first { it.name.startsWith("Voe") }.src)
        val old = servers.first { it.name == "Uqload VFQ" }
        json.getAsJsonArray("servers")[1].asJsonObject.addProperty("i", 3)
        assertEquals(3, CoflixProvider.playerIndex(json, old))
        json.getAsJsonArray("servers")[1].asJsonObject.addProperty("lang", "VOSTFR")
        assertTrue(runCatching { CoflixProvider.playerIndex(json, old) }.isFailure)
    }
    @Test fun wiflixSignsTokensWithTheParametersPublishedByTheCurrentPage() {
        val page = Jsoup.parse("""<script>(function(){var _a=[82,92,64,69,74,88,85,77],_m=57,_in=1585,_mu=177;})();</script>""")
        val access = WiflixProvider.playerAccess(page)!!
        assertEquals("key", access.key)
        assertEquals("0c545366", access.signature("fx1_sample"))
        assertNotEquals(access.signature("fx1_sample"), access.signature("fx1_other"))
        assertNull(WiflixProvider.playerAccess(Jsoup.parse("<title>Validation requise</title>")))
    }
    @Test fun wiflixPortalNeedsAnExplicitPublishedRedirectAndStillRequiresCatalogueValidation() {
        val portal = Jsoup.parse("""<title>Flemmix - Acces securise</title><a id="_btn">Accéder</a><script>var _target=atob("aHR0cHM6Ly9uZXh0LmV4YW1wbGUv");window.location.replace(_target);</script>""")
        assertEquals("https://next.example/", SourceAddressValidation.portalTarget(portal))
        assertFalse(SourceAddressValidation.compatible("Wiflix", portal))
        portal.select("script").html("var _target=atob('aHR0cHM6Ly9uZXh0LmV4YW1wbGUv');")
        assertNull(SourceAddressValidation.portalTarget(portal))
        portal.select("script").html("var _target=atob('amF2YXNjcmlwdDphbGVydCgxKQ==');window.location.replace(_target);")
        assertNull(SourceAddressValidation.portalTarget(portal))
    }
    @Test fun vidzyReadsItsCurrentPublishedHlsWithoutRequiringPackedJavascript() {
        val doc = Jsoup.parse("""<script>var _fsvHls="https://cdn.example/master.m3u8?token=sample";player=videojs('player');</script>""",
            "https://vidzy.cc/embed-sample.html")
        assertEquals("https://cdn.example/master.m3u8?token=sample", com.streamflixreborn.streamflix.extractors.VidzySources.hls(doc))
        assertNull(com.streamflixreborn.streamflix.extractors.VidzySources.hls(Jsoup.parse("""<script>var _fsvHls="https://site.example/embed/1";</script>""", doc.baseUri())))
        assertNull(com.streamflixreborn.streamflix.extractors.VidzySources.hls(Jsoup.parse("<h1>File removed</h1>", doc.baseUri())))
    }
    @Test fun rotatedFrenchAnimeAddressRequiresRealCards() {
        assertTrue(SourceAddressValidation.compatible("FrenchAnime", Jsoup.parse("""<div class="mov"><a class="mov-t" href="/naruto.html">Naruto</a></div>""")))
        assertFalse(SourceAddressValidation.compatible("FrenchAnime", Jsoup.parse("<h1>FrenchAnime</h1>")))
    }
    @Test fun franimeAddressValidationStreamsTheFirstRecordInsteadOfTheWholeCatalogue() {
        assertTrue(SourceAddressValidation.franimeCatalogue(java.io.StringReader("""[{"id":11,"titleO":"Naruto","saisons":[]}]""")))
        assertFalse(SourceAddressValidation.franimeCatalogue(java.io.StringReader("[]")))
        assertFalse(SourceAddressValidation.franimeCatalogue(java.io.StringReader("<html>Validation requise</html>")))
        assertFalse(SourceAddressValidation.franimeCatalogue(java.io.StringReader("""[{"id":11,"title":"Page sans épisodes"}]""")))
    }
    @Test fun myTvPublishedPlayerUsesUnquotedHlsSources() {
        val doc = Jsoup.parse("""<script>var player = jwplayer('v').setup({sources: [{ file: 'https://cdn.example/hls/master.m3u8?key=sample' }]});</script>""",
            "https://voembed.net/embed-sample.html")
        assertEquals("https://cdn.example/hls/master.m3u8?key=sample", com.streamflixreborn.streamflix.extractors.VidmolySources.hls(doc))
    }
    @Test fun wiflixDoesNotOverrideTheUsersValidatedCookie() {
        assertEquals("session=value; h_check=validated", WiflixProvider.sessionCookie("session=value; h_check=validated"))
        assertEquals("session=value; h_check=25", WiflixProvider.sessionCookie("session=value"))
        assertEquals("h_check=25", WiflixProvider.sessionCookie(null))
    }
    @Test fun franimeAcceptsItsPublishedPlayerButRejectsHomePageFallbacks() {
        assertEquals("https://franime.fr/watch2/?a=sample", FrAnimeProvider.playerUrl("https://franime.fr/watch2/?a=sample"))
        assertEquals("https://video.example/embed/one", FrAnimeProvider.playerUrl("https://video.example/embed/one"))
        assertNull(FrAnimeProvider.playerUrl("https://franime.fr"))
        assertNull(FrAnimeProvider.playerUrl("https://franime.fr/anime/11"))
        assertNull(FrAnimeProvider.playerUrl("javascript:alert(1)"))
    }
    @Test fun animeSamaCurrentCatalogueCardsAreRecognized() {
        val doc = Jsoup.parse("""<div class="as-carte as-carte-oeuvre"><a href="/catalogue/naruto/"><img src="/naruto.webp"><h3 class="as-carte-titre">Naruto</h3></a></div>""", "https://anime-sama.to/")
        assertEquals("Naruto", AnimeSamaProvider.catalogue(doc).single().title)
        assertTrue(SourceAddressValidation.compatible("Anime-Sama", doc))
    }
    @Test fun wiflixUsesTheKeyPublishedWithItsPlayerTokens() {
        val page = Jsoup.parse("""<script>window._fx_k="public-page-key";</script><a data-v="fx1_token"><span>Lecteur HD</span></a>""")
        assertEquals("public-page-key", WiflixProvider.playerKey(page))
        assertEquals("", WiflixProvider.playerKey(Jsoup.parse("<h1>Validation requise</h1>")))
        assertNull(WiflixProvider.serverUrl(page.selectFirst("a")!!))
    }
    @Test fun frembedPublishedLinksKeepHostNamesAndSeparateLanguages() {
        val links = com.google.gson.Gson().fromJson("""{"links":[
            {"id":1,"label":"Voe","lang":"vf","url":"/api/stream?server=id:1"},
            {"id":2,"label":"Uqload","lang":"vostfr","url":"https://host.example/embed/2"},
            {"id":3,"label":"Other","lang":"unknown","url":"/api/stream?server=id:3"}]}""",
            com.streamflixreborn.streamflix.extractors.FrembedExtractor.listLinks::class.java)
        val servers = com.streamflixreborn.streamflix.extractors.frembedPublishedServers(links.links.orEmpty(), "https://frembed.example/")
        assertEquals(listOf("Voe (French)", "Uqload (VOSTFR)"), servers.map { it.name })
        assertEquals("https://frembed.example/api/stream?server=id:1", servers.first().src)
    }
    @Test fun addressRotationRequiresTheAdaptersActualCatalogue() {
        val landing = Jsoup.parse("<h1>Coflix</h1><p>Bienvenue</p>", "https://next.example/")
        assertFalse(SourceAddressValidation.compatible("Coflix", landing))
        val catalogue = Jsoup.parse("""<div class="md-manga-card"><a href="/film/actual/"><img alt="Film réel"></a></div>""", landing.baseUri())
        assertTrue(SourceAddressValidation.compatible("Coflix", catalogue))
        assertFalse(SourceAddressValidation.compatible("Anime-Sama", catalogue))
        catalogue.prepend("<title>Just a moment...</title>")
        assertFalse(SourceAddressValidation.compatible("Coflix", catalogue))
    }
    @Test fun vidmolyChoosesHlsAmongMultipleQuotedSources() {
        val doc = Jsoup.parse("""<script>jwplayer('v').setup({"sources": [
            {"file": "https://ads.example/preview.mp4", "label": "Preview"},
            {file: "//media.example/live/master.m3u8?key=temporary", type: "hls", label: "Auto"}
        ]});</script>""", "https://vidmoly.biz/embed-actual.html")
        assertEquals("https://media.example/live/master.m3u8?key=temporary", com.streamflixreborn.streamflix.extractors.VidmolySources.hls(doc))
        assertNull(com.streamflixreborn.streamflix.extractors.VidmolySources.hls(Jsoup.parse("<h1>File removed</h1>", doc.baseUri())))
    }
    @Test fun publicTmdbCatalogueKeepsTypesAliasesAndSeasonNumbers() {
        val doc = Jsoup.parse("""<div class="media-card-list"><div data-object-id="movie"><a href="/movie/550-fight-club"><h2>Fight Club</h2></a></div>
            <div data-object-id="tv"><a href="/tv/72517"><h2><span>Classroom of the Elite</span><span class="font-light"> (ようこそ実力至上主義の教室へ)</span></h2></a></div></div>
            <div class="season"><a href="/tv/72517/season/3">Saison</a><h2>Saison 3</h2></div>
            <div class="episode"><h3><a data-episode-number="7">Épisode publié</a></h3></div>""", "https://www.themoviedb.org/")
        val cards = PublicTmdbCatalogue.catalogue(doc)
        assertEquals(2, cards.size)
        assertEquals("550", (cards[0] as com.streamflixreborn.streamflix.models.Movie).id)
        assertEquals("Classroom of the Elite", (cards[1] as com.streamflixreborn.streamflix.models.TvShow).title)
        assertEquals(listOf("ようこそ実力至上主義の教室へ"), PublicTmdbCatalogue.aliases("72517"))
        assertEquals(3, PublicTmdbCatalogue.seasons(doc, "72517").single().number)
        assertEquals(7, PublicTmdbCatalogue.episodes(doc, "72517/season/3").single().number)
    }
    @Test fun frenchStreamingContentTitleDoesNotUseSiteHeader() {
        val doc = Jsoup.parse("""<header><h1>French-Stream</h1></header><article class="full"><div class="fmid"><h1>Doing Life</h1></div></article>""")
        assertEquals("Doing Life", FrenchStreamingProvider.contentTitle(doc))
    }
    @Test fun coflixCurrentThemeKeepsMovieTypesAndRealSeasonNumbers() {
        val doc = Jsoup.parse("""<div class="md-manga-card"><a class="md-card-link" href="/film/a/"></a><p class="md-manga-card-name">Film A</p><span class="md-card-badge year">2024</span></div>
            <div class="md-manga-card"><a href="/anime/classroom/"><img alt="Classroom" src="//image.example/a.jpg"></a><p class="md-manga-card-name">Classroom</p><span class="md-card-badge year">2025</span></div>
            <div class="md-manga-card"><a href="https://ads.example/">Pub</a><p class="md-manga-card-name">Publicité</p></div>
            <button class="cf-server-tab" data-season="0">Saison 3 2 ép</button>
            <div class="cf-episodes-panel" data-panel="0"><div class="cf-episode-item" onclick="window.location.href='/episode/classroom-3x7/'"><span class="cf-episode-num-badge">7</span><span class="cf-episode-title">Épisode 7</span></div></div>""", "https://coflix.ac/")
        val cards = CoflixProvider.catalogue(doc)
        assertEquals(2, cards.size)
        assertTrue(cards[0] is com.streamflixreborn.streamflix.models.Movie)
        assertTrue(cards[1] is com.streamflixreborn.streamflix.models.TvShow)
        assertEquals(2024, (cards[0] as com.streamflixreborn.streamflix.models.Movie).released?.get(java.util.Calendar.YEAR))
        assertNull((cards[1] as com.streamflixreborn.streamflix.models.TvShow).released)
        val season = CoflixProvider.seasons(doc, "https://coflix.ac/anime/classroom/").single()
        assertEquals(3, season.number)
        assertEquals(7, season.episodes.single().number)
        assertEquals("https://coflix.ac/episode/classroom-3x7/", season.episodes.single().id)
    }
    @Test fun animeUltimeFilmsAndSpecialsAreNotSilentlyDiscarded() {
        val doc = Jsoup.parse("""<ul><li class="file"><a href="/Girls-Film-01-vostfr-streaming.html">Film 1</a></li>
            <li class="file"><a href="">Indisponible</a></li><li class="file"><a href="/Girls-Film-04-vostfr-streaming.html">Film 4</a></li>
            <li class="file"><a href="/Girls-OAV-02-vf-streaming.html">OAV 2</a></li></ul>""", "https://v5.anime-ultime.net/")
        val episodes = AnimeUltimeProvider.episodes(doc)
        assertEquals(listOf(1, 2, 4), episodes.map { it.number })
        assertEquals("Film 1 VOSTFR", episodes.first().title)
    }
    @Test fun frenchStreamingUsesDisplayedEpisodeAndKeepsSeparateLanguages() {
        val url = "https://www.french-streaming.tv/serie/get-jiro.html"
        val doc = Jsoup.parse("""<div class="fullsfeature" id="episode1"><div class="selink"><span>épisode 2 en VF</span></div><a data-href="https://uqload.net/embed-vf.html">Uqload</a></div>
            <div class="fullsfeature" id="episode3"><div class="selink"><span>épisode 2 en VOSTFR</span></div><a data-href="https://vidzy.org/embed-sub.html">Vidzy</a></div>""", url)
        val episodes = FrenchStreamingProvider.episodes(doc, url)
        assertEquals(listOf(2, 2), episodes.map { it.number })
        val vf = FrenchStreamingProvider.servers(doc, episodes[0].id).single()
        val sub = FrenchStreamingProvider.servers(doc, episodes[1].id).single()
        assertTrue(vf.name.endsWith(" VF"))
        assertTrue(sub.name.endsWith(" VOSTFR"))
        assertNotEquals(vf.src, sub.src)
    }
    @Test fun frenchStreamingKeepsEveryPublishedMovieLanguage() {
        val doc = Jsoup.parse("""<div class="player-option" data-url-default="https://host.example/default">
            Filmoon<div class="version-dropdown"><div class="version-option" data-version="FRENCH" data-url="https://host.example/vf">FRENCH</div>
            <div class="version-option" data-version="VOSTFR" data-url="https://host.example/sub">VOSTFR</div></div></div>""", "https://site.example/film/a")
        val servers = FrenchStreamingProvider.servers(doc, doc.location())
        assertEquals(3, servers.size)
        assertEquals("Filmoon FRENCH", servers[1].name)
        assertEquals("https://host.example/sub", servers[2].src)
        assertTrue(servers[2].name.endsWith("VOSTFR"))
    }
    @Test fun warflixMovieAndEpisodeTemplatesUseCorrectIdentifiers() {
        val script = """window.MOVIE_SERVERS = [S("TMDB", tmdb, t => `https://vidlink.pro/movie/${'$'}{t}`), S("IMDb", imdb, t => `https://example.org/movie/${'$'}{t}`)];
            window.TV_SERVERS = [S("TV", tmdb, (t,s,e) => `https://vidlink.pro/tv/${'$'}{t}/${'$'}{s}/${'$'}{e}`)];"""
        val movie = Video.Type.Movie("https://warflix.im/film/42", "Film", "2020", "", "tt1234567")
        assertEquals(listOf("https://vidlink.pro/movie/42", "https://example.org/movie/tt1234567"), WarFlixProvider.servers(script, movie).map { it.src })
        val episode = Video.Type.Episode("episode", 7, "Episode", null, null,
            Video.Type.Episode.TvShow("https://warflix.im/series/99", "Série", null, null, null, null), Video.Type.Episode.Season(2, "Saison 2"))
        assertEquals("https://vidlink.pro/tv/99/2/7", WarFlixProvider.servers(script, episode).single().src)
    }
    @Test fun wordpressCatalogueNeverCountsAdvertisementsAsMovies() {
        val provider = WordPressStreamingProvider("Test", "https://site.example/")
        val doc = Jsoup.parse("""<div class="items"><article class="movies"><div class="data"><h3><a href="/movies/film/">Film</a></h3></div></article>
            <article><div class="data"><h3><a href="https://ads.example/">Publicité</a></h3></div></article>
            <article class="tvshows"><div class="data"><h3><a href="/tvshows/serie/">Série</a></h3></div></article></div>""", "https://site.example/")
        assertEquals(2, provider.catalogue(doc).size)
    }
}
