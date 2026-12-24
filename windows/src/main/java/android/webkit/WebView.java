package android.webkit;

import android.content.Context;
import android.desktop.DesktopWeb;
import android.widget.AbsoluteLayout;

import java.util.Map;

/**
 * WebView du bureau : même API qu'Android, rendue par le navigateur Chromium intégré (DesktopWeb).
 * Sert uniquement à valider un site (défi anti-robot) et à capter un flux, comme sur Android.
 */
public class WebView extends AbsoluteLayout {
    private final DesktopWeb.Engine engine;
    private WebViewClient client = new WebViewClient();
    private WebChromeClient chromeClient = new WebChromeClient();

    public WebView(Context context) { super(context); engine = DesktopWeb.createEngine(this); }
    public WebView(Context context, android.util.AttributeSet attrs) { this(context); }

    public DesktopWeb.Engine desktopEngine() { return engine; }
    public WebSettings getSettings() { return engine.settings(); }
    public WebViewClient getWebViewClient() { return client; }
    public void setWebViewClient(WebViewClient client) { this.client = client == null ? new WebViewClient() : client; }
    public WebChromeClient getWebChromeClient() { return chromeClient; }
    public void setWebChromeClient(WebChromeClient client) { this.chromeClient = client == null ? new WebChromeClient() : client; }

    public void loadUrl(String url) { engine.loadUrl(url, null); }
    public void loadUrl(String url, Map<String, String> additionalHttpHeaders) { engine.loadUrl(url, additionalHttpHeaders); }
    public void loadData(String data, String mimeType, String encoding) { engine.loadData(null, data, mimeType); }
    public void loadDataWithBaseURL(String baseUrl, String data, String mimeType, String encoding, String historyUrl) { engine.loadData(baseUrl, data, mimeType); }
    public void postUrl(String url, byte[] postData) { engine.postUrl(url, postData); }
    public void evaluateJavascript(String script, ValueCallback<String> resultCallback) { engine.evaluateJavascript(script, resultCallback); }
    public void addJavascriptInterface(Object object, String name) { engine.addJavascriptInterface(object, name); }
    public void removeJavascriptInterface(String name) { engine.removeJavascriptInterface(name); }
    public void stopLoading() { engine.stopLoading(); }
    public void reload() { engine.reload(); }
    public boolean canGoBack() { return engine.canGoBack(); }
    public void goBack() { engine.goBack(); }
    public boolean canGoForward() { return engine.canGoForward(); }
    public void goForward() { engine.goForward(); }
    public String getUrl() { return engine.url(); }
    public String getOriginalUrl() { return engine.url(); }
    public String getTitle() { return engine.title(); }
    public int getProgress() { return engine.progress(); }
    public void destroy() { engine.destroy(); }
    public void onPause() { engine.setPaused(true); }
    public void onResume() { engine.setPaused(false); }
    public void pauseTimers() {}
    public void resumeTimers() {}
    public void clearCache(boolean includeDiskFiles) { engine.clearCache(); }
    public void clearHistory() {}
    public void clearFormData() {}
    public void clearSslPreferences() {}
    public void setInitialScale(int scaleInPercent) {}
    public void setNetworkAvailable(boolean networkUp) {}
    public void setDownloadListener(Object listener) {}
    public void setFindListener(Object listener) {}
    public float getScale() { return 1f; }
    public boolean zoomBy(float zoomFactor) { return true; }
    public static void setWebContentsDebuggingEnabled(boolean enabled) {}
    public static String getDefaultUserAgent() { return DesktopWeb.defaultUserAgent(); }
    public static void clearClientCertPreferences(Runnable onCleared) { if (onCleared != null) onCleared.run(); }
    public static android.content.pm.PackageInfo getCurrentWebViewPackage() { return null; }
    public static class WebViewTransport { private WebView webView; public void setWebView(WebView w) { webView = w; } public WebView getWebView() { return webView; } }
}
