package fr.nekotv

import android.content.SharedPreferences
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Ce que chaque site a réellement fait, gardé sur l'appareil d'un lancement à l'autre.
 *
 * Un site qui répond passe devant ; un site qui échoue de suite passe derrière ; un site mort depuis
 * des jours (fermé, domaine saisi, structure changée) est mis en sommeil : il n'est plus interrogé à
 * chaque recherche, ce qui épargne le projecteur, mais il est réessayé toutes les 12 heures et se
 * réveille dès qu'il répond, ou dès qu'une nouvelle adresse est trouvée pour lui.
 */
internal object ProviderReliability {
    data class Record(val okAt: Long = 0, val failAt: Long = 0, val streak: Int = 0)

    internal const val FAILING_STREAK = 2
    internal const val SLEEP_STREAK = 5
    internal const val SLEEP_AFTER_MS = 3 * 24 * 60 * 60_000L
    internal const val RETRY_EVERY_MS = 12 * 60 * 60_000L
    private const val KEY = "provider_reliability"
    private const val SAVE_OK_EVERY_MS = 60 * 60_000L

    private val records = ConcurrentHashMap<String, Record>()
    @Volatile private var loadedFrom: SharedPreferences? = null

    private fun ensure(prefs: SharedPreferences?) {
        if (prefs == null || loadedFrom === prefs) return
        synchronized(this) {
            if (loadedFrom === prefs) return
            records.clear()
            runCatching {
                val json = JSONObject(prefs.getString(KEY, null) ?: "{}")
                json.keys().forEach { name ->
                    val o = json.getJSONObject(name)
                    records[name] = Record(o.optLong("ok"), o.optLong("fail"), o.optInt("n"))
                }
            }
            loadedFrom = prefs
        }
    }

    private fun save(prefs: SharedPreferences?) {
        prefs ?: return
        val json = JSONObject()
        records.forEach { (name, r) -> json.put(name, JSONObject().put("ok", r.okAt).put("fail", r.failAt).put("n", r.streak)) }
        prefs.edit().putString(KEY, json.toString()).apply()
    }

    /** Last time any site answered: without it, a failure says more about the network than the site. */
    @Volatile internal var anyOkAt = 0L
    internal const val NETWORK_PROOF_MS = 10 * 60_000L

    fun record(prefs: SharedPreferences?, name: String, ok: Boolean, now: Long = System.currentTimeMillis()) {
        ensure(prefs)
        if (ok) anyOkAt = now
        // Offline device, Wi-Fi down, DNS outage: every site fails at once and none is to blame.
        else if (now - anyOkAt > NETWORK_PROOF_MS || now < anyOkAt) return
        val old = records[name] ?: Record()
        val updated = if (ok) old.copy(okAt = now, streak = 0) else old.copy(failAt = now, streak = old.streak + 1)
        records[name] = updated
        // Successes are frequent: written when they change something, or once an hour.
        if (!ok || old.streak > 0 || now - old.okAt >= SAVE_OK_EVERY_MS) save(prefs)
    }

    /** A new address was found for the site: give it a fresh chance at once. */
    fun reset(prefs: SharedPreferences?, name: String) {
        ensure(prefs)
        if (records.remove(name) != null) save(prefs)
    }

    fun get(prefs: SharedPreferences?, name: String): Record { ensure(prefs); return records[name] ?: Record() }

    fun failing(record: Record) = record.streak >= FAILING_STREAK

    /** Dead for days: skipped, except once every 12 hours. */
    fun sleeping(record: Record, now: Long = System.currentTimeMillis()) =
        record.streak >= SLEEP_STREAK && now - record.okAt >= SLEEP_AFTER_MS && now - record.failAt < RETRY_EVERY_MS

    /** Working sites first (in the given order), failing ones after, sleeping ones left out. */
    fun <T> arrange(items: List<T>, name: (T) -> String, record: (String) -> Record, now: Long = System.currentTimeMillis()): List<T> {
        // Never an empty list because everything sleeps (offline device, network outage): try them all.
        val awake = items.filterNot { sleeping(record(name(it)), now) }.ifEmpty { items }
        return awake.filterNot { failing(record(name(it))) } + awake.filter { failing(record(name(it))) }
    }
}
