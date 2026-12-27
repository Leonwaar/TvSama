package fr.nekotv.desktop.web

import android.desktop.DesktopRuntime
import android.desktop.DesktopWeb
import android.desktop.Paths
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.compose.runtime.mutableStateOf
import me.friwi.jcefmaven.CefAppBuilder
import me.friwi.jcefmaven.EnumProgress
import org.cef.CefApp
import org.cef.CefClient
import org.cef.CefSettings
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.browser.CefMessageRouter
import org.cef.callback.CefCallback
import org.cef.callback.CefQueryCallback
import org.cef.handler.*
import org.cef.misc.BoolRef
import org.cef.misc.IntRef
import org.cef.misc.StringRef
import org.cef.network.CefCookie
import org.cef.network.CefCookieManager
import org.cef.network.CefRequest
import org.cef.network.CefResponse
import java.io.InputStream
import java.util.Date
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * WebView du bureau sur Chromium (JCEF). Comme sur Android, elle ne sert qu'à valider un site
 * (défi anti-robot fait par la personne) et à repérer le flux qu'une page lit ; la lecture reste
 * dans le lecteur TvSama. Chromium est téléchargé une fois, au premier besoin, dans
 * %APPDATA%\TvSama\jcef.
 */
object JcefWeb : DesktopWeb.Factory {
    private val chromeVersion = "152.0.0.0"
    override val userAgent: String = "Mozilla/5.0 (" + (if (Paths.isWindows()) "Windows NT 10.0; Win64; x64" else "X11; Linux x86_64") +
        ") AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chromeVersion Safari/537.36"

    @Volatile private var app: CefApp? = null
    @Volatile private var failed: Throwable? = null
    private val waiting = mutableListOf<(CefApp?) -> Unit>()
    @Volatile private var starting = false

    fun install() {
        DesktopWeb.factory = this
        DesktopWeb.MemoryCookies.onChange = { cookie -> app?.let { if (cookie != null) pushCookie(cookie) } }
    }

    override fun create(view: WebView): DesktopWeb.Engine = JcefEngine(view)
    override fun cookies(): CookieManager = DesktopWeb.MemoryCookies

    /** Démarre Chromium (et le télécharge la première fois), puis appelle [ready] sur le fil de l'interface. */
    fun whenReady(ready: (CefApp?) -> Unit) {
        val current = app
        if (current != null || failed != null) { DesktopRuntime.post { ready(current) }; return }
        synchronized(waiting) { waiting.add(ready) }
        if (starting) return
        starting = true
        Thread({
            val result = runCatching { build() }
            result.exceptionOrNull()?.let { failed = it; fr.nekotv.crashLog("Navigateur", "Chromium indisponible : ${it.message}", it) }
            app = result.getOrNull()
            if (app != null) syncCookiesToBrowser()
            val callbacks = synchronized(waiting) { waiting.toList().also { waiting.clear() } }
            DesktopRuntime.post { callbacks.forEach { it(app) } }
        }, "tvsama-chromium").apply { isDaemon = true }.start()
    }

    /**
     * Démarrage immédiat sur le fil appelant. Sous Linux, Chromium doit s'initialiser avant AWT :
     * l'essai webSmoke et le lancement Linux avec -Dtvsama.web.early=true passent par ici.
     */
    fun startBlocking() {
        if (app != null || failed != null) return
        starting = true
        val result = runCatching { build() }
        result.exceptionOrNull()?.let { failed = it }
        app = result.getOrNull()
        if (app != null) syncCookiesToBrowser()
    }

    /**
     * Linux : Chromium toujours en X11, comme la fenêtre Java (Xwayland). Dans une session Wayland
     * (Ubuntu par défaut), il choisissait Wayland : il ne pouvait plus se loger dans la fenêtre
     * cachée de TvSama et ouvrait ses pages dans des fenêtres à lui, blanches ou visibles.
     */
    /**
     * Chromium ne sert qu'à valider un site et capter un flux : une page publicitaire pleine de cadres
     * ouvrait un processus d'affichage par site (100 Mo et un cœur chacun), et ses mises à jour de
     * composants tournaient en fond. Deux processus au plus, un seul et une mémoire de page bornée
     * sur un PC modeste.
     */
    internal fun resourceArgs(lowEnd: Boolean): List<String> = buildList {
        add("--renderer-process-limit=${if (lowEnd) 1 else 2}")
        add("--disable-component-update")
        add("--disable-background-networking")
        add("--disable-extensions")
        if (lowEnd) add("--js-flags=--max-old-space-size=256")
    }

