package android.app;

import android.content.res.Configuration;

/** Le PC tient le rôle de la télévision / du projecteur. */
public class UiModeManager {
    public static final int MODE_NIGHT_AUTO = 0, MODE_NIGHT_NO = 1, MODE_NIGHT_YES = 2;
    public int getCurrentModeType() { return android.desktop.DesktopRuntime.configuration().uiMode & Configuration.UI_MODE_TYPE_MASK; }
    public int getNightMode() { return MODE_NIGHT_YES; }
    public void setNightMode(int mode) {}
}
