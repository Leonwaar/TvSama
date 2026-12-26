package fr.nekotv.desktop.player

import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.factory.discovery.NativeDiscovery
import uk.co.caprica.vlcj.media.MediaSlaveType
import uk.co.caprica.vlcj.media.TrackType
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormat
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormatCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.RenderCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.format.RV32BufferFormat
import java.awt.EventQueue
import java.io.File
import java.nio.ByteBuffer

/** libVLC : fourni avec l'application Windows (dossier vlc/), sinon le VLC installé. */
object Vlc {
    /** -Dtvsama.debugPlayer=true : états du lecteur et journal de libVLC sur la sortie standard. */
    val debug = System.getProperty("tvsama.debugPlayer").let { it == "true" || it == "2" }
    /** -Dtvsama.debugPlayer=2 : journal libVLC complet (choix du décodeur, de la sortie…). */
    private val verbose = if (System.getProperty("tvsama.debugPlayer") == "2") "--verbose=2" else "--verbose=1"
    fun log(message: String) { if (debug) println("[lecteur] $message") }

    /**
     * Décodage logiciel par défaut. L'image passe par des rappels (vmem), et libVLC y coupe
     * lui-même le décodage matériel : le forcer (D3D11VA, DXVA2) faisait planter la lecture sur
     * de vrais GPU Windows. -Dtvsama.hwdecode=true le rétablit pour essai.
     */
    fun decoderOptions(property: String?): Array<String> = if (property == "true") arrayOf(":avcodec-hw=any") else emptyArray()

    /**
     * Adresse d'un fichier local pour libVLC : file:///C:/… sous Windows. File.toURI() donne
     * file:/C:/…, que libVLC prend pour un chemin relatif et ne peut pas ouvrir.
     */
    fun mrl(file: File): String = file.absoluteFile.toPath().toUri().toString()

    @Volatile private var discovered: Boolean? = null

    fun available(): Boolean = discovered ?: synchronized(this) {
        discovered ?: run {
            bundledDirectory()?.let { dir ->
                val current = System.getProperty("jna.library.path").orEmpty()
                System.setProperty("jna.library.path", listOf(dir.path, current).filter { it.isNotEmpty() }.joinToString(File.pathSeparator))
            }
            runCatching { NativeDiscovery().discover() }.getOrDefault(false).also { discovered = it }
        }
    }

    /** Dossier vlc/ à côté de l'exécutable (installation Windows) ou indiqué par -Dtvsama.vlc. */
    fun bundledDirectory(): File? {
        System.getProperty("tvsama.vlc")?.let { return File(it).takeIf { f -> f.isDirectory } }
        val appDir = System.getProperty("compose.application.resources.dir")?.let(::File)
        val candidates = listOfNotNull(appDir?.let { File(it, "vlc") }, appDir?.parentFile?.let { File(it, "vlc") },
            File(System.getProperty("user.dir"), "vlc"))
        return candidates.firstOrNull { File(it, "libvlc.dll").isFile || File(it, "libvlc.so").isFile }
    }

    val factory: MediaPlayerFactory by lazy {
        check(available()) { "libVLC introuvable" }
        MediaPlayerFactory(
            "--no-video-title-show", "--no-snapshot-preview", "--no-osd", if (debug) verbose else "--quiet",
            "--network-caching=1500", "--file-caching=800", "--live-caching=1500",
            "--http-reconnect", "--sub-autodetect-fuzzy=0", "--no-sub-autodetect-file",
            "--freetype-rel-fontsize=16", "--freetype-outline-thickness=4",
        )
    }
}

data class EngineTrack(val id: Int, val type: Int, val label: String, val language: String?, val selected: Boolean)

/**
 * Lecteur libVLC rendu dans une image Compose : la vidéo est dessinée comme le reste de
 * l'interface, de sorte que les commandes et les fenêtres de TvSama passent par-dessus.
 */
class VlcEngine(audioBoost: Boolean) {
    companion object {
        const val STATE_IDLE = 1
        const val STATE_BUFFERING = 2
        const val STATE_READY = 3
        const val STATE_ENDED = 4
        private const val MAX_WIDTH = 1920
        private const val MAX_HEIGHT = 1080
    }

