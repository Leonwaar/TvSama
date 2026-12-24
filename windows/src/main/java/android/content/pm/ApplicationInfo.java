package android.content.pm;

public class ApplicationInfo {
    public static final int FLAG_DEBUGGABLE = 2, FLAG_SYSTEM = 1, FLAG_LARGE_HEAP = 0x100000, FLAG_EXTERNAL_STORAGE = 0x40000;
    public String packageName = "fr.nekotv";
    public String sourceDir, publicSourceDir, dataDir, nativeLibraryDir, processName = "fr.nekotv";
    public int flags, targetSdkVersion = 36, minSdkVersion = 23, uid = 10000;
    public boolean enabled = true;
    public CharSequence loadLabel(PackageManager pm) { return "TvSama"; }
}
