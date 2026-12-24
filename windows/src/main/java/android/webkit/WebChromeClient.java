package android.webkit;

import android.os.Message;
import android.view.View;

public class WebChromeClient {
    public interface CustomViewCallback { void onCustomViewHidden(); }
    public void onProgressChanged(WebView view, int newProgress) {}
    public void onReceivedTitle(WebView view, String title) {}
    public void onReceivedIcon(WebView view, android.graphics.Bitmap icon) {}
    public void onShowCustomView(View view, CustomViewCallback callback) {}
    public void onHideCustomView() {}
    public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) { return false; }
    public void onCloseWindow(WebView window) {}
    public boolean onConsoleMessage(ConsoleMessage consoleMessage) { return false; }
    public boolean onJsAlert(WebView view, String url, String message, JsResult result) { return false; }
    public boolean onJsConfirm(WebView view, String url, String message, JsResult result) { return false; }
    public android.graphics.Bitmap getDefaultVideoPoster() { return null; }
    public void onPermissionRequest(Object request) {}
    public static class JsResult { public void confirm() {} public void cancel() {} }
}
