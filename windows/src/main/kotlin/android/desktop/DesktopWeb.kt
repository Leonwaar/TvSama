package android.desktop

import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebSettings
import android.webkit.WebView

/**
 * Navigateur intégré. Le moteur réel (Chromium via JCEF) est branché par fr.nekotv.desktop.web ;
 * sans lui, chaque page échoue proprement (onReceivedError) et l'application continue.
 */
object DesktopWeb {
    interface Engine {
        fun settings(): WebSettings
        fun loadUrl(url: String, headers: Map<String, String>?)
        fun loadData(baseUrl: String?, data: String, mimeType: String?)
        fun postUrl(url: String, body: ByteArray)
        fun evaluateJavascript(script: String, callback: ValueCallback<String>?)
        fun addJavascriptInterface(target: Any, name: String)
        fun removeJavascriptInterface(name: String)
        fun stopLoading()
        fun reload()
        fun canGoBack(): Boolean
        fun goBack()
        fun canGoForward(): Boolean
        fun goForward()
        fun url(): String?
        fun title(): String?
        fun progress(): Int
        fun destroy()
        fun setPaused(paused: Boolean)
        fun clearCache()
        /** Composant AWT à afficher (null tant que le moteur n'est pas prêt). */
        fun component(): java.awt.Component?
    }

    interface Factory {
        fun create(view: WebView): Engine
        fun cookies(): CookieManager
        val userAgent: String
    }

    @Volatile var factory: Factory? = null

    @JvmStatic fun createEngine(view: WebView): Engine = factory?.create(view) ?: UnavailableEngine(view)
    @JvmStatic fun cookies(): CookieManager = factory?.cookies() ?: MemoryCookies
    @JvmStatic fun defaultUserAgent(): String = factory?.userAgent
        ?: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/136.0.0.0 Safari/537.36"

    open class BasicSettings : WebSettings() {
        @Volatile private var js = false
        @Volatile private var dom = false
        @Volatile private var ua: String = defaultUserAgent()
        @Volatile private var gesture = true
        @Volatile private var images = true
        @Volatile private var blockImages = false
        @Volatile private var cache = LOAD_DEFAULT
        @Volatile private var windows = false
        @Volatile private var multiple = false
        override fun getJavaScriptEnabled() = js
        override fun setJavaScriptEnabled(flag: Boolean) { js = flag }
        override fun getDomStorageEnabled() = dom
        override fun setDomStorageEnabled(flag: Boolean) { dom = flag }
        override fun getUserAgentString() = ua
        override fun setUserAgentString(ua: String?) { this.ua = ua ?: defaultUserAgent() }
        override fun getMediaPlaybackRequiresUserGesture() = gesture
        override fun setMediaPlaybackRequiresUserGesture(require: Boolean) { gesture = require }
        override fun getLoadsImagesAutomatically() = images
        override fun setLoadsImagesAutomatically(flag: Boolean) { images = flag }
        override fun getBlockNetworkImage() = blockImages
        override fun setBlockNetworkImage(flag: Boolean) { blockImages = flag }
        override fun getCacheMode() = cache
        override fun setCacheMode(mode: Int) { cache = mode }
        override fun getJavaScriptCanOpenWindowsAutomatically() = windows
        override fun setJavaScriptCanOpenWindowsAutomatically(flag: Boolean) { windows = flag }
        override fun supportMultipleWindows() = multiple
        override fun setSupportMultipleWindows(support: Boolean) { multiple = support }
    }

    private class UnavailableEngine(private val view: WebView) : Engine {
        private val settings = BasicSettings()
        private var current: String? = null
        override fun settings(): WebSettings = settings
        override fun loadUrl(url: String, headers: Map<String, String>?) {
            current = url
            DesktopRuntime.post {
                val request = SimpleRequest(url, true)
                view.webViewClient.onPageStarted(view, url, null)
                view.webViewClient.onReceivedError(view, request, SimpleError(-1, "Navigateur intégré indisponible"))
                view.webViewClient.onPageFinished(view, url)
            }
        }
        override fun loadData(baseUrl: String?, data: String, mimeType: String?) { loadUrl(baseUrl ?: "about:blank", null) }
        override fun postUrl(url: String, body: ByteArray) = loadUrl(url, null)
        override fun evaluateJavascript(script: String, callback: ValueCallback<String>?) { DesktopRuntime.post { callback?.onReceiveValue("null") } }
        override fun addJavascriptInterface(target: Any, name: String) {}
        override fun removeJavascriptInterface(name: String) {}
        override fun stopLoading() {}
        override fun reload() { current?.let { loadUrl(it, null) } }
        override fun canGoBack() = false
        override fun goBack() {}
        override fun canGoForward() = false
        override fun goForward() {}
        override fun url() = current
        override fun title(): String? = null
        override fun progress() = 100
        override fun destroy() {}
        override fun setPaused(paused: Boolean) {}
        override fun clearCache() {}
        override fun component(): java.awt.Component? = null
    }

    class SimpleRequest(private val url: String, private val mainFrame: Boolean, private val method: String = "GET",
                        private val headers: Map<String, String> = emptyMap(), private val redirect: Boolean = false) : android.webkit.WebResourceRequest {
        override fun getUrl(): android.net.Uri = android.net.Uri.parse(url)
        override fun isForMainFrame() = mainFrame
        override fun isRedirect() = redirect
        override fun hasGesture() = false
        override fun getMethod() = method
        override fun getRequestHeaders() = headers
    }

    class SimpleError(private val code: Int, private val description: String) : android.webkit.WebResourceError() {
        override fun getErrorCode() = code
        override fun getDescription(): CharSequence = description
    }

