package com.streamflixreborn.streamflix.providers

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

/** Shapes taken from voirdrama.to (WordPress Madara theme, same as Voiranime). */
class VoirDramaProviderTest {
    @Test fun dramaCardsEpisodesAndPlayersAreRead() {
        val search = Jsoup.parse("""
            <div class="row c-tabs-item"><div class="c-tabs-item__content">
              <div class="tab-thumb"><a href="https://voirdrama.to/drama/smile-after-tears/"><img data-src="https://voirdrama.to/wp-content/uploads/smile.jpg" alt="Smile After Tears"></a></div>
              <div class="tab-summary"><div class="post-title"><h3><a href="https://voirdrama.to/drama/smile-after-tears/">Smile After Tears</a></h3></div>
                <div class="post-content_item mg_alternative"><div class="summary-content"> 눈물 뒤의 미소, Smile After Tears </div></div>
                <div class="post-content_item mg_release"><div class="summary-content release-year"><a href="/drama-release/2026/">2026</a></div></div></div>
            </div></div>""", "https://voirdrama.to/")
        val card = VoirDramaProvider.catalogue(search).single()
        assertEquals("https://voirdrama.to/drama/smile-after-tears/", card.id)
        assertEquals("Smile After Tears", card.title)
        assertEquals("l'année du site évite de fusionner un remake homonyme", 2026, card.released?.get(java.util.Calendar.YEAR))
        assertTrue(VoirDramaProvider.aliases(card.id).contains("눈물 뒤의 미소"))

        val show = Jsoup.parse("""<ul>
            <li class="wp-manga-chapter"><a href="https://voirdrama.to/drama/smile-after-tears/smile-after-tears-06-vostfr/">Smile After Tears 06</a></li>
            <li class="wp-manga-chapter"><a href="https://voirdrama.to/drama/smile-after-tears/smile-after-tears-05-vostfr/">Smile After Tears 05</a></li></ul>""", "https://voirdrama.to/")
        assertEquals(listOf(5, 6), VoirDramaProvider.episodes(show).map { it.number })

        val episode = Jsoup.parse("""<script>var thisChapterSources = {"\u2630 LECTEUR 6 VIDM":"<iframe src=\"https:\/\/voembed.net\/embed-luqe9lx3y127.html\"><\/iframe>"};</script>""", "https://voirdrama.to/")
        assertEquals("https://voembed.net/embed-luqe9lx3y127.html", VoirDramaProvider.servers(episode).single().src)
    }

    @Test fun dramasAreAFrenchSourceButNotAnAnimeOne() {
        assertEquals("fr", VoirDramaProvider.language)
        assertFalse(VoirDramaProvider.animation)
        assertTrue(VoirAnimeProvider.animation)
        assertTrue(Provider.providers.keys.any { it.name == "VoirDrama" })
    }
}
