package androidx.media3.datasource.okhttp

import androidx.media3.datasource.DataSource
import androidx.media3.datasource.HttpRoute

class OkHttpDataSource private constructor() {
    class Factory(private val client: okhttp3.OkHttpClient) : DataSource.Factory {
        private var headers: Map<String, String> = emptyMap()
        private var userAgent: String? = null
        fun setDefaultRequestProperties(properties: Map<String, String>) = apply { headers = properties }
        fun setUserAgent(userAgent: String?) = apply { this.userAgent = userAgent }
        override fun desktopRoute() = HttpRoute(client, headers, userAgent)
    }
}
