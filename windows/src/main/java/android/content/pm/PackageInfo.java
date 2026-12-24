package android.content.pm;

public class PackageInfo {
    public Signature[] signatures;
    public String packageName = "fr.nekotv";
    public String versionName;
    public int versionCode;
    public long firstInstallTime, lastUpdateTime;
    public ApplicationInfo applicationInfo;
    public long getLongVersionCode() { return versionCode; }
    public void setLongVersionCode(long v) { versionCode = (int) v; }
}
