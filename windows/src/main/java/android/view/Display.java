package android.view;

public class Display {
    public static final int DEFAULT_DISPLAY = 0;
    public int getDisplayId() { return 0; }
    public float getRefreshRate() { return android.desktop.DesktopRuntime.refreshRate(); }
    public int getRotation() { return 0; }
    public Mode getMode() { return new Mode(); }
    public Mode[] getSupportedModes() { return new Mode[] { new Mode() }; }
    public void getRealMetrics(android.util.DisplayMetrics out) { out.setTo(android.desktop.DesktopRuntime.displayMetrics()); }
    public void getMetrics(android.util.DisplayMetrics out) { getRealMetrics(out); }
    public static final class Mode {
        public int getModeId() { return 1; }
        public int getPhysicalWidth() { return android.desktop.DesktopRuntime.displayMetrics().widthPixels; }
        public int getPhysicalHeight() { return android.desktop.DesktopRuntime.displayMetrics().heightPixels; }
        public float getRefreshRate() { return android.desktop.DesktopRuntime.refreshRate(); }
    }
}
