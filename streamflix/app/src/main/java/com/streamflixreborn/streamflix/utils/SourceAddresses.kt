package com.streamflixreborn.streamflix.utils

import android.content.Context
import com.streamflixreborn.streamflix.StreamFlixApp
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor

/** Persisted routing applies even to clients and favourites created before a domain change. */
object SourceAddresses {
    var testPreferences: android.content.SharedPreferences? = null

    private val preferences get() = testPreferences
        ?: try { StreamFlixApp.instance.getSharedPreferences("source_addresses", Context.MODE_PRIVATE) }
        catch (_: Exception) {
            object : android.content.SharedPreferences {
                override fun getString(key: String, defValue: String?): String? = defValue
                override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? = defValues
                override fun getAll(): Map<String, *> = emptyMap<String, Any>()
                override fun contains(key: String): Boolean = false
                override fun edit(): android.content.SharedPreferences.Editor =
                    object : android.content.SharedPreferences.Editor {
                        override fun putString(key: String, value: String?): android.content.SharedPreferences.Editor = this
                        override fun putStringSet(key: String, values: Set<String>?): android.content.SharedPreferences.Editor = this
                        override fun putInt(key: String, value: Int): android.content.SharedPreferences.Editor = this
                        override fun putLong(key: String, value: Long): android.content.SharedPreferences.Editor = this
                        override fun putFloat(key: String, value: Float): android.content.SharedPreferences.Editor = this
                        override fun putBoolean(key: String, value: Boolean): android.content.SharedPreferences.Editor = this
                        override fun remove(key: String): android.content.SharedPreferences.Editor = this
                        override fun clear(): android.content.SharedPreferences.Editor = this
                        override fun commit(): Boolean = true
                        override fun apply() {}
                    }
                override fun registerOnSharedPreferenceChangeListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener) {}
                override fun unregisterOnSharedPreferenceChangeListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener) {}
                override fun getInt(key: String, defValue: Int): Int = defValue
                override fun getLong(key: String, defValue: Long): Long = defValue
                override fun getFloat(key: String, defValue: Float): Float = defValue
                override fun getBoolean(key: String, defValue: Boolean): Boolean = defValue
            }
        }
    fun current(name: String, fallback: String): String = try {
        val saved = preferences.getString("provider:$name", null)
        if (name == "Anime-Sama" && saved?.trimEnd('/') == "https://anime-sama.to" &&
            fallback.trimEnd('/') == "https://anime-sama.tv") {
            update(name, saved, fallback)
            fallback
        } else saved ?: fallback
    }
        catch (_: UninitializedPropertyAccessException) { fallback }
    fun pending(name: String): String? = preferences.getString("pending:$name", null)

    /** Every address this site has had on this device (origins only): sites often come back to an older one. */
    fun knownOrigins(name: String): Set<String> = try {
        preferences.getStringSet("origins:$name", emptySet()).orEmpty()
    } catch (_: UninitializedPropertyAccessException) { emptySet() }

    /** An address the user typed: kept as is, the automatic directories no longer replace it. */
    fun custom(name: String): String? = preferences.getString("custom:$name", null)
    fun pinCustom(name: String, address: String) { preferences.edit().putString("custom:$name", address.trimEnd('/') + "/").apply() }
    fun unpinCustom(name: String) { preferences.edit().remove("custom:$name").apply() }
    fun clearPending(name: String) { preferences.edit().remove("pending:$name").apply() }
    fun rememberPending(name: String, address: String) {
        val url = address.toHttpUrlOrNull() ?: return
        if (url.isHttps && url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null)
            preferences.edit().putString("pending:$name", url.toString()).apply()
    }

    /** Root-based adapters replace old external page bases without stripping saved content paths. */
    @Synchronized
    fun root(name: String, fallback: String): String = try {
        val saved = current(name, fallback).toHttpUrlOrNull()
        if (saved == null || saved.scheme != "https" || saved.username.isNotEmpty() || saved.password.isNotEmpty()) fallback
        else {
            val base = saved.newBuilder().encodedPath("/").query(null).fragment(null).build().toString()
            val bases = preferences.getStringSet("bases:$name", emptySet()).orEmpty()
            val pageBases = bases.filter { it.toHttpUrlOrNull()?.encodedPath?.trim('/')?.isNotEmpty() == true }
            if (saved.toString() != base || pageBases.isNotEmpty()) {
                val origins = (bases + saved.toString() + preferences.getStringSet("origins:$name", emptySet()).orEmpty()).mapNotNull {
                    it.toHttpUrlOrNull()?.newBuilder()?.encodedPath("/")?.query(null)?.fragment(null)?.build()?.toString()?.trimEnd('/')
                }.toSet()
                val editor = preferences.edit().putString("provider:$name", base)
                    .putStringSet("bases:$name", origins).putStringSet("origins:$name", origins)
                pageBases.forEach { editor.remove("route:${it.trimEnd('/')}") }
                origins.forEach { editor.putString("route:$it", base) }
                editor.apply()
                routesChanged()
            }
            base
        }
    } catch (_: UninitializedPropertyAccessException) { fallback }

    @Synchronized
    fun update(name: String, previous: String, replacement: String): Boolean {
        val old = previous.toHttpUrlOrNull() ?: return false
        val target = replacement.toHttpUrlOrNull() ?: return false
        if (target.scheme != "https" || target.username.isNotEmpty() || target.password.isNotEmpty() || target.query != null || target.fragment != null) return false
        val normalized = target.toString().trimEnd('/') + "/"
        val editor = preferences.edit().putString("provider:$name", normalized).remove("pending:$name")
        // Keep all historical bases so saved favourites survive several rotations.
        val key = "bases:$name"
        val bases = preferences.getStringSet(key, emptySet()).orEmpty() + old.toString().trimEnd('/') + previous.trimEnd('/')
        editor.putStringSet(key, bases)
        val originsKey = "origins:$name"
        val origins = preferences.getStringSet(originsKey, emptySet()).orEmpty() + bases.mapNotNull {
            it.toHttpUrlOrNull()?.newBuilder()?.encodedPath("/")?.query(null)?.fragment(null)?.build()?.toString()?.trimEnd('/')
        }
        editor.putStringSet(originsKey, origins)
        val targetOrigin = target.newBuilder().encodedPath("/").query(null).fragment(null).build().toString()
        origins.forEach { editor.putString("route:$it", targetOrigin) }
        bases.forEach { base ->
            editor.putString("route:$base", if (base.toHttpUrlOrNull()?.encodedPath == "/") targetOrigin else normalized)
        }
        editor.apply()
        routesChanged()
        return true
    }

    /** One parsed route: an old address (host, port, path prefix) and where it now lives. */
    private class Route(val host: String, val port: Int, val prefix: String, val target: okhttp3.HttpUrl)
    private class Routes(val owner: android.content.SharedPreferences, val version: Int, val list: List<Route>, val hosts: Set<String>)
    @Volatile private var routesVersion = 0
    @Volatile private var routes: Routes? = null
    private fun routesChanged() { routesVersion++ }

    /**
     * Routes are read for every poster and request: parse them once per change, not on each call
     * (`getAll()` copies the whole preference map, then every key was parsed again).
     */
    private fun routes(): Routes {
        val owner = preferences
        routes?.takeIf { it.owner === owner && it.version == routesVersion }?.let { return it }
        val version = routesVersion
        val list = owner.all.entries.filter { it.key.startsWith("route:") }.sortedByDescending { it.key.length }.mapNotNull { (key, value) ->
            val old = key.removePrefix("route:").toHttpUrlOrNull() ?: return@mapNotNull null
            val target = (value as? String)?.toHttpUrlOrNull() ?: return@mapNotNull null
            Route(old.host, old.port, old.encodedPath.trimEnd('/'), target)
        }
        return Routes(owner, version, list, list.mapTo(HashSet()) { it.host }).also { routes = it }
    }

    fun rewrite(value: String): String {
        val table = routes()
        if (table.hosts.isEmpty()) return value
        val url = value.toHttpUrlOrNull() ?: return value
        if (url.host !in table.hosts) return value
        for (route in table.list) {
            if (url.host != route.host || url.port != route.port) continue
            val prefix = route.prefix
            if (prefix.isNotEmpty() && url.encodedPath != prefix && !url.encodedPath.startsWith("$prefix/")) continue
            val target = route.target
            val suffix = url.encodedPath.removePrefix(prefix).trimStart('/')
            return url.newBuilder().scheme(target.scheme).host(target.host).port(target.port)
                .encodedPath(target.encodedPath.trimEnd('/') + "/" + suffix).build().toString()
        }
        return value
    }

    val interceptor = Interceptor { chain ->
        val request = chain.request()
        val rewritten = rewrite(request.url.toString())
        val builder = request.newBuilder().url(rewritten)
        for (header in listOf("Referer", "Origin")) request.header(header)?.let { value ->
            val routed = rewrite(value)
            val rewrittenHeader = if (header == "Origin") routed.toHttpUrlOrNull()?.newBuilder()
                ?.encodedPath("/")?.query(null)?.fragment(null)?.build()?.toString()?.trimEnd('/') ?: routed else routed
            builder.header(header, rewrittenHeader)
        }
        if (request.url.host != rewritten.toHttpUrlOrNull()?.host) {
            builder.removeHeader("Cookie").removeHeader("Authorization").removeHeader("Host")
        }
        chain.proceed(builder.build())
    }
}
