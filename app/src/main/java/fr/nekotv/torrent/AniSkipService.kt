package fr.nekotv.torrent

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONException

/**
 * AniSkip : détection des timecodes d'intro/outro pour les animes.
 * Permet de sauter automatiquement l'intro d'un épisode (comme sur Stremio avec l'addon AniSkip).
 *
 * Utilise l'API AniSkip (https://aniskip.moe/) pour récupérer les segments à sauter
 * en fonction de l'anime (Anilist/MAL ID) et du numéro d'épisode.
 */
class AniSkipService(private val context: Context) {

    private val client = OkHttpClient()

    /**
     * Récupère les segments d'intro/outro pour un anime donné.
     *
     * @param animeId ID AniList de l'anime
     * @param episode Numéro de l'épisode
     * @return Liste des segments {start, end} en secondes, ou vide si aucun
     */
    suspend fun getSkipSegments(animeId: Int, episode: Int): List<SkipSegment> = withContext(Dispatchers.IO) {
        try {
            val url = "https://aniskip.moe/api/skip/anime/$animeId/episode/$episode"
            val request = Request.Builder().url(url).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) emptyList()
                else {
                    val body = response.body?.string() ?: ""
                    parseSkipSegments(body)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseSkipSegments(json: String): List<SkipSegment> {
        return try {
            val array = JSONArray(json)
            (0 until array.length()).mapNotNull { index ->
                val obj = array.optJSONObject(index) ?: return@mapNotNull null
                val start = obj.optInt("start", -1)
                val end = obj.optInt("end", -1)
                if (start >= 0 && end > start) SkipSegment(start = start, end = end) else null
            }.sortedBy { it.start }
        } catch (_: JSONException) {
            emptyList()
        }
    }
}

data class SkipSegment(
    val start: Int,  // secondes
    val end: Int     // secondes
)