    interface Listener {
        fun onFirstFrame() {}
        fun onStateChanged(state: Int) {}
        fun onIsPlayingChanged(playing: Boolean) {}
        fun onTracksChanged() {}
        fun onVideoSize(width: Int, height: Int) {}
        fun onLength(length: Long) {}
        fun onError(message: String) {}
    }

    /**
     * Dernière image décodée, dessinée telle quelle par l'écran du lecteur. Une seule copie native
     * par image, rendue explicitement dès que trois plus récentes sont affichées : une image passée
     * par toComposeImageBitmap faisait une seconde copie de 8 Mo (1080p) que seul le ramasse-miettes
     * rendait, et la mémoire montait à plusieurs Go quand on changeait souvent de position.
     */
    val frame = mutableStateOf<Image?>(null)
    /** Images envoyées à l'interface et pas encore affichées : au-delà de deux, l'image est sautée. */
    private val pendingFrames = java.util.concurrent.atomic.AtomicInteger()
    val frameVersion = mutableLongStateOf(0L)
    @Volatile var videoWidth = 0; private set
    private val shown = ArrayDeque<Image>()
    @Volatile var videoHeight = 0; private set

    private val player: EmbeddedMediaPlayer = Vlc.factory.mediaPlayers().newEmbeddedMediaPlayer()
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<Listener>()
    @Volatile private var released = false
    @Volatile var playbackState = STATE_IDLE; private set
    @Volatile var playWhenReady = false
        set(value) {
            field = value
            if (released) return
            player.submit { if (value) { if (playbackState == STATE_ENDED) player.controls().setTime(0); player.controls().play() } else player.controls().setPause(true) }
        }
    @Volatile private var lastTime = 0L
    @Volatile private var length = 0L
    @Volatile private var firstFrame = false
    @Volatile private var bufferingPercent = 100f
    private var mrl: String? = null
    private var options: Array<String> = emptyArray()
    private var pendingSeek = -1L
    private var subtitleSlaves: List<String> = emptyList()

