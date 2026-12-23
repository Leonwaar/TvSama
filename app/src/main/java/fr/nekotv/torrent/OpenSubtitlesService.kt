package fr.nekotv.torrent

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import fr.nekotv.VideoSubtitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Service OpenSubtitles : permet de télécharger des sous-titres français pour une source VO
 * qui n'en possède pas nativement.
 *
 * Utilise le module public OpenSubtitles v3 de Stremio avec un identifiant IMDb.
 * La clé personnelle OpenSubtitles reste un secours pour les titres sans résultat public.
 */
class OpenSubtitlesService(private val context: Context) {

    private val client = OkHttpClient.Builder().callTimeout(12, TimeUnit.SECONDS).build()
    private val prefs: SharedPreferences by lazy {
        context.getSharedPreferences("tvsama_settings", Context.MODE_PRIVATE)
    }

    private val subCacheDir: File by lazy {
        File(context.cacheDir, "subtitles").apply { mkdirs() }
    }

    companion object {
        const val BASE_URL = "https://api.opensubtitles.com/api/v1"

        /**
         * Clé API OpenSubtitles par défaut. OpenSubtitles exige une clé personnelle gratuite
         * (créée sur opensubtitles.com → API). Laissez vide pour ne rien envoyer, ou collez
         * votre clé dans les réglages : elle sera mémorisée et utilisée automatiquement.
         */
        const val DEFAULT_PUBLIC_API_KEY = ""
    }

    /** Clé API OpenSubtitles v7 : clé enregistrée, sinon clé par défaut. */
    private val apiKey: String?
        get() = prefs.getString("opensubtitles_api_key", null)?.takeIf { it.isNotBlank() }
            ?: DEFAULT_PUBLIC_API_KEY.takeIf { it.isNotBlank() }

    /** The official Stremio OpenSubtitles addon exposes subtitle URLs without a personal API key. */
    suspend fun findFrenchSubtitleOptions(
        imdbId: String?, title: String, seasonNumber: Int? = null, episodeNumber: Int? = null
    ): List<VideoSubtitle> = withContext(Dispatchers.IO) {
        val id = imdbId?.takeIf { it.matches(Regex("tt[0-9]+")) }
        if (id != null) {
            val series = (seasonNumber ?: 0) > 0 && (episodeNumber ?: 0) > 0
            val resourceId = if (series) "$id:$seasonNumber:$episodeNumber" else id
            val type = if (series) "series" else "movie"
            val url = "https://opensubtitles-v3.strem.io/subtitles/$type/$resourceId.json"
            val response = try { client.newCall(Request.Builder().url(url)
                .header("User-Agent", "TvSama/1.0").build()).execute() } catch (_: Exception) { null }
            val json = try { response?.use { if (it.isSuccessful) it.body?.string() else null } }
                catch (_: Exception) { null }
            if (json != null) {
                val options = try { parseStremioFrench(json) } catch (_: Exception) { emptyList() }
                if (options.isNotEmpty()) return@withContext options
            }
        }
        listOfNotNull(findFrenchSubtitles(title, seasonNumber, episodeNumber))
    }

    internal fun parseStremioFrench(json: String): List<VideoSubtitle> {
        val entries = JSONObject(json).optJSONArray("subtitles") ?: return emptyList()
        return (0 until entries.length()).mapNotNull { index ->
            val entry = entries.optJSONObject(index) ?: return@mapNotNull null
            if (entry.optString("lang") !in listOf("fra", "fre", "fr")) return@mapNotNull null
            val url = entry.optString("url").toHttpUrlOrNull()
                ?.takeIf { it.isHttps && it.host.endsWith(".strem.io") } ?: return@mapNotNull null
            val name = entry.optString("subtitleFileName").takeIf { it.isNotBlank() }
                ?: "Sous-titres français"
            VideoSubtitle(url.toString(), "fr", "Français · ${name.take(55)}", "application/x-subrip")
        }.distinctBy { it.url }.take(5)
    }

