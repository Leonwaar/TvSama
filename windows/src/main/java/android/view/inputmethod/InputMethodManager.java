package android.view.inputmethod;

import android.os.IBinder;
import android.view.View;

/** Pas de clavier virtuel sur un PC : le clavier physique est toujours là. */
public class InputMethodManager {
    public static final int SHOW_IMPLICIT = 1, SHOW_FORCED = 2, HIDE_IMPLICIT_ONLY = 1, HIDE_NOT_ALWAYS = 2;
    public boolean showSoftInput(View view, int flags) { return true; }
    public boolean hideSoftInputFromWindow(IBinder windowToken, int flags) { return true; }
    public void toggleSoftInput(int showFlags, int hideFlags) {}
    public boolean isActive() { return true; }
    public boolean isActive(View view) { return true; }
    public void restartInput(View view) {}
    public boolean isAcceptingText() { return false; }
}
