package fr.nekotv.desktop.player

import kotlin.system.exitProcess

/**
 * Mémoire du lecteur pendant des changements de position répétés : args = vidéo [durée en s].
 * Lit la vidéo, change de position toutes les 250 ms comme une main qui fait glisser la barre de
 * lecture, et affiche la mémoire du processus (RSS). Elle doit rester stable : avant la correction,
 * les images décodées s'accumulaient jusqu'au passage du ramasse-miettes (plusieurs Go).
 */
fun main(args: Array<String>) {
    fun rssMb() = java.io.File("/proc/self/status").readLines().first { it.startsWith("VmRSS") }.filter(Char::isDigit).toLong() / 1024
    val engine = VlcEngine(false)
    var frames = 0
    engine.addListener(object : VlcEngine.Listener { override fun onFirstFrame() { frames++ } })
    engine.setMedia(Vlc.mrl(java.io.File(args[0])), emptyList(), 0)
    engine.play(); engine.prepare()
    // Le fil de l'interface consomme les images comme l'écran du lecteur le ferait.
    java.awt.EventQueue.invokeLater { }
    Thread.sleep(3_000)
    val seconds = args.getOrNull(1)?.toInt() ?: 40
    val random = java.util.Random(7)
    var peak = 0L
    val start = rssMb()
    for (tick in 0 until seconds * 4) {
        engine.seekTo((random.nextDouble() * (engine.duration.coerceAtLeast(60_000) - 5_000)).toLong())
        Thread.sleep(250)
        val rss = rssMb(); peak = maxOf(peak, rss)
        if (tick % 8 == 0) println("[mémoire] ${tick / 4} s : $rss Mo (version ${engine.frameVersion.longValue})")
    }
    println("[essai] départ $start Mo, pic $peak Mo, fin ${rssMb()} Mo, images=${engine.frameVersion.longValue}")
    engine.release()
    exitProcess(0)
}
