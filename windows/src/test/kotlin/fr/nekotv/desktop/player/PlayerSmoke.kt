package fr.nekotv.desktop.player

import kotlin.system.exitProcess

/** Lecture d'un fichier local (ou d'une adresse http, ex. un direct HLS ; 2e argument : durée en ms) par le lecteur de TvSama, journal libVLC détaillé (-Dtvsama.debugPlayer=true). */
fun main(args: Array<String>) {
    // -Dtvsama.smoke.web=true : Chromium (JCEF) démarré avant, comme quand une source a été cherchée.
    if (System.getProperty("tvsama.smoke.web") == "true") {
        fr.nekotv.desktop.web.JcefWeb.install(); fr.nekotv.desktop.web.JcefWeb.startBlocking()
        fr.nekotv.desktop.web.JcefWeb.whenReady { app ->
            println("[essai] chromium=${app != null}")
            android.webkit.WebView(android.desktop.DesktopRuntime.application()).loadUrl("about:blank")
        }
        Thread.sleep(3000)
    }
    // -Dtvsama.smoke.skiko=true : comme l'application, libstdc++ du système d'abord, puis le moteur
    // de rendu (Skiko). Dans l'autre ordre, un direct HLS fait planter libVLC sous Linux.
    if (System.getProperty("tvsama.smoke.skiko") == "true") {
        if (!android.desktop.Paths.isWindows()) check(fr.nekotv.desktop.NativeLibraries.preloadCxxRuntime())
        org.jetbrains.skiko.Library.load(); println("[essai] skiko chargé")
    }
    val engine = VlcEngine(false)
    var frames = false
    engine.addListener(object : VlcEngine.Listener { override fun onFirstFrame() { frames = true } })
    val source = args[0]
    engine.setMedia(if (source.startsWith("http")) source else Vlc.mrl(java.io.File(source)), emptyList(), 0)
    engine.play(); engine.prepare()
    Thread.sleep(args.getOrNull(1)?.toLong() ?: 10_000)
    val position = engine.currentPosition
    println("[essai] position=$position durée=${engine.duration} image=$frames")
    engine.release()
    // Sortir pendant que libVLC se ferme encore peut bloquer le processus sous Windows.
    engine.awaitReleased(15_000)
    // La lecture doit avancer (au moins 2 s lues) et sortir des images : le son seul est un échec.
    exitProcess(if (position >= 2_000 && frames) 0 else 1)
}