    /**
     * Recherche et télécharge les sous-titres français pour un contenu donné.
     * Retourne l'URL locale du fichier de sous-titres ou null si aucun trouvé.
     *
     * @param title Titre du film/série
     * @param seasonNumber Numéro de saison (optionnel)
     * @param episodeNumber Numéro d'épisode (optionnel)
     */
    suspend fun findFrenchSubtitles(
        title: String,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null
    ): VideoSubtitle? = withContext(Dispatchers.IO) {
        if (apiKey.isNullOrBlank()) return@withContext null

        val query = "$BASE_URL/subtitles".toHttpUrlOrNull()!!.newBuilder()
            .addQueryParameter("query", title.trim())
            .addQueryParameter("languages", "fr")
            .apply {
                seasonNumber?.takeIf { it > 0 }?.let { addQueryParameter("season_number", it.toString()) }
                episodeNumber?.takeIf { it > 0 }?.let { addQueryParameter("episode_number", it.toString()) }
            }.build()

        val response = try {
            val request = Request.Builder()
                .url(query)
                .header("Api-Key", apiKey!!)
                .header("User-Agent", "TvSama/1.0")
                .build()
            client.newCall(request).execute()
        } catch (_: Exception) {
            null
        }

        val json = try { response?.use { if (it.isSuccessful) it.body?.string() else null } }
            catch (_: Exception) { null } ?: return@withContext null
        val fileId = try { selectFrenchFileId(json) } catch (_: Exception) { null }
            ?: return@withContext null
        downloadSubtitle(fileId)
    }

    internal fun selectFrenchFileId(json: String): Long? {
        val data = JSONObject(json).optJSONArray("data") ?: return null
        for (i in 0 until data.length()) {
            val attributes = data.optJSONObject(i)?.optJSONObject("attributes") ?: continue
            if (attributes.optString("language") !in listOf("fr", "fra")) continue
            val files = attributes.optJSONArray("files") ?: continue
            for (j in 0 until files.length()) {
                val fileId = files.optJSONObject(j)?.optLong("file_id") ?: continue
                if (fileId > 0) return fileId
            }
        }
        return null
    }

    private suspend fun downloadSubtitle(fileId: Long): VideoSubtitle? = withContext(Dispatchers.IO) {
        try {
            val localFile = File(subCacheDir, "subtitle-$fileId.srt")
            if (localFile.length() == 0L) {
                val body = JSONObject().put("file_id", fileId).put("sub_format", "srt")
                    .toString().toRequestBody("application/json".toMediaType())
                val request = Request.Builder().url("$BASE_URL/download").post(body)
                    .header("Api-Key", apiKey!!).header("User-Agent", "TvSama/1.0").build()
                val link = client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@withContext null
                    JSONObject(response.body?.string().orEmpty()).optString("link")
                }.toHttpUrlOrNull()?.takeIf { it.isHttps } ?: return@withContext null
                client.newCall(Request.Builder().url(link).build()).execute().use { response ->
                    if (!response.isSuccessful) return@withContext null
                    response.body?.byteStream()?.use { input -> localFile.outputStream().use(input::copyTo) }
                }
            }
            if (localFile.length() == 0L) return@withContext null
            VideoSubtitle(Uri.fromFile(localFile).toString(), "fr", "Français (OpenSubtitles)", "application/x-subrip")
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Vérifie si une source contient déjà des sous-titres français.
     */
    fun hasFrenchSubtitles(subtitles: List<String>): Boolean {
        return subtitles.any { it.lowercase().contains("fr") || it.lowercase().contains("french") }
    }

    /**
     * Vérifie si une clé API OpenSubtitles est configurée.
     */
    fun isConfigured(): Boolean = apiKey?.isNotBlank() == true

    /**
     * Définit la clé API OpenSubtitles.
     */
    fun setApiKey(key: String?) {
        prefs.edit().putString("opensubtitles_api_key", key.orEmpty()).apply()
    }
}
