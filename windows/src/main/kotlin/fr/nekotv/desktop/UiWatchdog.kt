package fr.nekotv.desktop

import java.awt.EventQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Repère les moments où l'interface ne répond plus (clics en retard, défilement saccadé) et note
 * dans le journal ce qu'elle faisait : le fil de l'interface est sondé deux fois par seconde ; s'il
 * ne répond pas en [STALL_MS], sa pile est relevée. Une même cause n'est notée qu'une fois par
 * minute, et vingt fois au plus par lancement : le journal dit où chercher sans se remplir.
 */
internal object UiWatchdog {
    internal const val STALL_MS = 250L
    private const val MAX_REPORTS = 20
    @Volatile private var ui: Thread? = null

    fun install() {
        Thread({
            val lastReport = HashMap<String, Long>()
            var reports = 0
            while (reports < MAX_REPORTS) {
                try {
                    Thread.sleep(500)
                    val answered = CountDownLatch(1)
                    val sent = System.nanoTime()
                    EventQueue.invokeLater { ui = Thread.currentThread(); answered.countDown() }
                    if (answered.await(STALL_MS, TimeUnit.MILLISECONDS)) continue
                    // Before its first answer the interface thread is found by its name.
                    val thread = ui ?: Thread.getAllStackTraces().keys.firstOrNull { it.name.startsWith("AWT-EventQueue") }
                    val stack: Array<StackTraceElement> = thread?.stackTrace ?: emptyArray()
                    // Up to 20 s: past that it is a hang, the journal says so all the same.
                    answered.await(20, TimeUnit.SECONDS)
                    val ms = (System.nanoTime() - sent) / 1_000_000
                    val cause = where(stack)
                    val now = System.currentTimeMillis()
                    if (now - (lastReport[cause] ?: 0L) < 60_000) continue
                    lastReport[cause] = now
                    reports++
                    DesktopJournal.write("Fluidité", "Interface figée $ms ms · $cause\n" + frames(stack).joinToString("\n") { "at $it" })
                } catch (_: InterruptedException) { return@Thread }
                catch (_: Throwable) { }
            }
        }, "tvsama-ui-watchdog").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }

    /** The app's own frame closest to the top of the stack: that is what to make lighter. */
    internal fun where(stack: Array<StackTraceElement>): String =
        (stack.firstOrNull { own(it.className) } ?: stack.firstOrNull())?.let { "${it.className.substringAfterLast('.')}.${it.methodName}" } ?: "inconnu"

    /** The top of the stack, then the app's frames below it: enough to read, short enough to keep. */
    internal fun frames(stack: Array<StackTraceElement>): List<StackTraceElement> =
        (stack.take(6) + stack.drop(6).filter { own(it.className) }.take(8)).distinct()

    private fun own(name: String) = name.startsWith("fr.nekotv") || name.startsWith("com.streamflixreborn") ||
        name.startsWith("android.") || name.startsWith("com.bumptech")
}

/**
 * Ce que le PC donne au rendu, noté au lancement : l'API graphique réellement utilisée (Direct3D,
 * OpenGL, ou le processeur faute de pilote), la carte, l'écran et la mémoire. Rendu par le
 * processeur (machine virtuelle, pilote absent) : chaque image de l'interface coûte alors au
 * processeur ; l'appareil est traité comme peu puissant dès le lancement suivant (animations
 * coupées, images plus légères), sauf si le réglage « Appareil peu puissant » dit le contraire.
 */
internal object RenderCheck {
    const val PREFS = "tvsama_desktop"
    const val SOFTWARE = "software_rendering"

    fun report(window: androidx.compose.ui.awt.ComposeWindow) {
        val api = runCatching { window.renderApi.name }.getOrDefault("?")
        val layer = findLayer(window)
        val info = runCatching { layer?.renderInfo }.getOrNull()?.lines()?.map { it.trim() }?.filter { it.isNotBlank() }
            ?.filterNot { it.startsWith("GraphicsApi") || it.startsWith("OS") }?.joinToString(" · ").orEmpty()
        val software = softwareApi(api)
        android.desktop.Prefs.get(PREFS).edit().putBoolean(SOFTWARE, software).apply()
        val screen = runCatching {
            val config = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
            val mode = config.device.displayMode
            "écran ${mode.width}×${mode.height} à ${(config.defaultTransform.scaleX * 100).toInt()} %"
        }.getOrDefault("écran ?")
        val memory = runCatching {
            val os = java.lang.management.ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean
            "${os.totalMemorySize / (1L shl 30)} Go de mémoire"
        }.getOrDefault("")
        DesktopJournal.write("Rendu", listOf("rendu $api", info, screen, "${Runtime.getRuntime().availableProcessors()} cœurs", memory,
            "Java ${Runtime.getRuntime().maxMemory() / (1L shl 20)} Mo").filter { it.isNotBlank() }.joinToString(" · ") +
            if (software) " · rendu par le processeur : interface allégée au prochain lancement" else "")
    }

    internal fun softwareApi(api: String) = api.startsWith("SOFTWARE")

    private fun findLayer(component: java.awt.Component): org.jetbrains.skiko.SkiaLayer? {
        if (component is org.jetbrains.skiko.SkiaLayer) return component
        if (component is java.awt.Container) for (child in component.components) findLayer(child)?.let { return it }
        return null
    }
}
