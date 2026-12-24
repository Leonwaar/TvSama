package android.webkit;

/** Cookies partagés entre le navigateur intégré et le réseau de l'application (DesktopWeb). */
public abstract class CookieManager {
    public static CookieManager getInstance() { return android.desktop.DesktopWeb.cookies(); }
    public static boolean allowFileSchemeCookies() { return false; }
    public static void setAcceptFileSchemeCookies(boolean accept) {}
    public abstract void setAcceptCookie(boolean accept);
    public abstract boolean acceptCookie();
    public abstract void setAcceptThirdPartyCookies(WebView webview, boolean accept);
    public abstract boolean acceptThirdPartyCookies(WebView webview);
    public abstract void setCookie(String url, String value);
    public abstract void setCookie(String url, String value, ValueCallback<Boolean> callback);
    public abstract String getCookie(String url);
    public abstract void removeSessionCookies(ValueCallback<Boolean> callback);
    public abstract void removeAllCookies(ValueCallback<Boolean> callback);
    public abstract boolean hasCookies();
    public abstract void flush();
    @Deprecated public void removeAllCookie() { removeAllCookies(null); }
    @Deprecated public void removeSessionCookie() { removeSessionCookies(null); }
    @Deprecated public void removeExpiredCookie() {}
}
