package com.streamflixreborn.streamflix.extractors

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class UqloadExtractorTest {
    @Test fun retiredHostKeepsThePublishedFileReference() {
        val request = uqloadPlayerRequest("https://uqload.io/embed-zqtvjqlcnx2s.html?token=sample", "https://vostfree.ws/")
        assertEquals("https://uqload.vc/embed-zqtvjqlcnx2s.html?token=sample", request.url.toString())
        assertEquals("https://vostfree.ws/", request.header("Referer"))
        assertEquals("uqload.io.evil.example", uqloadPlayerRequest("https://uqload.io.evil.example/embed-one.html", null).url.host)
    }

    @org.junit.Test fun publishedNonEmbedPagesUseTheUpstreamPlayerFormAndProviderReferer() {
        val request = uqloadPlayerRequest("https://uqload.vc/e/abc123", "https://catalogue.example/")
        assertEquals("POST", request.method)
        assertEquals("https://uqload.vc/dl", request.url.toString())
        assertEquals("https://catalogue.example/", request.header("Referer"))
        val form = request.body as okhttp3.FormBody
        assertEquals("abc123", (0 until form.size).associate { form.name(it) to form.value(it) }["file_code"])
        val embed = uqloadPlayerRequest("https://uqload.vc/embed-abc.html?token=sample", null)
        assertEquals("GET", embed.method)
        assertEquals("sample", embed.url.queryParameter("token"))
    }
    private val page = "https://uqload.example/embed-test.html"

    @Test fun plainSourcesArrayKeepsTheExactEmbedReferer() {
        val doc = Jsoup.parse("""<script>var advertising={file:"https://ads.example/vast.xml"};</script>
            <script>new Clappr.Player({sources:["https://media.example/movie.mp4?token=ok"]});</script>""")
        val video = uqloadPlayerVideo(doc, page)
        assertEquals("https://media.example/movie.mp4?token=ok", video.source)
        assertEquals(page, video.headers?.get("Referer"))
        assertFalse(video.headers?.get("User-Agent").isNullOrBlank())
    }

    @Test fun packedSourcesRemainSupported() {
        val doc = Jsoup.parse("""<script>eval(function(p,a,c,k,e,d){return p;}('0({1:["2"]})',3,3,'Clappr.Player|sources|https://media.example/movie.mp4'.split('|'),0,{}))</script>""")
        assertEquals("https://media.example/movie.mp4", uqloadPlayerVideo(doc, page).source)
    }

    @Test fun advertisingFileCannotReplaceThePlayerFile() {
        val doc = Jsoup.parse("""<script>var ad={file:"https://ads.example/advert.mp4"};</script>
            <script>jwplayer("player").setup({file:"https://media.example/movie.m3u8"});</script>""")
        assertEquals("https://media.example/movie.m3u8", uqloadPlayerVideo(doc, page).source)
    }

    @Test fun pageWithoutMediaIsRejected() {
        val doc = Jsoup.parse("""<script>jwplayer("player").setup({file:"javascript:alert(1)"});</script>""")
        assertThrows(IllegalStateException::class.java) { uqloadPlayerVideo(doc, page) }
    }
}
