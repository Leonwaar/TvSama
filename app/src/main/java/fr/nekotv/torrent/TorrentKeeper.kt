package fr.nekotv.torrent

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * La session torrent de la lecture, gardée d'un épisode à l'autre du même pack de saison.
 *
 * Avant, chaque épisode ouvrait sa session et la fermait en partant : l'épisode suivant du même
 * torrent recommençait tout (pairs, métadonnées, début du fichier) et le dossier téléchargé était
 * effacé. Une session rendue reste ouverte quelques dizaines de secondes ; reprise pour le même
 * torrent (même empreinte), elle repart avec ses pairs et ce qui est déjà téléchargé, y compris le
 * début de l'épisode suivant préchargé pendant la lecture ([planPreload]).
 *
 * Une seule session native à la fois (voir [TorrentSession.watching]) : demander un autre torrent
 * ferme d'abord celle qui est gardée.
 */
object TorrentKeeper {
    private class Held(val hash: String?, val session: TorrentSession) {
        var users = 0
        var stop: Job? = null
    }

    private var held: Held? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Temps pendant lequel une session rendue attend l'épisode suivant. */
    fun graceMs(lowResource: Boolean): Long = if (lowResource) 20_000L else 60_000L

    /** La session gardée si elle sert le même torrent, sinon une nouvelle créée par [create]. */
    @Synchronized
    fun acquire(magnet: String, create: () -> TorrentSession): TorrentSession {
        val hash = infoHash(magnet)
        val current = held
        if (current != null && reusable(current.hash, hash, current.session.state.value)) {
            current.stop?.cancel(); current.stop = null
            current.users++
            return current.session
        }
        if (current != null) { held = null; current.stop?.cancel(); stop(current.session) }
        return create().also { held = Held(hash, it).apply { users = 1 } }
    }

    /** La lecture n'utilise plus [session] : elle est fermée après [graceMs] si personne ne la reprend. */
    @Synchronized
    fun release(session: TorrentSession, graceMs: Long) {
        val current = held
        if (current == null || current.session !== session) { stop(session); return }
        current.users = (current.users - 1).coerceAtLeast(0)
        if (current.users > 0) return
        if (session.state.value == TorrentState.Error || graceMs <= 0) { held = null; stop(session); return }
        current.stop?.cancel()
        current.stop = scope.launch {
            delay(graceMs)
            val expired = synchronized(this@TorrentKeeper) {
                (held === current && current.users == 0).also { if (it) held = null }
            }
            if (expired) stop(session)
        }
    }

    /**
     * L'épisode suivant prévu est [fileIndex] de ce torrent : s'il s'agit du pack en cours de lecture,
     * son début est téléchargé en priorité basse une fois l'épisode courant bien avancé, si
     * l'appareil n'est pas déjà chargé. Rien pour un autre torrent.
     */
    @Synchronized
    fun planPreload(magnet: String, fileIndex: Int, runtimeSeconds: Int, lowResource: Boolean, busy: () -> Boolean): Boolean {
        val current = held ?: return false
        val hash = infoHash(magnet) ?: return false
        if (current.hash != hash || fileIndex < 0 || current.users == 0) return false
        current.session.preloadWhenReady(fileIndex, runtimeSeconds, preloadThreshold(lowResource), busy)
        return true
    }

    /** Part du fichier en cours déjà téléchargée avant de précharger le suivant. */
    fun preloadThreshold(lowResource: Boolean): Float = if (lowResource) .85f else .60f

    private fun stop(session: TorrentSession) {
        if (session.state.value != TorrentState.Stopped) runCatching { session.stopSession() }
    }

    internal fun reusable(heldHash: String?, wantedHash: String?, state: TorrentState): Boolean =
        heldHash != null && heldHash == wantedHash && state != TorrentState.Stopped && state != TorrentState.Error

    /**
     * Empreinte du torrent d'un lien magnet, en hexadécimal minuscule (base32 convertie) : deux
     * épisodes d'un même pack ont la même, même si leurs liens diffèrent par les trackers.
     */
    fun infoHash(magnet: String): String? {
        val raw = Regex("(?i)xt=urn:btih:([a-z0-9]+)").find(magnet)?.groupValues?.get(1) ?: return null
        return when (raw.length) {
            40 -> raw.lowercase().takeIf { it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
            32 -> base32ToHex(raw.uppercase())
            else -> null
        }
    }

    private fun base32ToHex(value: String): String? {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        var buffer = 0L; var bits = 0
        val out = StringBuilder()
        for (c in value) {
            val v = alphabet.indexOf(c).takeIf { it >= 0 } ?: return null
            buffer = (buffer shl 5) or v.toLong(); bits += 5
            if (bits >= 8) { bits -= 8; out.append("%02x".format(((buffer shr bits) and 0xFF).toInt())); buffer = buffer and ((1L shl bits) - 1) }
        }
        return out.toString().takeIf { it.length == 40 }
    }
}
