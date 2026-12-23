package fr.nekotv

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class SourceDirectoryTest {
    @Test fun animeReaderServerParsersAcceptAndroidCompatiblePatterns() {
        fun parsedServers(provider: Any, page: org.jsoup.nodes.Document): List<com.streamflixreborn.streamflix.models.Video.Server> {
            val method = provider.javaClass.methods.first { it.name.startsWith("servers") &&
                it.parameterTypes.contentEquals(arrayOf(org.jsoup.nodes.Document::class.java)) }
            @Suppress("UNCHECKED_CAST")
            return method.invoke(provider, page) as List<com.streamflixreborn.streamflix.models.Video.Server>
        }
        val voirPage = Jsoup.parse("""<script>var thisChapterSources = {"VOSTFR":"<iframe src='https://video.example/saiki'></iframe>"};</script>""",
            "https://voir-anime.to/episode/saiki-1-vostfr/")
        assertEquals("https://video.example/saiki",
            parsedServers(com.streamflixreborn.streamflix.providers.VoirAnimeProvider, voirPage).single().src)

        val flight = """{"episode":{"title":"Saiki VOSTFR","url":"https://video.example/saiki"},"anime":{}}"""
        val nextPayload = com.google.gson.JsonArray().apply { add(1); add(flight) }
        val fluneoPage = Jsoup.parse("<script>self.__next_f.push($nextPayload)</script>",
            "https://myfluneo.eu/anime/saiki/saison-1/episode-1")
        assertEquals("https://video.example/saiki",
            parsedServers(com.streamflixreborn.streamflix.providers.MyFluneoProvider, fluneoPage).single().src)
    }

    @Test fun animeSamaSavedAddressAndEpisodeLinksMoveToNewDomain() {
        val addresses = com.streamflixreborn.streamflix.utils.SourceAddresses
        val prefs = org.robolectric.RuntimeEnvironment.getApplication()
            .getSharedPreferences("anime_sama_address_test", 0)
        prefs.edit().clear().putString("provider:Anime-Sama", "https://anime-sama.to/").commit()
        addresses.testPreferences = prefs
        try {
            assertEquals("https://anime-sama.tv/", addresses.current("Anime-Sama", "https://anime-sama.tv/"))
            assertEquals("https://anime-sama.tv/catalogue/saiki-kusuo/saison2/vostfr/",
                addresses.rewrite("https://anime-sama.to/catalogue/saiki-kusuo/saison2/vostfr/"))
        } finally { addresses.testPreferences = null }
    }

    @Test fun wikiCandidatesComeOnlyFromTheNamedFrenchStreamingEntries() {
        val document = Jsoup.parse("""<h2>English</h2><h3>Streaming</h3><ul><li><a href="https://wrong.example/">flemmix</a></li></ul>
            <h2>French / Français</h2><h3>Downloading</h3><ul><li><a href="https://wrong.example/">flemmix</a></li></ul>
            <h3>Streaming</h3><ul><li><a href="https://flemmix.next/">flemmix</a><a href="https://ads.example/">Status</a></li>
            <li><a href="https://anime.next/">anime-sama</a></li><li><a href="https://vostfree.next/">vostfree</a></li></ul><h2>German</h2><h3>Streaming</h3>
            <ul><li><a href="https://wrong.example/">flemmix</a></li></ul>""")
        val records = SourceDirectory.parseWiki(document)
        assertEquals(setOf("Wiflix", "Anime-Sama", "Vostfree"), records.map { it.name }.toSet())
        assertTrue(records.all { it.status == "candidate" && it.origin == "Wiki FMHY" })
        assertFalse(records.any { it.url.contains("wrong") || it.url.contains("ads") })
    }
    @Test fun primaryKeepsOfflineReportsWithoutAnAddressButRejectsUnsafeActiveRecords() {
        val records = SourceDirectory.parsePrimaryPage(org.json.JSONObject("""{"data":[
            {"name":"Site arrêté","slug":"offline-site","language":"fr","category":"films","status":"offline","current_url":null},
            {"name":"Actif","slug":"active-site","language":"multi","category":"anime","status":"active","current_url":{"url":"https://catalogue.example/"}},
            {"name":"Local","slug":"local","language":"fr","category":"films","status":"active","current_url":{"url":"https://127.0.0.1/"}}
            ]}"""))
        assertEquals(2, records.size)
        assertEquals("offline", records.first().status)
        assertEquals("", records.first().url)
        assertEquals("OùStreamer", records.last().origin)
    }
    @Test fun backupUsesOnlyActivePublishedAddressCardsAndRecordsItsOrigin() {
        val document = Jsoup.parse("""<section><h2>URLs:</h2>
            <a href="https://coflix.next/"><code>https://coflix.next/</code><span>Actif</span></a>
            <a href="https://coflix.old/"><code>https://coflix.old/</code><span>Inactif</span></a>
            <a href="https://ad.example/"><code>https://coflix.next/</code><span>Actif</span></a>
            <a href="https://127.0.0.1/"><code>https://127.0.0.1/</code><span>Actif</span></a>
            <a href="https://t.me/example"><code>https://t.me/example</code><span>Actif</span></a>
            </section><section><a href="https://ad.example/"><code>https://ad.example/</code><span>Actif</span></a></section>""", "https://adressesdirect.com/websites/coflix")
        val records = SourceDirectory.parseFallback("Coflix", "coflix", document)
        assertEquals(listOf("https://coflix.next/"), records.map { it.url })
        assertEquals("AdressesDirect", records.single().origin)
        assertEquals("https://adressesdirect.com/websites/coflix", records.single().permanentUrl)
    }
    @Test fun directoryMessagesDoNotTurnABlockOrAddressChangeIntoAnOutage() {
        assertTrue(reportedDirectoryStatus("offline").contains("Hors ligne selon"))
        assertTrue(reportedDirectoryStatus("blocked").contains("pas une panne confirmée"))
        assertTrue(reportedDirectoryStatus("redirected").contains("adresse"))
        assertFalse(reportedDirectoryStatus("unknown").contains("Hors ligne"))
        listOf("http://site.example/", "https://user:secret@site.example/", "https://192.168.1.1/", "https://[::1]/", "https://device.local/", "javascript:alert(1)")
            .forEach { assertNull(it, safeDirectoryAddress(it)) }
    }

    @org.junit.Test fun aRefusingDirectoryIsLeftAloneForHours() {
        SourceDirectory.resetPrimaryBackoff()
        SourceDirectory.primaryRefused(404, now = 1_000L)
        org.junit.Assert.assertFalse(SourceDirectory.primaryResting(now = 2_000L))
        SourceDirectory.primaryRefused(429, now = 1_000L)
        org.junit.Assert.assertTrue(SourceDirectory.primaryResting(now = 1_000L + SourceDirectory.PRIMARY_BACKOFF_MS - 1))
        org.junit.Assert.assertFalse(SourceDirectory.primaryResting(now = 1_000L + SourceDirectory.PRIMARY_BACKOFF_MS))
        SourceDirectory.resetPrimaryBackoff()
    }

    @org.junit.Test fun theLastKnownDirectoryAddressesServeWhileItRefuses() {
        val known = listOf(DirectorySource("Wiflix", "wiflix", "https://flemmix.new/", "active"))
        org.junit.Assert.assertEquals(known, SourceDirectory.fallbackEntries(known))
        val snapshot = SourceDirectory.fallbackEntries(emptyList())
        org.junit.Assert.assertTrue(snapshot.size >= 10)
        org.junit.Assert.assertTrue(snapshot.all { it.url.startsWith("https://") && it.status == "active" })
        org.junit.Assert.assertTrue(snapshot.any { it.slug == "wiflix" } && snapshot.any { it.slug == "voir-drama" })
    }
}
