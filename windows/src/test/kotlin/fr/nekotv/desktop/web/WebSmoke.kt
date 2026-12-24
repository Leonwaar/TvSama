package fr.nekotv.desktop.web

import android.desktop.DesktopRuntime
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import fi.iki.elonen.NanoHTTPD
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Essai du navigateur intégré (gradle webSmoke) : page locale, interception d'un flux .m3u8,
 * evaluateJavascript et interface JavaScript. Aucun site extérieur n'est contacté.
 */
fun main() {
    val server = object : NanoHTTPD("127.0.0.1", 0) {
        override fun serve(session: IHTTPSession): Response = when (session.uri) {
            "/" -> newFixedLengthResponse(Response.Status.OK, "text/html", """<html><head><title>Essai TvSama</title></head><body>
                <script>fetch('/media/master.m3u8').then(function(r){return r.text()}).then(function(t){
                  if (window.Bridge) Bridge.onStreamFound(JSON.stringify({len:t.length}));});</script></body></html>""")
            else -> newFixedLengthResponse(Response.Status.OK, "application/vnd.apple.mpegurl", "#EXTM3U\n")
        }
    }.apply { start(NanoHTTPD.SOCKET_READ_TIMEOUT, true) }
    val page = "http://127.0.0.1:${server.listeningPort}/"
    val results = linkedMapOf("intercepté" to false, "page finie" to false, "javascript" to false, "pont" to false)
    val done = CountDownLatch(1)
    fun check() { if (results.values.all { it }) done.countDown() }
    JcefWeb.install()
    JcefWeb.startBlocking()
    DesktopRuntime.post {
        val web = WebView(DesktopRuntime.application())
        web.settings.javaScriptEnabled = true
        web.addJavascriptInterface(object {
            @JavascriptInterface fun onStreamFound(json: String) { println("pont : $json"); results["pont"] = true; check() }
        }, "Bridge")
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (request.url.toString().endsWith(".m3u8")) { println("intercepté : ${request.url}"); results["intercepté"] = true; check() }
                return null
            }
            override fun onPageFinished(view: WebView, url: String) {
                println("page finie : $url"); results["page finie"] = true
                view.evaluateJavascript("document.title") { value -> println("javascript : $value"); results["javascript"] = value == "\"Essai TvSama\""; check() }
            }
        }
        web.loadUrl(page)
    }
    val ok = done.await(600, TimeUnit.SECONDS)
    println("Résultat : " + results.entries.joinToString { "${it.key}=${if (it.value) "ok" else "ÉCHEC"}" })
    JcefWeb.shutdown()
    server.stop()
    exitProcess(if (ok) 0 else 1)
}