    internal fun platformArgs(windows: Boolean): List<String> = if (windows) emptyList() else listOf("--ozone-platform=x11")

    private fun build(): CefApp {
        val builder = CefAppBuilder()
        builder.setInstallDir(Paths.dir("jcef"))
        var announced = false
        var lastStep = -1
        builder.setProgressHandler { state, percent ->
            if (state == EnumProgress.DOWNLOADING) {
                if (!announced) { announced = true; DesktopRuntime.toast("Préparation du navigateur intégré (une seule fois)…", true) }
                val step = (percent / 25).toInt()
                if (percent >= 0 && step != lastStep && step in 1..3) { lastStep = step; DesktopRuntime.toast("Navigateur intégré · ${step * 25} %", false) }
            }
        }
        builder.cefSettings.apply {
            windowless_rendering_enabled = false
            root_cache_path = Paths.dir("web").absolutePath
            cache_path = Paths.dir("web/profile").absolutePath
            persist_session_cookies = true
            user_agent = userAgent
            locale = "fr-FR"
            // -Dtvsama.web.log=true : journal de Chromium dans logs/chromium.log (diagnostic).
            if (System.getProperty("tvsama.web.log") == "true") {
                log_severity = CefSettings.LogSeverity.LOGSEVERITY_INFO
                log_file = java.io.File(Paths.dir("logs"), "chromium.log").absolutePath
            } else log_severity = CefSettings.LogSeverity.LOGSEVERITY_DISABLE
        }
        // Économie : pas de GPU pour des pages de validation, son coupé (la lecture se fait dans TvSama).
        builder.addJcefArgs("--disable-gpu-compositing", "--mute-audio", "--autoplay-policy=no-user-gesture-required",
            // Pas de fenêtre de premier lancement (conditions d'utilisation de Chromium) : elle
            // s'ouvrait à l'écran et bloquait le navigateur tant qu'on n'y répondait pas.
            "--no-first-run", "--no-default-browser-check",
            // Pages hors écran (capture, essais) : pas ralenties comme un onglet en arrière-plan.
            "--disable-background-timer-throttling", "--disable-renderer-backgrounding", "--disable-backgrounding-occluded-windows")
        builder.addJcefArgs(*platformArgs(Paths.isWindows()).toTypedArray())
        builder.addJcefArgs(*resourceArgs(runCatching { android.app.ActivityManager().isLowRamDevice }.getOrDefault(false)).toTypedArray())
        System.getProperty("tvsama.web.args")?.split(' ', ',')?.filter { it.isNotBlank() }?.let { builder.addJcefArgs(*it.toTypedArray()) }
        return builder.build()
    }

    fun shutdown() {
        val current = app ?: return
        syncCookiesFromBrowser(null)
        runCatching { current.dispose() }
    }

    // ---- Cookies : magasin de l'application <-> Chromium ----

    private fun pushCookie(c: DesktopWeb.StoredCookie) {
        val now = Date()
        val url = (if (c.secure) "https://" else "http://") + c.domain + c.path
        runCatching {
            CefCookieManager.getGlobalManager().setCookie(url, CefCookie(c.name, c.value, "." + c.domain, c.path, c.secure, c.httpOnly,
                now, now, c.expires > 0, if (c.expires > 0) Date(c.expires) else now))
        }
    }

    private fun syncCookiesToBrowser() { DesktopWeb.MemoryCookies.all().forEach(::pushCookie) }

    /** Recopie les cookies de Chromium dans le magasin de l'application (session validée). */
    fun syncCookiesFromBrowser(done: (() -> Unit)?) {
        if (app == null) { done?.invoke(); return }
        val latch = CountDownLatch(1)
        val ok = runCatching {
            CefCookieManager.getGlobalManager().visitAllCookies { cookie, count, total, _ ->
                DesktopWeb.MemoryCookies.putFromBrowser(DesktopWeb.StoredCookie(cookie.name, cookie.value,
                    cookie.domain.trimStart('.').lowercase(), cookie.path ?: "/",
                    if (cookie.hasExpires) cookie.expires?.time ?: 0L else 0L, cookie.secure, cookie.httponly))
                if (count + 1 >= total) latch.countDown()
                true
            }
        }.getOrDefault(false)
        Thread({
            if (ok) latch.await(1500, TimeUnit.MILLISECONDS)
            DesktopWeb.MemoryCookies.flush()
            done?.invoke()
        }, "tvsama-cookies").apply { isDaemon = true }.start()
    }
}

