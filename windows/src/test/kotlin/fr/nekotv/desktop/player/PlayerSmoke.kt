package fr.nekotv.desktop.player

import kotlin.system.exitProcess

/** Lecture d'un fichier local par le lecteur de TvSama, journal libVLC détaillé (-Dtvsama.debugPlayer=true). */
fun main(args: Array<String>) {
    val engine = VlcEngine(false)
    engine.setMedia(Vlc.mrl(java.io.File(args[0])), emptyList(), 0)
    engine.play(); engine.prepare()
    Thread.sleep(10_000)
    println("[essai] position=${engine.currentPosition} durée=${engine.duration}")
    engine.release()
    exitProcess(0)
}
