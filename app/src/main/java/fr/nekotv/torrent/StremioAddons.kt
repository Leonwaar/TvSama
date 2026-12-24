package fr.nekotv.torrent

import android.content.SharedPreferences
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.json.JSONObject

/**
 * Les extensions Stremio qui fournissent des torrents (protocole public `/stream/{type}/{id}.json`).
 *
 * Une instance meurt, une autre apparaît : TvSama ne dépend d'aucune en particulier.
 * - plusieurs sont interrogées à la fois et leurs réponses fusionnées (même torrent = une seule source) ;
 * - chaque réponse est notée et la note est gardée sur l'appareil : les instances qui répondent passent
 *   devant, celles qui échouent sans cesse sont mises de côté puis ressondées une fois par jour ;
 * - au repos, la collection publique de Stremio est relue (une fois par semaine) : une extension
 *   inconnue qui renvoie de vrais torrents sur un film de référence rejoint la liste toute seule.
 */
internal object StremioAddons {
    /** Instances connues au moment de la version ; les découvertes s'y ajoutent. */
    val SEEDS = listOf(
        "https://torrentio.strem.fun/providers=yts,eztv,rarbg,1337x,thepiratebay,kickasstorrents,torrentgalaxy,magnetdl,horriblesubs,nyaasi,tokyotosho,anidex,torrent9,nekobt",
        "https://addon.peerflix.mov",
        "https://torrentio.eu.org",
        "https://torrentio.stream",
    )
    const val COLLECTION_URL = "https://api.strem.io/addonscollection.json"
    /** Un film très répandu : toute extension de torrents généraliste en connaît des versions. */
    const val REFERENCE_MOVIE = "tt1375666"

    internal const val PREF_HEALTH = "stremio_addon_health"
    internal const val PREF_COLLECTION_AT = "stremio_collection_checked_at"
    private const val DAY = 24 * 60 * 60_000L
    internal const val DEAD_AFTER_FAILURES = 3
    internal const val MAX_DISCOVERED = 12
    /** Extensions interrogées pour un titre (le projecteur est modeste). */
    const val QUERIED = 3

    data class Health(val okAt: Long = 0, val failAt: Long = 0, val failures: Int = 0, val discovered: Boolean = false) {
        fun dead() = failures >= DEAD_AFTER_FAILURES
        fun lastTry() = maxOf(okAt, failAt)
    }

    fun base(url: String) = url.substringBefore("/manifest.json").trimEnd('/')

    // ---- état sur l'appareil ----
    private val lock = Any()

    fun load(prefs: SharedPreferences?): Map<String, Health> = runCatching {
        val raw = prefs?.getString(PREF_HEALTH, null) ?: return emptyMap()
        val json = JSONObject(raw)
        json.keys().asSequence().associateWith { key ->
            val o = json.getJSONObject(key)
            Health(o.optLong("ok"), o.optLong("fail"), o.optInt("n"), o.optBoolean("d"))
        }
    }.getOrDefault(emptyMap())

    private fun save(prefs: SharedPreferences, health: Map<String, Health>) {
        val json = JSONObject()
        health.forEach { (k, h) -> json.put(k, JSONObject().put("ok", h.okAt).put("fail", h.failAt).put("n", h.failures).put("d", h.discovered)) }
        prefs.edit().putString(PREF_HEALTH, json.toString()).apply()
    }

    fun record(prefs: SharedPreferences?, url: String, ok: Boolean, now: Long = System.currentTimeMillis()) {
        prefs ?: return
        synchronized(lock) {
            val all = load(prefs).toMutableMap()
            val key = base(url)
            val old = all[key] ?: Health()
            all[key] = if (ok) old.copy(okAt = now, failures = 0) else old.copy(failAt = now, failures = old.failures + 1)
            save(prefs, all)
        }
    }

    /**
     * Ordre d'essai : l'adresse choisie dans les réglages, puis les instances vivantes (la plus
     * récemment fiable d'abord), puis les mortes dont le dernier essai date d'au moins un jour.
     */
    fun order(configured: String, health: Map<String, Health>, now: Long = System.currentTimeMillis()): List<String> {
        val all = (listOf(base(configured)) + SEEDS.map(::base) + health.keys).distinct()
        fun h(url: String) = health[url] ?: Health()
        val alive = all.filterNot { h(it).dead() }
        val retry = all.filter { h(it).dead() && now - h(it).lastTry() >= DAY }
        val first = base(configured).takeIf { it in alive }
        val rest = (alive - setOfNotNull(first)).sortedWith(
            compareByDescending<String> { h(it).okAt > 0 }.thenByDescending { h(it).okAt }.thenBy { all.indexOf(it) })
        return listOfNotNull(first) + rest + (retry - setOfNotNull(first)).sortedBy { h(it).lastTry() }
    }