/** Une WebView Android sur un navigateur Chromium. */
private class JcefEngine(private val view: WebView) : DesktopWeb.Engine {
    private val settings = object : DesktopWeb.BasicSettings() {}
    private var client: CefClient? = null
    private var router: CefMessageRouter? = null
    @Volatile private var browser: CefBrowser? = null
    @Volatile private var destroyed = false
    private val pending = mutableListOf<(CefBrowser) -> Unit>()
    private val componentState = mutableStateOf<java.awt.Component?>(null)
    @Volatile private var currentUrl: String? = null
    @Volatile private var currentTitle: String? = null
    @Volatile private var progressValue = 0
    @Volatile private var back = false
    @Volatile private var forward = false
    private val interfaces = ConcurrentHashMap<String, Any>()
    private val evalCallbacks = ConcurrentHashMap<Long, (String) -> Unit>()
    private val evalIds = AtomicLong(1)
    private var paused = false

    init {
        JcefWeb.whenReady { app -> if (app == null) failAll() else if (!destroyed) start(app) }
    }

    private fun failAll() {
        pending.clear()
        val url = currentUrl ?: return
        val request = DesktopWeb.SimpleRequest(url, true)
        view.webViewClient.onPageStarted(view, url, null)
        view.webViewClient.onReceivedError(view, request, DesktopWeb.SimpleError(-1, "Navigateur intégré indisponible"))
        view.webViewClient.onPageFinished(view, url)
    }

