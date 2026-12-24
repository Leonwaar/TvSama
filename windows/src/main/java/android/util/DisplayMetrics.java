package android.util;

public class DisplayMetrics {
    public static final int DENSITY_DEFAULT = 160, DENSITY_LOW = 120, DENSITY_MEDIUM = 160, DENSITY_HIGH = 240, DENSITY_XHIGH = 320, DENSITY_TV = 213;
    public int widthPixels = 1920, heightPixels = 1080, densityDpi = 160;
    public float density = 1f, scaledDensity = 1f, xdpi = 96f, ydpi = 96f;
    public void setTo(DisplayMetrics o) { widthPixels = o.widthPixels; heightPixels = o.heightPixels; densityDpi = o.densityDpi; density = o.density; scaledDensity = o.scaledDensity; xdpi = o.xdpi; ydpi = o.ydpi; }
    public void setToDefaults() { widthPixels = 1920; heightPixels = 1080; density = 1f; densityDpi = 160; scaledDensity = 1f; }
}
