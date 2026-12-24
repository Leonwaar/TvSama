package android.view;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.desktop.DesktopRuntime;

/** Fenêtre de l'activité : le masquage des barres système passe la fenêtre Windows en plein écran. */
public class Window {
    public static final int FEATURE_NO_TITLE = 1, FEATURE_ACTIVITY_TRANSITIONS = 13;
    private final Context context;
    private final FrameDecor decor;
    private WindowManager.LayoutParams attributes = new WindowManager.LayoutParams();
    private int statusBarColor, navigationBarColor;
    private boolean navigationBarContrastEnforced = true, statusBarContrastEnforced = true;
    private final WindowInsetsController insetsController = new WindowInsetsController() {
        private int behavior;
        @Override public void hide(int types) { if ((types & WindowInsets.Type.systemBars()) != 0) DesktopRuntime.setFullscreen(true); }
        @Override public void show(int types) { if ((types & WindowInsets.Type.systemBars()) != 0) DesktopRuntime.setFullscreen(false); }
        @Override public void setSystemBarsBehavior(int behavior) { this.behavior = behavior; }
        @Override public int getSystemBarsBehavior() { return behavior; }
        @Override public void setSystemBarsAppearance(int appearance, int mask) {}
        @Override public int getSystemBarsAppearance() { return 0; }
    };

    private static final class FrameDecor extends android.widget.FrameLayout {
        FrameDecor(Context c) { super(c); setAttachedToWindow(true); }
    }

    public Window(Context context) { this.context = context; this.decor = new FrameDecor(context); }
    public final Context getContext() { return context; }
    public View getDecorView() { return decor; }
    public View peekDecorView() { return decor; }
    public View getCurrentFocus() { return null; }
    public WindowManager.LayoutParams getAttributes() { return attributes; }
    public void setAttributes(WindowManager.LayoutParams a) { attributes = a; DesktopRuntime.keepScreenOn(decor, (a.flags & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0); }
    public void addFlags(int flags) { attributes.flags |= flags; setAttributes(attributes); }
    public void clearFlags(int flags) { attributes.flags &= ~flags; setAttributes(attributes); }
    public void setFlags(int flags, int mask) { attributes.flags = (attributes.flags & ~mask) | (flags & mask); setAttributes(attributes); }
    public void setBackgroundDrawable(Drawable d) {}
    public void setBackgroundDrawableResource(int resId) {}
    public int getStatusBarColor() { return statusBarColor; }
    public void setStatusBarColor(int c) { statusBarColor = c; }
    public int getNavigationBarColor() { return navigationBarColor; }
    public void setNavigationBarColor(int c) { navigationBarColor = c; }
    public boolean isNavigationBarContrastEnforced() { return navigationBarContrastEnforced; }
    public void setNavigationBarContrastEnforced(boolean v) { navigationBarContrastEnforced = v; }
    public boolean isStatusBarContrastEnforced() { return statusBarContrastEnforced; }
    public void setStatusBarContrastEnforced(boolean v) { statusBarContrastEnforced = v; }
    public WindowInsetsController getInsetsController() { return insetsController; }
    public void setDecorFitsSystemWindows(boolean decorFitsSystemWindows) {}
    public void setSoftInputMode(int mode) {}
    public void setLayout(int width, int height) {}
    public void setGravity(int gravity) {}
    public void setDimAmount(float amount) {}
    public void setWindowAnimations(int resId) {}
    public boolean requestFeature(int featureId) { return true; }
    public void setNavigationBarDividerColor(int c) {}
    public void setSustainedPerformanceMode(boolean enable) {}
    public void setPreferMinimalPostProcessing(boolean v) {}
    public void setColorMode(int mode) {}
    public WindowManager getWindowManager() { return DesktopRuntime.windowManager(); }
    public void setContentView(View view) {}
    public boolean superDispatchKeyEvent(KeyEvent event) { return false; }
    public boolean superDispatchTouchEvent(MotionEvent event) { return false; }
    public boolean superDispatchGenericMotionEvent(MotionEvent event) { return false; }
}