    private fun start(app: CefApp) {
        val c = app.createClient()
        client = c
        val r = CefMessageRouter.create(object : CefMessageRouterHandlerAdapter() {
            override fun onQuery(browser: CefBrowser, frame: CefFrame, queryId: Long, request: String, persistent: Boolean, callback: CefQueryCallback): Boolean {
                when {
                    request.startsWith(EVAL) -> {
                        val rest = request.removePrefix(EVAL)
                        val id = rest.substringBefore(':').toLongOrNull() ?: return false
                        val value = rest.substringAfter(':')
                        if (evalCallbacks.containsKey(id)) {
                            val cb = evalCallbacks.remove(id)
                            DesktopRuntime.post { cb?.invoke(value) }
                        }
                    }
                    request.startsWith(BRIDGE) -> callInterface(request.removePrefix(BRIDGE))
                    else -> return false
                }
                callback.success("")
                return true
            }
        })
        router = r
        c.addMessageRouter(r)
        c.addLoadHandler(LoadHandler())
        c.addRequestHandler(RequestHandler())
        c.addLifeSpanHandler(object : CefLifeSpanHandlerAdapter() {
            // Fenêtres surgissantes : bloquées (publicités), comme une WebView sans fenêtres multiples.
            override fun onBeforePopup(browser: CefBrowser, frame: CefFrame?, targetUrl: String?, targetFrameName: String?): Boolean = true
        })
        c.addDisplayHandler(object : CefDisplayHandlerAdapter() {
            override fun onTitleChange(browser: CefBrowser, title: String?) {
                currentTitle = title
                DesktopRuntime.post { view.webChromeClient.onReceivedTitle(view, title ?: "") }
            }
            override fun onAddressChange(browser: CefBrowser, frame: CefFrame, url: String?) { if (frame.isMain) currentUrl = url }
        })
        val b = c.createBrowser(currentUrl ?: "about:blank", false, false)
        // Rangé dans l'hôte caché, puis créé comme enfant de sa fenêtre native : createImmediately()
        // le créerait sans parent, dans sa propre fenêtre à l'écran (une page par lecteur essayé).
        HiddenBrowserHost.keep(b.uiComponent)
        val inside = HiddenBrowserHost.createInside(b)
        if (System.getProperty("tvsama.web.log") == "true") println("[web] navigateur ${if (inside) "dans l'hôte caché" else "sans parent"} (affichable=${b.uiComponent.isDisplayable})")
        if (!inside) b.createImmediately()
        browser = b
        componentState.value = b.uiComponent
        val actions = pending.toList(); pending.clear()
        actions.forEach { it(b) }
    }

    private fun withBrowser(action: (CefBrowser) -> Unit) {
        DesktopRuntime.post {
            if (destroyed) return@post
            val b = browser
            if (b != null) action(b) else pending.add(action)
        }
    }

    // ---- Appels JavaScript ----

    private fun callInterface(json: String) {
        val call = runCatching { org.json.JSONObject(json) }.getOrNull() ?: return
        val target = interfaces[call.optString("o")] ?: return
        val name = call.optString("m")
        val args = call.optJSONArray("a") ?: org.json.JSONArray()
        val method = target.javaClass.methods.firstOrNull {
            it.name == name && it.parameterCount == args.length() && it.isAnnotationPresent(android.webkit.JavascriptInterface::class.java)
        } ?: return
        // Comme Android : les méthodes exposées s'exécutent hors du fil de l'interface.
        Thread({
            runCatching {
                val values = method.parameterTypes.mapIndexed { i, type ->
                    val raw = args.opt(i)
                    when (type) {
                        String::class.java -> if (raw == null || raw == org.json.JSONObject.NULL) null else raw.toString()
                        Int::class.javaPrimitiveType, Int::class.java -> (raw as? Number)?.toInt() ?: raw.toString().toIntOrNull() ?: 0
                        Long::class.javaPrimitiveType, Long::class.java -> (raw as? Number)?.toLong() ?: raw.toString().toLongOrNull() ?: 0L
                        Double::class.javaPrimitiveType, Double::class.java -> (raw as? Number)?.toDouble() ?: 0.0
                        Float::class.javaPrimitiveType, Float::class.java -> (raw as? Number)?.toFloat() ?: 0f
                        Boolean::class.javaPrimitiveType, Boolean::class.java -> raw == true || raw.toString() == "true"
                        else -> raw?.toString()
                    }
                }
                method.isAccessible = true
                method.invoke(target, *values.toTypedArray())
            }
        }, "JavaBridge").apply { isDaemon = true }.start()
    }

    private fun interfaceScript(): String = interfaces.entries.joinToString("\n") { (name, target) ->
        val methods = target.javaClass.methods.filter { it.isAnnotationPresent(android.webkit.JavascriptInterface::class.java) }.map { it.name }.distinct()
        val body = methods.joinToString(",") { m ->
            "${org.json.JSONObject.quote(m)}:function(){window.cefQuery({request:'$BRIDGE'+JSON.stringify({o:${org.json.JSONObject.quote(name)},m:${org.json.JSONObject.quote(m)},a:Array.prototype.slice.call(arguments)}),onSuccess:function(){},onFailure:function(){}});return null;}"
        }
        "try{window[${org.json.JSONObject.quote(name)}]={$body};}catch(e){}"
    }

    private fun injectInterfaces(frame: CefFrame?) {
        if (interfaces.isEmpty()) return
        val f = frame ?: browser?.mainFrame ?: return
        f.executeJavaScript(interfaceScript(), f.url ?: "", 0)
    }

    // ---- Cycle de chargement ----

    private inner class LoadHandler : CefLoadHandlerAdapter() {
        override fun onLoadingStateChange(browser: CefBrowser, isLoading: Boolean, canGoBack: Boolean, canGoForward: Boolean) {
            back = canGoBack; forward = canGoForward
            progressValue = if (isLoading) 10 else 100
            val value = progressValue
            DesktopRuntime.post { view.webChromeClient.onProgressChanged(view, value) }
        }

        override fun onLoadStart(browser: CefBrowser, frame: CefFrame, transitionType: CefRequest.TransitionType?) {
            injectInterfaces(frame)
            if (!frame.isMain) return
            val url = frame.url ?: return
            currentUrl = url
            DesktopRuntime.post { if (!destroyed) view.webViewClient.onPageStarted(view, url, null) }
        }

        override fun onLoadEnd(browser: CefBrowser, frame: CefFrame, httpStatusCode: Int) {
            injectInterfaces(frame)
            if (!frame.isMain) return
            val url = frame.url ?: return
            DesktopRuntime.post {
                if (destroyed) return@post
                if (httpStatusCode >= 400) view.webViewClient.onReceivedHttpError(view, DesktopWeb.SimpleRequest(url, true),
                    WebResourceResponse("text/html", "utf-8", httpStatusCode, "", emptyMap(), null))
                view.webViewClient.onPageFinished(view, url)
            }
            JcefWeb.syncCookiesFromBrowser(null)
        }

        override fun onLoadError(browser: CefBrowser, frame: CefFrame, errorCode: CefLoadHandler.ErrorCode?, errorText: String?, failedUrl: String?) {
            // Chargement interrompu (nouvelle navigation, arrêt demandé) : Android ne le signale pas.
            if (errorCode == CefLoadHandler.ErrorCode.ERR_ABORTED) return
            val url = failedUrl ?: return
            val main = frame.isMain
            val code = when (errorCode) {
                CefLoadHandler.ErrorCode.ERR_NAME_NOT_RESOLVED -> android.webkit.WebViewClient.ERROR_HOST_LOOKUP
                CefLoadHandler.ErrorCode.ERR_CONNECTION_REFUSED, CefLoadHandler.ErrorCode.ERR_CONNECTION_FAILED -> android.webkit.WebViewClient.ERROR_CONNECT
                CefLoadHandler.ErrorCode.ERR_TIMED_OUT, CefLoadHandler.ErrorCode.ERR_CONNECTION_TIMED_OUT -> android.webkit.WebViewClient.ERROR_TIMEOUT
                else -> android.webkit.WebViewClient.ERROR_UNKNOWN
            }
            DesktopRuntime.post {
                if (!destroyed) view.webViewClient.onReceivedError(view, DesktopWeb.SimpleRequest(url, main), DesktopWeb.SimpleError(code, errorText ?: ""))
            }
        }
    }

    private inner class RequestHandler : CefRequestHandlerAdapter() {
        override fun onBeforeBrowse(browser: CefBrowser, frame: CefFrame, request: CefRequest, userGesture: Boolean, isRedirect: Boolean): Boolean {
            if (destroyed) return true
            val url = request.url ?: return false
            if (url.startsWith("about:") || url.startsWith("data:")) return false
            val androidRequest = DesktopWeb.SimpleRequest(url, frame.isMain, request.method ?: "GET", headers(request), isRedirect)
            return onUiThread(false) { view.webViewClient.shouldOverrideUrlLoading(view, androidRequest) }
        }

        override fun getResourceRequestHandler(browser: CefBrowser, frame: CefFrame?, request: CefRequest, isNavigation: Boolean,
                                               isDownload: Boolean, requestInitiator: String?, disableDefaultHandling: BoolRef): CefResourceRequestHandler =
            ResourceHandlerFor(isNavigation && frame?.isMain == true)

        override fun onRenderProcessTerminated(browser: CefBrowser, status: CefRequestHandler.TerminationStatus?, errorCode: Int, errorString: String?) {
            DesktopRuntime.post {
                if (destroyed) return@post
                view.webViewClient.onRenderProcessGone(view, object : android.webkit.RenderProcessGoneDetail() {
                    override fun didCrash() = status != CefRequestHandler.TerminationStatus.TS_PROCESS_WAS_KILLED
                    override fun rendererPriorityAtExit() = 0
                })
            }
        }
    }

    private inner class ResourceHandlerFor(private val mainFrame: Boolean) : CefResourceRequestHandlerAdapter() {
        override fun onBeforeResourceLoad(browser: CefBrowser, frame: CefFrame?, request: CefRequest): Boolean {
            // Agent utilisateur propre à cette WebView (setUserAgentString), comme sur Android.
            val ua = settings.userAgentString
            if (ua != JcefWeb.userAgent) request.setHeaderByName("User-Agent", ua, true)
            return false
        }

        override fun getResourceHandler(browser: CefBrowser, frame: CefFrame?, request: CefRequest): CefResourceHandler? {
            if (destroyed) return null
            val url = request.url ?: return null
            if (!url.startsWith("http")) return null
            val androidRequest = DesktopWeb.SimpleRequest(url, mainFrame, request.method ?: "GET", headers(request))
            // Appelé hors du fil de l'interface, comme shouldInterceptRequest sur Android.
            val response = runCatching { view.webViewClient.shouldInterceptRequest(view, androidRequest) }.getOrNull() ?: return null
            return ServedResponse(response)
        }

        override fun onResourceResponse(browser: CefBrowser, frame: CefFrame?, request: CefRequest, response: CefResponse): Boolean {
            val status = response.status
            if (status >= 400 && !mainFrame && !destroyed) {
                val url = request.url ?: return false
                DesktopRuntime.post {
                    view.webViewClient.onReceivedHttpError(view, DesktopWeb.SimpleRequest(url, false),
                        WebResourceResponse(response.mimeType, "", status, response.statusText ?: "", emptyMap(), null))
                }
            }
            return false
        }
    }

    /** Réponse fournie par shouldInterceptRequest, servie à Chromium. */
    private class ServedResponse(private val response: WebResourceResponse) : CefResourceHandlerAdapter() {
        private var stream: InputStream? = null
        override fun processRequest(request: CefRequest, callback: CefCallback): Boolean {
            stream = response.data
            callback.Continue()
            return true
        }
        override fun getResponseHeaders(cefResponse: CefResponse, responseLength: IntRef, redirectUrl: StringRef) {
            cefResponse.status = response.statusCode
            cefResponse.statusText = response.reasonPhrase ?: "OK"
            cefResponse.mimeType = response.mimeType ?: "text/plain"
            response.responseHeaders?.let { headers -> cefResponse.setHeaderMap(HashMap(headers)) }
            responseLength.set(-1)
        }
        override fun readResponse(dataOut: ByteArray, bytesToRead: Int, bytesRead: IntRef, callback: CefCallback): Boolean {
            val input = stream ?: run { bytesRead.set(0); return false }
            val n = runCatching { input.read(dataOut, 0, bytesToRead) }.getOrDefault(-1)
            if (n <= 0) { runCatching { input.close() }; bytesRead.set(0); return false }
            bytesRead.set(n)
            return true
        }
        override fun cancel() { runCatching { stream?.close() } }
    }

    private fun headers(request: CefRequest): Map<String, String> = HashMap<String, String>().also { request.getHeaderMap(it) }

    /** Rappel Android attendu de façon synchrone par Chromium : exécuté sur le fil de l'interface. */
    private fun <T> onUiThread(fallback: T, block: () -> T): T {
        if (java.awt.EventQueue.isDispatchThread()) return runCatching(block).getOrDefault(fallback)
        val task = FutureTask { block() }
        java.awt.EventQueue.invokeLater(task)
        return runCatching { task.get(3, TimeUnit.SECONDS) }.getOrDefault(fallback)
    }

    // ---- API WebView ----

    override fun settings(): WebSettings = settings

    override fun loadUrl(url: String, headers: Map<String, String>?) {
        currentUrl = url
        withBrowser { b ->
            if (headers.isNullOrEmpty()) b.loadURL(url)
            else {
                val request = CefRequest.create()
                request.url = url
                request.method = "GET"
                request.setHeaderMap(HashMap(headers))
                b.loadRequest(request)
            }
        }
    }

    override fun loadData(baseUrl: String?, data: String, mimeType: String?) {
        val type = mimeType ?: "text/html"
        val encoded = java.util.Base64.getEncoder().encodeToString(data.toByteArray())
        val url = "data:$type;charset=utf-8;base64,$encoded"
        currentUrl = baseUrl ?: url
        withBrowser { it.loadURL(url) }
    }

    override fun postUrl(url: String, body: ByteArray) {
        currentUrl = url
        withBrowser { b ->
            val request = CefRequest.create()
            request.url = url
            request.method = "POST"
            val post = org.cef.network.CefPostData.create()
            val element = org.cef.network.CefPostDataElement.create()
            element.setToBytes(body.size, body)
            post.addElement(element)
            request.postData = post
            request.setHeaderByName("Content-Type", "application/x-www-form-urlencoded", true)
            b.loadRequest(request)
        }
    }

    override fun evaluateJavascript(script: String, callback: ValueCallback<String>?) {
        val id = evalIds.getAndIncrement()
        evalCallbacks[id] = { value -> callback?.onReceiveValue(value) }
        val expression = script.trim().trimEnd(';').trim()
        // Valeur rendue en JSON comme Android ; sans contexte eval() (refusé par certaines pages).
        val wrapped = "(function(){var __r;try{__r=($expression\n);}catch(e){__r=null;}var __s;try{__s=JSON.stringify(__r);}catch(e){__s=null;}" +
            "if(__s===undefined||__s===null)__s='null';window.cefQuery({request:'$EVAL$id:'+__s,onSuccess:function(){},onFailure:function(){}});})();"
        withBrowser { b -> b.mainFrame?.executeJavaScript(wrapped, b.url ?: "", 0) ?: b.executeJavaScript(wrapped, b.url ?: "", 0) }
        // Script à plusieurs instructions : pas d'expression à rendre, il est exécuté tel quel.
        javax.swing.Timer(1500) {
            if (evalCallbacks.containsKey(id)) {
                val cb = evalCallbacks.remove(id)
                withBrowser { b -> b.executeJavaScript(script, b.url ?: "", 0) }
                cb?.invoke("null")
            }
        }.apply { isRepeats = false; start() }
    }

    override fun addJavascriptInterface(target: Any, name: String) {
        interfaces[name] = target
        withBrowser { injectInterfaces(null) }
    }

    override fun removeJavascriptInterface(name: String) { interfaces.remove(name) }
    override fun stopLoading() { withBrowser { it.stopLoad() } }
    override fun reload() { withBrowser { it.reload() } }
    override fun canGoBack() = back
    override fun goBack() { withBrowser { it.goBack() } }
    override fun canGoForward() = forward
    override fun goForward() { withBrowser { it.goForward() } }
    override fun url(): String? = currentUrl
    override fun title(): String? = currentTitle
    override fun progress() = progressValue

    override fun destroy() {
        if (destroyed) return
        destroyed = true
        DesktopRuntime.post {
            componentState.value = null
            browser?.let { HiddenBrowserHost.release(it.uiComponent); runCatching { it.stopLoad() }; runCatching { it.close(true) } }
            router?.let { r -> client?.let { runCatching { it.removeMessageRouter(r) } }; runCatching { r.dispose() } }
            runCatching { client?.dispose() }
            browser = null; client = null; router = null
            pending.clear(); evalCallbacks.clear()
        }
    }

    override fun setPaused(paused: Boolean) {
        if (this.paused == paused) return
        this.paused = paused
        // Comme WebView.onPause : les médias de la page s'arrêtent.
        if (paused) withBrowser { it.executeJavaScript("document.querySelectorAll('video,audio').forEach(function(m){try{m.pause()}catch(e){}})", it.url ?: "", 0) }
    }

    override fun clearCache() { withBrowser { it.reloadIgnoreCache() } }
    override fun component(): java.awt.Component? = componentState.value

    companion object {
        const val EVAL = "tvsama-eval:"
        const val BRIDGE = "tvsama-js:"
    }
}

/**
 * Hôte des navigateurs qui ne sont pas à l'écran (capture de flux, essais de lecteurs, sessions
 * gardées) : une fenêtre native créée mais jamais affichée. Un navigateur Chromium fenêtré a besoin
 * d'un parent natif ; sans lui, il s'ouvre dans sa propre fenêtre (une page par lecteur essayé).
 * Une page de validation affichée est reprise par l'interface ; refermée, elle revient ici.
 */
internal object HiddenBrowserHost {
    private const val WIDTH = 1280
    private const val HEIGHT = 720
    private val kept = java.util.Collections.newSetFromMap(java.util.WeakHashMap<java.awt.Component, Boolean>())

