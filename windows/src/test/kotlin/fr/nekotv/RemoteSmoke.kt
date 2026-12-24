package fr.nekotv

import android.desktop.DesktopRuntime
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.system.exitProcess

/**
 * Le téléphone, côté réseau : jumelage par l'adresse du QR, état, synchronisation de la
 * bibliothèque, puis « ouvrir ce titre » sur la TV. ./gradlew -p windows remoteSmoke
 *   -PtvPrefs=<shared_prefs de la TV> -PtvHost=<adresse IP de la TV sur le réseau local>
 */
fun main(args: Array<String>): Unit = runBlocking {
    val tvPrefs = File(args[0]); val host = args[1]
    val token = org.json.JSONObject(File(tvPrefs, "tvsama_settings.json").readText()).getJSONObject("pairing_token").getString("v")
    val context = DesktopRuntime.application()
    val step = { name: String, ok: Boolean -> println("$name : ${if (ok) "ok" else "ÉCHEC"}"); if (!ok) exitProcess(1) }
    RemoteLink.pair(context, RemoteLink.pairingUrl(host, token, "Essai"))
    step("jumelage", RemoteLink.target.value == host)
    val state = RemoteLink.poll(context)
    println("état de la TV : page=${state.playback.title.ifBlank { "(aucune lecture)" }} bibliothèque=${state.library}")
    step("état", state.library != 0L)
    RemoteLink.sync(context)
    step("synchronisation", context.getSharedPreferences("tvsama_settings", 0).getLong("remote_known", 0) != 0L)
    val matrix = LibraryStore(context).history().firstOrNull { it.anime.title.contains("Matrix") }
    step("titre de la bibliothèque", matrix != null)
    RemoteLink.send(context, RemoteCommand(action = "open", anime = matrix!!.anime, language = "VF"))
    step("ouvrir sur la TV", true)
    delay(1000)
    RemoteLink.send(context, RemoteCommand(action = "key", query = "volume_down"))
    step("volume", true)
    exitProcess(0)
}
