package android.os;

import java.io.File;

public final class Environment {
    private Environment() {}
    public static final String DIRECTORY_DOWNLOADS = "Downloads", DIRECTORY_MOVIES = "Videos", DIRECTORY_MUSIC = "Music",
        DIRECTORY_PICTURES = "Pictures", DIRECTORY_DOCUMENTS = "Documents", DIRECTORY_DCIM = "DCIM";
    public static final String MEDIA_MOUNTED = "mounted";
    public static File getExternalStorageDirectory() { return new File(System.getProperty("user.home")); }
    public static File getExternalStoragePublicDirectory(String type) { return new File(System.getProperty("user.home"), type); }
    public static File getDataDirectory() { return android.desktop.Paths.root(); }
    public static File getDownloadCacheDirectory() { return android.desktop.Paths.dir("cache"); }
    public static String getExternalStorageState() { return MEDIA_MOUNTED; }
    public static String getExternalStorageState(File path) { return MEDIA_MOUNTED; }
    public static boolean isExternalStorageRemovable() { return false; }
    public static boolean isExternalStorageEmulated() { return false; }
}