    private val window: javax.swing.JWindow by lazy {
        javax.swing.JWindow().apply {
            type = java.awt.Window.Type.UTILITY
            focusableWindowState = false
            setBounds(-WIDTH * 4, -HEIGHT * 4, WIDTH, HEIGHT)
            contentPane.layout = null
            addNotify() // fenêtre native créée, jamais montrée
        }
    }

    fun keep(component: java.awt.Component) {
        if (!kept.add(component)) return
        component.addHierarchyListener { event ->
            // Retirée de l'interface (page de validation fermée) : de retour dans l'hôte, invisible.
            if (event.changeFlags and java.awt.event.HierarchyEvent.PARENT_CHANGED.toLong() != 0L && component.parent == null && component in kept)
                java.awt.EventQueue.invokeLater { if (component.parent == null && component in kept) park(component) }
        }
        park(component)
    }

    /** Crée le navigateur avec la fenêtre (cachée) de son composant pour parent. */
    fun createInside(browser: org.cef.browser.CefBrowser): Boolean = runCatching {
        val method = browser.javaClass.getDeclaredMethod("createBrowserIfRequired", Boolean::class.javaPrimitiveType)
        method.isAccessible = true
        method.invoke(browser, true) as Boolean
    }.onFailure { if (System.getProperty("tvsama.web.log") == "true") it.printStackTrace() }.getOrDefault(false)

    fun release(component: java.awt.Component) {
        kept.remove(component)
        if (component.parent === window.contentPane) { window.contentPane.remove(component) }
    }

    private fun park(component: java.awt.Component) {
        component.setBounds(0, 0, WIDTH, HEIGHT)
        window.contentPane.add(component)
        window.contentPane.validate()
    }
}
