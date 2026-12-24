package android.webkit;

public abstract class WebSettings {
    public static final int LOAD_DEFAULT = -1, LOAD_NO_CACHE = 2, LOAD_CACHE_ELSE_NETWORK = 1, LOAD_CACHE_ONLY = 3;
    public static final int MIXED_CONTENT_ALWAYS_ALLOW = 0, MIXED_CONTENT_NEVER_ALLOW = 1, MIXED_CONTENT_COMPATIBILITY_MODE = 2;
    public enum LayoutAlgorithm { NORMAL, SINGLE_COLUMN, NARROW_COLUMNS, TEXT_AUTOSIZING }
    public enum RenderPriority { NORMAL, HIGH, LOW }
    public static String getDefaultUserAgent(android.content.Context context) { return android.desktop.DesktopWeb.defaultUserAgent(); }

    public abstract boolean getJavaScriptEnabled();
    public abstract void setJavaScriptEnabled(boolean flag);
    public abstract boolean getDomStorageEnabled();
    public abstract void setDomStorageEnabled(boolean flag);
    public abstract String getUserAgentString();
    public abstract void setUserAgentString(String ua);
    public abstract boolean getMediaPlaybackRequiresUserGesture();
    public abstract void setMediaPlaybackRequiresUserGesture(boolean require);
    public abstract boolean getLoadsImagesAutomatically();
    public abstract void setLoadsImagesAutomatically(boolean flag);
    public abstract boolean getBlockNetworkImage();
    public abstract void setBlockNetworkImage(boolean flag);
    public abstract int getCacheMode();
    public abstract void setCacheMode(int mode);
    public abstract boolean getJavaScriptCanOpenWindowsAutomatically();
    public abstract void setJavaScriptCanOpenWindowsAutomatically(boolean flag);
    public abstract boolean supportMultipleWindows();
    public abstract void setSupportMultipleWindows(boolean support);

    public boolean getUseWideViewPort() { return true; }
    public void setUseWideViewPort(boolean use) {}
    public boolean getLoadWithOverviewMode() { return true; }
    public void setLoadWithOverviewMode(boolean overview) {}
    public boolean getDatabaseEnabled() { return true; }
    public void setDatabaseEnabled(boolean flag) {}
    public boolean getAllowFileAccess() { return false; }
    public void setAllowFileAccess(boolean allow) {}
    public boolean getAllowContentAccess() { return false; }
    public void setAllowContentAccess(boolean allow) {}
    public void setAllowFileAccessFromFileURLs(boolean flag) {}
    public void setAllowUniversalAccessFromFileURLs(boolean flag) {}
    public int getMixedContentMode() { return MIXED_CONTENT_COMPATIBILITY_MODE; }
    public void setMixedContentMode(int mode) {}
    public boolean supportZoom() { return true; }
    public void setSupportZoom(boolean support) {}
    public boolean getBuiltInZoomControls() { return false; }
    public void setBuiltInZoomControls(boolean enabled) {}
    public void setDisplayZoomControls(boolean enabled) {}
    public boolean getDisplayZoomControls() { return false; }
    public int getTextZoom() { return 100; }
    public void setTextZoom(int textZoom) {}
    public void setLayoutAlgorithm(LayoutAlgorithm l) {}
    public void setRenderPriority(RenderPriority p) {}
    public void setSafeBrowsingEnabled(boolean enabled) {}
    public void setOffscreenPreRaster(boolean enabled) {}
    public void setGeolocationEnabled(boolean flag) {}
    public void setSaveFormData(boolean save) {}
    public void setNeedInitialFocus(boolean flag) {}
    public void setDefaultTextEncodingName(String encoding) {}
    public void setAlgorithmicDarkeningAllowed(boolean allow) {}
    public void setForceDark(int forceDark) {}
    public void setMinimumFontSize(int size) {}
    public void setInitialScale(int scale) {}
}