    init {
        val filters = if (audioBoost && !fr.nekotv.desktop.PlaybackGuard.safe) arrayOf(":audio-filter=compressor", ":compressor-makeup-gain=12", ":compressor-threshold=-18",
            ":compressor-ratio=4", ":compressor-knee=4") else emptyArray()
        options = filters + Vlc.decoderOptions(System.getProperty("tvsama.hwdecode"))
        player.videoSurface().set(Vlc.factory.videoSurfaces().newVideoSurface(object : BufferFormatCallback {
            override fun getBufferFormat(sourceWidth: Int, sourceHeight: Int): BufferFormat {
                val scale = minOf(1.0, MAX_WIDTH.toDouble() / sourceWidth, MAX_HEIGHT.toDouble() / sourceHeight)
                val w = (sourceWidth * scale).toInt().coerceAtLeast(2) and 1.inv()
                val h = (sourceHeight * scale).toInt().coerceAtLeast(2) and 1.inv()
                videoWidth = sourceWidth; videoHeight = sourceHeight
                EventQueue.invokeLater { listeners.forEach { it.onVideoSize(sourceWidth, sourceHeight) } }
                return RV32BufferFormat(w, h)
            }
            override fun newFormatSize(bufferWidth: Int, bufferHeight: Int, displayWidth: Int, displayHeight: Int) {}
            override fun allocatedBuffers(buffers: Array<out ByteBuffer>) {}
        }, object : RenderCallback {
            private var bytes = ByteArray(0)
            override fun lock(mediaPlayer: MediaPlayer) {}
            override fun unlock(mediaPlayer: MediaPlayer) {}
            override fun display(mediaPlayer: MediaPlayer, nativeBuffers: Array<out ByteBuffer>, format: BufferFormat, displayWidth: Int, displayHeight: Int) {
                if (released) return
                // L'interface est en retard (rafale d'images après un changement de position, fenêtre
                // occupée) : l'image est sautée plutôt que mise en file avec ses 8 Mo.
                if (pendingFrames.get() >= 2) return
                val buffer = nativeBuffers[0]
                val size = format.width * format.height * 4
                if (bytes.size != size) bytes = ByteArray(size)
                buffer.rewind(); buffer.get(bytes, 0, size); buffer.rewind()
                val image = Image.makeRaster(ImageInfo(format.width, format.height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE), bytes, format.width * 4)
                pendingFrames.incrementAndGet()
                EventQueue.invokeLater {
                    pendingFrames.decrementAndGet()
                    if (released) { image.close(); return@invokeLater }
                    shown.addLast(image)
                    while (shown.size > 3) shown.removeFirst().close()
                    frame.value = image
                    frameVersion.longValue++
                    if (!firstFrame) { firstFrame = true; listeners.forEach { it.onFirstFrame() } }
                }
            }
        }, true))
        player.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
            override fun opening(mediaPlayer: MediaPlayer) = state(STATE_BUFFERING)
            override fun buffering(mediaPlayer: MediaPlayer, newCache: Float) {
                bufferingPercent = newCache
                if (newCache < 100f && playbackState != STATE_ENDED) state(STATE_BUFFERING)
                else if (newCache >= 100f && playbackState == STATE_BUFFERING && length > 0) state(STATE_READY)
            }
            override fun playing(mediaPlayer: MediaPlayer) { state(STATE_READY); playingChanged(true) }
            override fun paused(mediaPlayer: MediaPlayer) { state(STATE_READY); playingChanged(false) }
            override fun stopped(mediaPlayer: MediaPlayer) { playingChanged(false) }
            override fun finished(mediaPlayer: MediaPlayer) { lastTime = length; playingChanged(false); state(STATE_ENDED) }
            override fun timeChanged(mediaPlayer: MediaPlayer, newTime: Long) { lastTime = newTime }
            override fun lengthChanged(mediaPlayer: MediaPlayer, newLength: Long) {
                length = newLength
                EventQueue.invokeLater { listeners.forEach { it.onLength(newLength) } }
                if (playbackState == STATE_BUFFERING && bufferingPercent >= 100f) state(STATE_READY)
            }
            override fun elementaryStreamAdded(mediaPlayer: MediaPlayer, type: TrackType, id: Int) = tracksChanged()
            override fun elementaryStreamSelected(mediaPlayer: MediaPlayer, type: TrackType, id: Int) = tracksChanged()
            override fun elementaryStreamDeleted(mediaPlayer: MediaPlayer, type: TrackType, id: Int) = tracksChanged()
            override fun mediaPlayerReady(mediaPlayer: MediaPlayer) {
                val seek = pendingSeek
                if (seek > 0) { pendingSeek = -1; mediaPlayer.submit { mediaPlayer.controls().setTime(seek) } }
                state(STATE_READY)
            }
            override fun error(mediaPlayer: MediaPlayer) {
                Vlc.log("erreur libVLC sur $mrl")
                playingChanged(false)
                EventQueue.invokeLater { listeners.forEach { it.onError("ERROR_CODE_IO_UNSPECIFIED") } }
                state(STATE_IDLE)
            }
        })
    }

    private var tracksPosted = false
    private fun tracksChanged() {
        if (tracksPosted) return
        tracksPosted = true
        // Plusieurs flux arrivent à la suite : un seul avis, une fois la liste stable.
        javax.swing.Timer(400) { tracksPosted = false; if (!released) listeners.forEach { it.onTracksChanged() } }.apply { isRepeats = false; start() }
    }

    private fun state(value: Int) {
        if (playbackState == value) return
        Vlc.log("état $value (position ${lastTime} / $length)")
        playbackState = value
        EventQueue.invokeLater { if (!released) listeners.forEach { it.onStateChanged(value) } }
    }

    private var lastPlaying = false
    private fun playingChanged(value: Boolean) {
        if (lastPlaying == value) return
        lastPlaying = value
        EventQueue.invokeLater { if (!released) listeners.forEach { it.onIsPlayingChanged(value) } }
    }

    fun addListener(listener: Listener) { listeners.add(listener) }
    fun removeListener(listener: Listener) { listeners.remove(listener) }

    /** Charge [url] (adresse du proxy, fichier ou flux local) et ses sous-titres externes. */
    fun setMedia(url: String, subtitles: List<String>, startAt: Long) {
        mrl = url
        subtitleSlaves = subtitles
        pendingSeek = startAt
    }

    fun prepare() {
        val url = mrl ?: return
        if (released) return
        firstFrame = false
        fr.nekotv.desktop.PlaybackGuard.started()
        val start = pendingSeek.takeIf { it > 0 } ?: lastTime.takeIf { it > 0 }
        val startOptions = start?.let { arrayOf(":start-time=${it / 1000.0}") } ?: emptyArray()
        pendingSeek = -1
        state(STATE_BUFFERING)
        Vlc.log("ouverture $url (lecture=${playWhenReady}, début=${start})")
        player.submit {
            if (playWhenReady) player.media().play(url, *(options + startOptions)) else player.media().startPaused(url, *(options + startOptions))
            subtitleSlaves.forEachIndexed { index, sub -> player.media().addSlave(MediaSlaveType.SUBTITLE, sub, index == 0 && selectFirstSubtitle) }
        }
    }

    @Volatile var selectFirstSubtitle = false

    fun play() { playWhenReady = true }
    fun pause() { playWhenReady = false }
    fun stop() { playWhenReady = false; player.submit { player.controls().stop() }; state(STATE_IDLE) }
    fun seekTo(positionMs: Long) {
        lastTime = positionMs.coerceAtLeast(0)
        if (playbackState == STATE_ENDED && positionMs < length) state(STATE_READY)
        player.submit { player.controls().setTime(positionMs.coerceAtLeast(0)) }
    }

    val isPlaying: Boolean get() = !released && lastPlaying
    val currentPosition: Long get() = if (released) lastTime else player.status().time().takeIf { it >= 0 }?.also { lastTime = it } ?: lastTime
    val duration: Long get() = if (length > 0) length else Long.MIN_VALUE + 1
    /** libVLC ne publie pas sa réserve : estimée à partir de la mise en cache réseau. */
    val totalBufferedDuration: Long get() = if (bufferingPercent >= 100f && lastPlaying) 15_000L else (bufferingPercent * 150).toLong()

    var speed: Float
        get() = player.status().rate()
        set(value) { player.submit { player.controls().setRate(value) } }

    var volume: Int
        get() = player.audio().volume()
        set(value) { player.submit { player.audio().setVolume(value.coerceIn(0, 200)) } }

    fun audioTracks(): List<EngineTrack> {
        if (released) return emptyList()
        val info = runCatching { player.media().info().audioTracks() }.getOrDefault(emptyList())
        val current = player.audio().track()
        return player.audio().trackDescriptions().filter { it.id() >= 0 }.map { d ->
            val language = info.firstOrNull { it.id() == d.id() }?.language()?.takeIf { it.isNotBlank() }
                ?: Regex("\\[([A-Za-z]{2,3})\\]").find(d.description())?.groupValues?.get(1)
            EngineTrack(d.id(), 1, d.description(), language, d.id() == current)
        }
    }

    fun textTracks(): List<EngineTrack> {
        if (released) return emptyList()
        val info = runCatching { player.media().info().textTracks() }.getOrDefault(emptyList())
        val current = player.subpictures().track()
        return player.subpictures().trackDescriptions().filter { it.id() >= 0 }.map { d ->
            val language = info.firstOrNull { it.id() == d.id() }?.language()?.takeIf { it.isNotBlank() }
                ?: Regex("\\[([A-Za-z]{2,3})\\]").find(d.description())?.groupValues?.get(1)
            EngineTrack(d.id(), 3, d.description(), language, d.id() == current)
        }
    }

    /** Sous-titre externe ajouté en cours de lecture (OpenSubtitles). */
    fun addSubtitle(url: String, select: Boolean) {
        if (released) return
        player.submit { player.media().addSlave(MediaSlaveType.SUBTITLE, url, select) }
    }

    fun selectAudio(id: Int) { player.submit { player.audio().setTrack(id) } }
    fun selectText(id: Int) { player.submit { player.subpictures().setTrack(id) } }
    fun disableText() { player.submit { player.subpictures().setTrack(-1) } }

    @Volatile private var releaser: Thread? = null

    /**
     * Waits for libVLC to finish closing. A process that exits while libVLC is still closing can
     * hang under Windows; the app does not need this (the JVM waits for the thread before it ends).
     */
    fun awaitReleased(timeoutMs: Long) { releaser?.join(timeoutMs) }

    fun release() {
        if (released) return
        released = true
        fr.nekotv.desktop.PlaybackGuard.stopped()
        listeners.clear()
        val p = player
        releaser = Thread({ runCatching { p.controls().stop() }; runCatching { p.release() } }, "tvsama-vlc-release").also { it.start() }
        frame.value = null
        EventQueue.invokeLater { while (shown.isNotEmpty()) shown.removeFirst().close() }
    }
}
