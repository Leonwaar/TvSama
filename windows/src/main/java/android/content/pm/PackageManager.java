package android.content.pm;

import android.content.ComponentName;
import android.content.Intent;

import java.util.Collections;
import java.util.List;
import java.util.Set;

/** Un PC Windows : écran fixe (comme une TV), pas de caméra intégrée garantie, pas de tactile. */
public class PackageManager {
    public static final int GET_SIGNATURES = 64, GET_SIGNING_CERTIFICATES = 0x08000000;
    /** Pas de paquets APK sur le bureau. */
    public PackageInfo getPackageArchiveInfo(String path, int flags) { return null; }
    public static final int PERMISSION_GRANTED = 0, PERMISSION_DENIED = -1;
    public static final int GET_META_DATA = 0x80, GET_ACTIVITIES = 1, MATCH_DEFAULT_ONLY = 0x10000, MATCH_ALL = 0x20000;
    public static final int COMPONENT_ENABLED_STATE_DEFAULT = 0, COMPONENT_ENABLED_STATE_ENABLED = 1, COMPONENT_ENABLED_STATE_DISABLED = 2, DONT_KILL_APP = 1;
    public static final String FEATURE_LEANBACK = "android.software.leanback", FEATURE_TELEVISION = "android.hardware.type.television",
        FEATURE_TOUCHSCREEN = "android.hardware.touchscreen", FEATURE_CAMERA = "android.hardware.camera",
        FEATURE_CAMERA_ANY = "android.hardware.camera.any", FEATURE_CAMERA_FRONT = "android.hardware.camera.front",
        FEATURE_PICTURE_IN_PICTURE = "android.software.picture_in_picture", FEATURE_WIFI = "android.hardware.wifi",
        FEATURE_MICROPHONE = "android.hardware.microphone", FEATURE_LEANBACK_ONLY = "android.software.leanback_only",
        FEATURE_PC = "android.hardware.type.pc", FEATURE_ETHERNET = "android.hardware.ethernet",
        FEATURE_FAKETOUCH = "android.hardware.faketouch", FEATURE_AUTOMOTIVE = "android.hardware.type.automotive",
        FEATURE_WATCH = "android.hardware.type.watch";
    private static final Set<String> FEATURES = Set.of(FEATURE_LEANBACK, FEATURE_TELEVISION, FEATURE_PICTURE_IN_PICTURE,
        FEATURE_WIFI, FEATURE_PC, FEATURE_ETHERNET, FEATURE_FAKETOUCH);

    public boolean hasSystemFeature(String name) { return FEATURES.contains(name); }
    public boolean hasSystemFeature(String name, int version) { return hasSystemFeature(name); }
    public boolean canRequestPackageInstalls() { return true; }
    public PackageInfo getPackageInfo(String packageName, int flags) throws NameNotFoundException {
        if (!"fr.nekotv".equals(packageName)) throw new NameNotFoundException(packageName);
        return android.desktop.DesktopRuntime.packageInfo();
    }
    public PackageInfo getPackageInfo(String packageName, PackageInfoFlags flags) throws NameNotFoundException { return getPackageInfo(packageName, 0); }
    public ApplicationInfo getApplicationInfo(String packageName, int flags) throws NameNotFoundException { return android.desktop.DesktopRuntime.applicationInfo(); }
    public Intent getLaunchIntentForPackage(String packageName) { return null; }
    public Intent getLeanbackLaunchIntentForPackage(String packageName) { return null; }
    public List<ResolveInfo> queryIntentActivities(Intent intent, int flags) { return Collections.emptyList(); }
    public ResolveInfo resolveActivity(Intent intent, int flags) { return null; }
    public int checkPermission(String permName, String packageName) { return PERMISSION_GRANTED; }
    public void setComponentEnabledSetting(ComponentName name, int state, int flags) {}
    public int getComponentEnabledSetting(ComponentName name) { return COMPONENT_ENABLED_STATE_DEFAULT; }
    public CharSequence getApplicationLabel(ApplicationInfo info) { return "TvSama"; }
    public String getInstallerPackageName(String packageName) { return null; }
    public boolean isInstantApp() { return false; }

    public static class NameNotFoundException extends Exception {
        public NameNotFoundException() {}
        public NameNotFoundException(String name) { super(name); }
    }
    public static final class PackageInfoFlags {
        public static PackageInfoFlags of(long value) { return new PackageInfoFlags(); }
    }
}
