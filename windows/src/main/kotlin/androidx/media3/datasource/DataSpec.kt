package androidx.media3.datasource

import android.net.Uri

/** Requête de données (adresse, plage, en-têtes), comme Media3. */
class DataSpec private constructor(
    @JvmField val uri: Uri,
    @JvmField val position: Long,
    @JvmField val length: Long,
    @JvmField val httpRequestHeaders: Map<String, String>,
    @JvmField val key: String?,
) {
    constructor(uri: Uri) : this(uri, 0, androidx.media3.common.C.LENGTH_UNSET, emptyMap(), null)

    fun withAdditionalHeaders(headers: Map<String, String>) = DataSpec(uri, position, length, httpRequestHeaders + headers, key)
    fun withUri(uri: Uri) = DataSpec(uri, position, length, httpRequestHeaders, key)
    fun buildUpon() = Builder().setUri(uri).setPosition(position).setLength(length).setHttpRequestHeaders(httpRequestHeaders).setKey(key)

    class Builder {
        private var uri: Uri = Uri.EMPTY
        private var position = 0L
        private var length = androidx.media3.common.C.LENGTH_UNSET
        private var headers: Map<String, String> = emptyMap()
        private var key: String? = null
        fun setUri(uri: Uri) = apply { this.uri = uri }
        fun setUri(uri: String) = apply { this.uri = Uri.parse(uri) }
        fun setPosition(position: Long) = apply { this.position = position }
        fun setLength(length: Long) = apply { this.length = length }
        fun setHttpRequestHeaders(headers: Map<String, String>) = apply { this.headers = headers }
        fun setKey(key: String?) = apply { this.key = key }
        fun build() = DataSpec(uri, position, length, headers, key)
    }
}

/** Source de données : sur le bureau, une fabrique se résume au client HTTP et aux en-têtes. */
interface DataSource {
    interface Factory {
        /** Client, en-têtes et transformation de requête qui serviront aux lectures et téléchargements. */
        fun desktopRoute(): HttpRoute
    }
}

class HttpRoute(
    val client: okhttp3.OkHttpClient,
    val headers: Map<String, String>,
    val userAgent: String?,
    val resolve: (DataSpec) -> DataSpec = { it },
) {
    /** Requête OkHttp pour [spec] avec les en-têtes de la route. */
    fun request(spec: DataSpec): okhttp3.Request {
        val resolved = resolve(spec)
        val builder = okhttp3.Request.Builder().url(resolved.uri.toString())
        (headers + resolved.httpRequestHeaders).forEach { (name, value) -> builder.header(name, value) }
        userAgent?.let { builder.header("User-Agent", it) }
        if (resolved.position > 0 || resolved.length > 0) {
            val end = if (resolved.length > 0) (resolved.position + resolved.length - 1).toString() else ""
            builder.header("Range", "bytes=${resolved.position}-$end")
        }
        return builder.build()
    }
}

object HttpDataSource {
    class InvalidResponseCodeException(@JvmField val responseCode: Int, message: String? = null) : java.io.IOException(message ?: "HTTP $responseCode")
}

class ResolvingDataSource private constructor() {
    fun interface Resolver { fun resolveDataSpec(spec: DataSpec): DataSpec }
    class Factory(private val upstream: DataSource.Factory, private val resolver: Resolver) : DataSource.Factory {
        override fun desktopRoute(): HttpRoute {
            val base = upstream.desktopRoute()
            return HttpRoute(base.client, base.headers, base.userAgent) { resolver.resolveDataSpec(base.resolve(it)) }
        }
    }
}
