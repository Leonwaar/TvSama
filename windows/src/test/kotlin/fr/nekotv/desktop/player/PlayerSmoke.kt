package fr.nekotv.desktop.player

import kotlin.system.exitProcess

/** Lecture d'un fichier local par le lecteur de TvSama, journal libVLC détaillé (-Dtvsama.debugPlayer=true). */
fun main(args: Array<String>) {
    val engine = VlcEngine(false)
    engine.setMedia(Vlc.mrl(java.io.File(args[0])), emptyList(), 0)
    engine.play(); engine.prepare()
    Thread.sleep(10_000)
    val position = engine.currentPosition
    println("[essai] position=$position durée=${engine.duration}")
    engine.release()
    // La lecture doit avancer : moins de 2 s lues en 10 s, c'est un échec.
    exitProcess(if (position >= 2_000) 0 else 1)
}
