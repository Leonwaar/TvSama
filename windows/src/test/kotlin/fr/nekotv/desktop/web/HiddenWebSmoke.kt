package fr.nekotv.desktop.web

import android.desktop.DesktopRuntime
import android.webkit.WebView
import android.webkit.WebViewClient
import fi.iki.elonen.NanoHTTPD
import java.awt.Rectangle
import java.awt.Robot
import java.awt.Toolkit
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.system.exitProcess

/**
 * Essai (écran virtuel) : une WebView de capture, jamais affichée, ne doit ouvrir aucune fenêtre ;
 * rattachée ensuite à une fenêtre (validation), elle s'y affiche ; détachée, elle redevient invisible.
 * La page est rouge vif : on compte les pixels rouges de l'écran à chaque étape.
 */
fun main() {
    val server = object : NanoHTTPD("127.0.0.1", 0) {
        override fun serve(session: IHTTPSession): Response = also { println("[essai] requête ${session.uri}") }.let { newFixedLengthResponse(Response.Status.OK, "text/html",
            "<html><body style='margin:0;background:#ff0000'><script>setTimeout(function(){document.title='prête'},50)</script></body></html>") }
    }.apply { start(NanoHTTPD.SOCKET_READ_TIMEOUT, true) }
    JcefWeb.install(); JcefWeb.startBlocking()
    val loaded = CountDownLatch(1)
    lateinit var web: WebView
    DesktopRuntime.post {
        web = WebView(DesktopRuntime.application())
        web.settings.javaScriptEnabled = true
        web.webViewClient = object : WebViewClient() { override fun onPageFinished(view: WebView, url: String) { loaded.countDown() } }
        web.loadUrl("http://127.0.0.1:${server.listeningPort}/")
    }
    var ok = false
    for (i in 1..30) { if (loaded.await(1, TimeUnit.SECONDS)) { ok = true; break }; if (i % 5 == 0) println("[essai] ${i}s : ${web.url} ${web.progress}") }
    Thread.sleep(2500)
    val hidden = red()
    println("[essai] page chargée=$ok, rouge à l'écran (cachée) : $hidden")
    var frame: JFrame? = null
    SwingUtilities.invokeAndWait {
        frame = JFrame("validation").apply {
            setBounds(100, 100, 640, 400)
            val c = web.desktopEngine().component()
            if (c != null) contentPane.add(c)
            isVisible = true
        }
    }
    Thread.sleep(2500)
    val shown = red()
    println("[essai] rouge à l'écran (fenêtre de validation) : $shown")
    SwingUtilities.invokeAndWait { frame?.contentPane?.removeAll(); frame?.dispose() }
    Thread.sleep(2500)
    val after = red()
    println("[essai] rouge à l'écran (fenêtre fermée) : $after")
    val pass = ok && hidden < 1000 && shown > 50_000 && after < 1000
    println("[essai] ${if (pass) "réussi" else "échec"}")
    Runtime.getRuntime().halt(if (pass) 0 else 1)
}

private fun red(): Int {
    val size = Toolkit.getDefaultToolkit().screenSize
    val image = Robot().createScreenCapture(Rectangle(size))
    var n = 0
    for (y in 0 until image.height step 2) for (x in 0 until image.width step 2) {
        val p = image.getRGB(x, y)
        if ((p shr 16 and 0xff) > 220 && (p shr 8 and 0xff) < 40 && (p and 0xff) < 40) n++
    }
    return n * 4
}
