package android.app;

import android.content.ComponentName;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.res.Configuration;
import android.desktop.DesktopRuntime;
import android.os.Bundle;
import android.view.*;

/**
 * Activité Android tenue par une fenêtre du bureau (DesktopRuntime). Les touches et clics
 * passent par dispatchKeyEvent/dispatchTouchEvent avant Compose, comme sur Android.
 */
public class Activity extends ContextWrapper {
    public static final int RESULT_OK = -1, RESULT_CANCELED = 0, RESULT_FIRST_USER = 1;
    private Intent intent = new Intent();
    private Window window;
    private boolean finishing, destroyed, inPictureInPicture, resumed;
    private int requestedOrientation = -1, resultCode = RESULT_CANCELED;
    private Intent resultData;
    /** Vrai quand l'activité a laissé passer l'évènement vers la fenêtre (super.dispatch…). */
    public boolean desktopPassedToWindow;

    public Activity() { super(null); }

    public final void desktopAttach(Intent startIntent) {
        if (startIntent != null) intent = startIntent;
        window = new Window(this);
    }

    protected void onCreate(Bundle savedInstanceState) {}
    protected void onPostCreate(Bundle savedInstanceState) {}
    protected void onStart() {}
    protected void onRestart() {}
    protected void onResume() { resumed = true; }
    protected void onPostResume() {}
    protected void onPause() { resumed = false; }
    protected void onStop() {}
    protected void onDestroy() { destroyed = true; }
    protected void onNewIntent(Intent intent) {}
    protected void onUserLeaveHint() {}
    protected void onSaveInstanceState(Bundle outState) {}
    protected void onRestoreInstanceState(Bundle savedInstanceState) {}
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {}
    public void onConfigurationChanged(Configuration newConfig) {}
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, Configuration newConfig) { inPictureInPicture = isInPictureInPictureMode; }
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode) {}
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {}
    public void onWindowFocusChanged(boolean hasFocus) {}
    public void onBackPressed() { finish(); }
    public void onLowMemory() {}
    public void onTrimMemory(int level) {}
    public void onAttachedToWindow() {}
    public void onDetachedFromWindow() {}
    public void onUserInteraction() {}

    public boolean dispatchKeyEvent(KeyEvent event) { desktopPassedToWindow = true; return false; }
    public boolean dispatchTouchEvent(MotionEvent event) { desktopPassedToWindow = true; return false; }
    public boolean dispatchGenericMotionEvent(MotionEvent event) { desktopPassedToWindow = true; return false; }
    public boolean onKeyDown(int keyCode, KeyEvent event) { return false; }
    public boolean onKeyUp(int keyCode, KeyEvent event) { return false; }
    public boolean onTouchEvent(MotionEvent event) { return false; }
    public boolean onGenericMotionEvent(MotionEvent event) { return false; }

    public Intent getIntent() { return intent; }
    public void setIntent(Intent newIntent) { intent = newIntent; }
    public Window getWindow() { return window; }
    public WindowManager getWindowManager() { return DesktopRuntime.windowManager(); }
    public View getCurrentFocus() { return null; }
    public <T extends View> T findViewById(int id) { return window.getDecorView().findViewById(id); }
    public void setContentView(View view) { ((ViewGroup) window.getDecorView()).removeAllViews(); ((ViewGroup) window.getDecorView()).addView(view); }
    public void setContentView(int layoutResId) { throw new UnsupportedOperationException("Mise en page XML"); }
    public LayoutInflater getLayoutInflater() { return LayoutInflater.from(this); }
    public void runOnUiThread(Runnable action) { if (java.awt.EventQueue.isDispatchThread()) action.run(); else java.awt.EventQueue.invokeLater(action); }
    public void finish() { finishing = true; DesktopRuntime.finish(this); }
    public void finishAffinity() { finish(); }
    public void finishAndRemoveTask() { finish(); }
    public boolean isFinishing() { return finishing; }
    public boolean isDestroyed() { return destroyed; }
    public boolean isChangingConfigurations() { return false; }
    public boolean isTaskRoot() { return true; }
    public boolean moveTaskToBack(boolean nonRoot) { DesktopRuntime.minimize(); return true; }
    public void recreate() {}
    public int getRequestedOrientation() { return requestedOrientation; }
    public void setRequestedOrientation(int orientation) { requestedOrientation = orientation; }
    public ComponentName getComponentName() { return new ComponentName(this, getClass()); }
    public ComponentName getCallingActivity() { return null; }
    public final void setResult(int resultCode) { this.resultCode = resultCode; this.resultData = null; }
    public final void setResult(int resultCode, Intent data) { this.resultCode = resultCode; this.resultData = data; }
    public int desktopResultCode() { return resultCode; }
    public Intent desktopResultData() { return resultData; }
    public void startActivityForResult(Intent intent, int requestCode) { DesktopRuntime.startActivityForResult(this, intent, requestCode); }
    public void startActivityForResult(Intent intent, int requestCode, Bundle options) { startActivityForResult(intent, requestCode); }
    public final void requestPermissions(String[] permissions, int requestCode) {
        int[] results = new int[permissions.length];
        for (int i = 0; i < permissions.length; i++) results[i] = checkSelfPermission(permissions[i]);
        DesktopRuntime.post(() -> onRequestPermissionsResult(requestCode, permissions, results));
    }
    public boolean shouldShowRequestPermissionRationale(String permission) { return false; }
    public void overridePendingTransition(int enterAnim, int exitAnim) {}
    public boolean isInPictureInPictureMode() { return inPictureInPicture; }
    public boolean isInMultiWindowMode() { return false; }
    public boolean enterPictureInPictureMode(PictureInPictureParams params) { return DesktopRuntime.enterPictureInPicture(this); }
    public void enterPictureInPictureMode() { DesktopRuntime.enterPictureInPicture(this); }
    public void setPictureInPictureParams(PictureInPictureParams params) { DesktopRuntime.pictureInPictureParams(this, params); }
    public void setShowWhenLocked(boolean show) {}
    public void setTurnScreenOn(boolean on) {}
    public void setTitle(CharSequence title) { DesktopRuntime.setTitle(title); }
    public void setTaskDescription(Object description) {}
    public Application getApplication() { return DesktopRuntime.application(); }
    public boolean isResumedDesktop() { return resumed; }
    public void reportFullyDrawn() {}
}
