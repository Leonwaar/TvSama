package fr.nekotv

import android.desktop.DesktopRuntime
import kotlinx.coroutines.runBlocking

/**
 * Essai réseau du scan Wi-Fi : ce bureau répond au scan et, à la demande d'association, l'accepte
 * comme si l'on touchait « Autoriser ». Le client (téléphone simulé) est lancé à côté.
 */
fun main() {
    DesktopRuntime.startApplication()
    val context = DesktopRuntime.application()
    println("[essai] récepteur : " + runBlocking { RemoteLink.start(context) }.substringBefore("token="))
    Thread({
        while (true) {
            RemoteLink.pairRequest.value?.let { println("[essai] demande de « ${it.name} », code ${it.code}, depuis ${it.host}"); RemoteLink.answerPairRequest(true) }
            Thread.sleep(100)
        }
    }, "auto-ok").apply { isDaemon = true }.start()
    Thread.sleep(System.getProperty("tvsama.smoke.ms")?.toLong() ?: 20_000)
    Runtime.getRuntime().halt(0)
}