    /** Une extension de la collection est candidate si elle sert des flux de films et séries par id IMDb, sans réglage. */
    fun candidate(entry: JsonObject): String? = runCatching {
        val transport = entry.get("transportUrl")?.asString ?: return null
        if (!transport.startsWith("https://") || !transport.endsWith("/manifest.json")) return null
        val manifest = entry.getAsJsonObject("manifest") ?: return null
        val resources = manifest.getAsJsonArray("resources")?.map { if (it.isJsonPrimitive) it.asString else it.asJsonObject.get("name")?.asString }.orEmpty()
        if ("stream" !in resources) return null
        val types = manifest.getAsJsonArray("types")?.map { it.asString }.orEmpty()
        if ("movie" !in types || "series" !in types) return null
        val prefixes = manifest.getAsJsonArray("idPrefixes")?.map { it.asString }
        if (prefixes != null && prefixes.none { it == "tt" }) return null
        val hints = manifest.getAsJsonObject("behaviorHints")
        if (hints?.get("configurationRequired")?.asBoolean == true) return null
        base(transport)
    }.getOrNull()

    fun candidates(collection: String): List<String> = runCatching {
        JsonParser.parseString(collection).asJsonArray.filter { it.isJsonObject }.mapNotNull { candidate(it.asJsonObject) }.distinct()
    }.getOrDefault(emptyList())

    /** Une vraie extension de torrents répond au film de référence par au moins un infoHash. */
    fun servesTorrents(body: String?): Boolean = runCatching {
        JsonParser.parseString(body ?: return false).asJsonObject.getAsJsonArray("streams")
            ?.any { it.isJsonObject && it.asJsonObject.get("infoHash")?.asString?.isNotBlank() == true } == true
    }.getOrDefault(false)

    /** Réponse saine (même vide : le titre peut manquer) : un objet JSON avec un tableau `streams`. */
    fun answered(body: String?): Boolean = runCatching {
        JsonParser.parseString(body ?: return false).asJsonObject.getAsJsonArray("streams") != null
    }.getOrDefault(false)

    /**
     * Entretien au repos : relit la collection une fois par semaine et sonde les instances dont le
     * dernier essai date d'un jour (vivantes comme mortes). [fetch] renvoie le corps d'une réponse 200, sinon null.
     */
    fun maintain(prefs: SharedPreferences, fetch: (String) -> String?, now: Long = System.currentTimeMillis()) {
        val known = load(prefs)
        val toProbe = linkedSetOf<String>()
        (SEEDS.map(::base) + known.keys).filter { now - (known[it]?.lastTry() ?: 0) >= DAY }.forEach { toProbe += it }
        if (prefs.getLong(PREF_COLLECTION_AT, 0) == 0L || now - prefs.getLong(PREF_COLLECTION_AT, 0) >= 7 * DAY || now < prefs.getLong(PREF_COLLECTION_AT, 0)) {
            fetch(COLLECTION_URL)?.let { body ->
                prefs.edit().putLong(PREF_COLLECTION_AT, now).apply()
                val discovered = known.count { it.value.discovered }
                candidates(body).filter { it !in known && it !in SEEDS.map(::base) }.take((MAX_DISCOVERED - discovered).coerceAtLeast(0)).forEach { toProbe += it }
            }
        }
        for (url in toProbe) {
            val ok = servesTorrents(fetch("$url/stream/movie/$REFERENCE_MOVIE.json"))
            val isNew = url !in known && url !in SEEDS.map(::base)
            if (isNew && !ok) continue // une extension inconnue qui ne sert pas de torrents n'est pas retenue
            synchronized(lock) {
                val all = load(prefs).toMutableMap()
                val old = all[url] ?: Health(discovered = isNew)
                all[url] = if (ok) old.copy(okAt = now, failures = 0) else old.copy(failAt = now, failures = old.failures + 1)
                // Une découverte morte depuis un mois est oubliée.
                all.entries.removeIf { (k, h) -> h.discovered && h.dead() && now - h.okAt > 30 * DAY && k !in SEEDS.map(::base) }
                save(prefs, all)
            }
        }
    }
}
