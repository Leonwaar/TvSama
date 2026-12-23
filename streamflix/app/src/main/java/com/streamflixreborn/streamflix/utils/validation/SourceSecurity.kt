package com.streamflixreborn.streamflix.utils.validation

import java.net.InetAddress
import java.net.URI

/** URL policy shared by adapters before any redirect or media probe. */
object SourceSecurity {
    private val allowedSchemes = setOf("https", "http")
    private val blockedHosts = setOf("localhost", "localhost.localdomain")

    fun isSafe(url: String, allowedHosts: Set<String> = emptySet()): Boolean = runCatching {
        val uri = URI(url)
        val host = uri.host?.lowercase() ?: return@runCatching false
        if (uri.scheme.lowercase() !in allowedSchemes || uri.userInfo != null) return@runCatching false
        if (host in blockedHosts || host.endsWith(".local") || host.endsWith(".internal")) return@runCatching false
        if (allowedHosts.isNotEmpty() && host !in allowedHosts.map(String::lowercase)) return@runCatching false
        val address = InetAddress.getByName(host)
        !(address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress || address.isSiteLocalAddress)
    }.getOrDefault(false)

    fun redirectAllowed(from: String, to: String, allowedHosts: Set<String>, hops: Int): Boolean =
        hops < 5 && isSafe(to, allowedHosts) && runCatching { URI(from).scheme == URI(to).scheme || URI(to).scheme == "https" }.getOrDefault(false)
}
