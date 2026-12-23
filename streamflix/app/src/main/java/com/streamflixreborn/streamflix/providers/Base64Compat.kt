package com.streamflixreborn.streamflix.providers

/**
 * Base64 decoding that is safe in every runtime.
 *
 * Provider objects are constructed eagerly when [Provider.providers] is initialised, which
 * happens in plain JVM unit tests where `android.util.Base64` is only a stub that throws
 * `RuntimeException: Method decode ... not mocked`. Using `java.util.Base64` (available on
 * Android API 26+ and on the JVM) keeps those static initialisers crash-free so provider
 * parsing can be unit tested without Robolectric.
 */
internal object Base64Compat {
    fun decode(value: String): ByteArray = java.util.Base64.getDecoder().decode(value)

    fun decodeUtf8(value: String): String = decode(value).toString(Charsets.UTF_8)

    /** Concatenation helper: decodes each part in order and joins the UTF-8 results. */
    fun decodeUtf8(vararg parts: String): String = parts.joinToString("") { decodeUtf8(it) }

    fun encodeUtf8(value: String): String =
        java.util.Base64.getEncoder().encodeToString(value.toByteArray(Charsets.UTF_8))
}