    /**
     * Cookies de l'application, conservés sur le disque comme ceux d'Android (cookies.json) : la
     * session validée dans le navigateur intégré sert ensuite aux requêtes réseau de l'application.
     */
    data class StoredCookie(val name: String, val value: String, val domain: String, val path: String,
                            val expires: Long, val secure: Boolean, val httpOnly: Boolean)

    object MemoryCookies : CookieManager() {
        private val store = java.util.concurrent.ConcurrentHashMap<String, StoredCookie>()
        private val file by lazy { java.io.File(Paths.root(), "cookies.json") }
        @Volatile private var loaded = false
        @Volatile private var dirty = false
        /** Appelé quand un cookie change, pour le recopier dans le navigateur. */
        @Volatile var onChange: ((StoredCookie?) -> Unit)? = null

        private fun key(domain: String, path: String, name: String) = "$domain|$path|$name"
        private fun host(url: String) = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull() ?: url.lowercase()

        private fun load() {
            if (loaded) return
            synchronized(this) {
                if (loaded) return
                runCatching {
                    if (file.isFile) {
                        val array = org.json.JSONArray(file.readText())
                        val now = System.currentTimeMillis()
                        for (i in 0 until array.length()) {
                            val o = array.getJSONObject(i)
                            val c = StoredCookie(o.getString("n"), o.getString("v"), o.getString("d"), o.optString("p", "/"),
                                o.optLong("e", 0), o.optBoolean("s"), o.optBoolean("h"))
                            if (c.expires == 0L || c.expires > now) store[key(c.domain, c.path, c.name)] = c
                        }
                    }
                }
                loaded = true
            }
        }

        fun all(): List<StoredCookie> { load(); val now = System.currentTimeMillis(); return store.values.filter { it.expires == 0L || it.expires > now } }

        /** Cookie venu du navigateur intégré (sans le renvoyer au navigateur). */
        fun putFromBrowser(cookie: StoredCookie) {
            load()
            val k = key(cookie.domain, cookie.path, cookie.name)
            if (store[k] != cookie) { store[k] = cookie; dirty = true }
        }

        override fun setAcceptCookie(accept: Boolean) {}
        override fun acceptCookie() = true
        override fun setAcceptThirdPartyCookies(webview: WebView?, accept: Boolean) {}
        override fun acceptThirdPartyCookies(webview: WebView?) = true
        override fun setCookie(url: String, value: String) {
            load()
            val parts = value.split(';').map { it.trim() }
            val pair = parts.firstOrNull() ?: return
            val name = pair.substringBefore('=').trim()
            if (name.isEmpty()) return
            var domain = host(url)
            var path = "/"
            var expires = 0L
            var secure = false
            var httpOnly = false
            for (attribute in parts.drop(1)) {
                val attrName = attribute.substringBefore('=').trim().lowercase()
                val attrValue = attribute.substringAfter('=', "").trim()
                when (attrName) {
                    "domain" -> if (attrValue.isNotEmpty()) domain = attrValue.trimStart('.').lowercase()
                    "path" -> if (attrValue.isNotEmpty()) path = attrValue
                    "max-age" -> attrValue.toLongOrNull()?.let { expires = if (it <= 0) 1 else System.currentTimeMillis() + it * 1000 }
                    "expires" -> if (expires == 0L) runCatching {
                        expires = java.time.ZonedDateTime.parse(attrValue, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
                    }
                    "secure" -> secure = true
                    "httponly" -> httpOnly = true
                }
            }
            val cookie = StoredCookie(name, pair.substringAfter('=', "").trim(), domain, path, expires, secure, httpOnly)
            val k = key(domain, path, name)
            if (expires in 1..System.currentTimeMillis()) store.remove(k) else store[k] = cookie
            dirty = true
            onChange?.invoke(cookie)
        }
        override fun setCookie(url: String, value: String, callback: ValueCallback<Boolean>?) { setCookie(url, value); callback?.onReceiveValue(true) }
        override fun getCookie(url: String): String? {
            val h = host(url)
            val path = runCatching { java.net.URI(url).rawPath }.getOrNull().orEmpty().ifEmpty { "/" }
            val secureUrl = url.startsWith("https", true)
            val parts = all().filter { c ->
                (h == c.domain || h.endsWith(".${c.domain}")) && path.startsWith(c.path) && (!c.secure || secureUrl)
            }.sortedByDescending { it.path.length }.distinctBy { it.name }
            return parts.takeIf { it.isNotEmpty() }?.joinToString("; ") { "${it.name}=${it.value}" }
        }
        override fun removeSessionCookies(callback: ValueCallback<Boolean>?) {
            load(); store.values.removeIf { it.expires == 0L }; dirty = true; onChange?.invoke(null); callback?.onReceiveValue(true)
        }
        override fun removeAllCookies(callback: ValueCallback<Boolean>?) { load(); store.clear(); dirty = true; onChange?.invoke(null); callback?.onReceiveValue(true) }
        override fun hasCookies() = all().isNotEmpty()
        override fun flush() {
            if (!dirty) return
            dirty = false
            runCatching {
                val array = org.json.JSONArray()
                all().filter { it.expires != 0L }.forEach { c ->
                    array.put(org.json.JSONObject().put("n", c.name).put("v", c.value).put("d", c.domain).put("p", c.path)
                        .put("e", c.expires).put("s", c.secure).put("h", c.httpOnly))
                }
                val tmp = java.io.File(file.path + ".tmp")
                tmp.writeText(array.toString())
                if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
            }
        }
    }
}
