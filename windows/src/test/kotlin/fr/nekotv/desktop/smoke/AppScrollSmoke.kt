package fr.nekotv.desktop.smoke

import fr.nekotv.desktop.DesktopJournal

import kotlin.system.exitProcess

/**
 * La vraie app dans un écran virtuel (voir HorizontalScrollSmoke pour la commande) : après
 * args[0] secondes (le temps que l'accueil se remplisse), la molette fait défiler la page vers le
 * bas puis vers le haut, et le détecteur de gel ([UiWatchdog]) note dans le journal ce qui retient
 * l'interface. Les temps de réponse du fil de l'interface pendant le défilement sont affichés.
 */
fun main(args: Array<String>) {
    val wait = args.firstOrNull()?.toLongOrNull() ?: 40
    val robot = java.awt.Robot().apply { autoDelay = 0 }
    Thread {
        Thread.sleep(wait * 1_000)
        robot.mouseMove(960, 600)
        val lags = mutableListOf<Long>()
        fun ping(): Long {
            val start = System.nanoTime()
            java.awt.EventQueue.invokeAndWait { }
            return (System.nanoTime() - start) / 1_000_000
        }
        repeat(3) { round ->
            repeat(30) { robot.mouseWheel(if (round == 1) -3 else 3); Thread.sleep(60); lags += ping() }
            Thread.sleep(1_500)
        }
        lags.sort()
        println("[essai] réponse de l'interface pendant le défilement : médiane ${lags[lags.size / 2]} ms, 95 % ${lags[lags.size * 95 / 100]} ms, pire ${lags.last()} ms")
        DesktopJournal.flush()
        exitProcess(0)
    }.apply { isDaemon = true }.start()
    // The app's own main (several smokes of the package are named main too).
    Class.forName("fr.nekotv.desktop.MainKt").getMethod("main", Array<String>::class.java).invoke(null, arrayOf<String>())
}
