package android.content;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.AssetManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.desktop.DesktopRuntime;
import android.desktop.Paths;
import android.desktop.Prefs;
import android.os.Bundle;
import android.os.Looper;

import java.io.File;

/**
 * Context du bureau. Une seule « application » : les dossiers vivent sous %APPDATA%\TvSama,
 * les services système sont ceux de DesktopRuntime.
 */
public abstract class Context {
    public static final int MODE_PRIVATE = 0, MODE_APPEND = 0x8000, MODE_WORLD_READABLE = 1, MODE_WORLD_WRITEABLE = 2, MODE_MULTI_PROCESS = 4;
    public static final int BIND_AUTO_CREATE = 1, RECEIVER_EXPORTED = 2, RECEIVER_NOT_EXPORTED = 4, CONTEXT_IGNORE_SECURITY = 2;
    public static final String ACTIVITY_SERVICE = "activity", ALARM_SERVICE = "alarm", AUDIO_SERVICE = "audio",
        CLIPBOARD_SERVICE = "clipboard", CONNECTIVITY_SERVICE = "connectivity", INPUT_METHOD_SERVICE = "input_method",
        NOTIFICATION_SERVICE = "notification", POWER_SERVICE = "power", UI_MODE_SERVICE = "uimode",
        WIFI_SERVICE = "wifi", WINDOW_SERVICE = "window", DOWNLOAD_SERVICE = "download", STORAGE_SERVICE = "storage",
        LAYOUT_INFLATER_SERVICE = "layout_inflater", VIBRATOR_SERVICE = "vibrator", DISPLAY_SERVICE = "display",
        KEYGUARD_SERVICE = "keyguard", NSD_SERVICE = "servicediscovery", MEDIA_SESSION_SERVICE = "media_session",
        CAMERA_SERVICE = "camera", USB_SERVICE = "usb", TELEPHONY_SERVICE = "phone", INPUT_SERVICE = "input";

    public Context getApplicationContext() { return DesktopRuntime.application(); }
    public Context getBaseContext() { return this; }
    public String getPackageName() { return "fr.nekotv"; }
    public String getOpPackageName() { return getPackageName(); }
    public ApplicationInfo getApplicationInfo() { return DesktopRuntime.applicationInfo(); }
    public PackageManager getPackageManager() { return DesktopRuntime.packageManager(); }
    public Resources getResources() { return Resources.getSystem(); }
    public AssetManager getAssets() { return getResources().getAssets(); }
    public ContentResolver getContentResolver() { return DesktopRuntime.contentResolver(); }
    public Looper getMainLooper() { return Looper.getMainLooper(); }
    public ClassLoader getClassLoader() { return Context.class.getClassLoader(); }
    public Resources.Theme getTheme() { return getResources().newTheme(); }
    public void setTheme(int resid) {}

    public SharedPreferences getSharedPreferences(String name, int mode) { return Prefs.get(name); }
    public boolean deleteSharedPreferences(String name) { Prefs.get(name).edit().clear().commit(); return true; }

    public File getFilesDir() { return Paths.dir("files"); }
    public File getCacheDir() { return Paths.dir("cache"); }
    public File getCodeCacheDir() { return Paths.dir("code_cache"); }
    public File getNoBackupFilesDir() { return Paths.dir("no_backup"); }
    public File getDataDir() { return Paths.root(); }
    public File getExternalFilesDir(String type) { File f = type == null ? Paths.dir("external") : new File(Paths.dir("external"), type); f.mkdirs(); return f; }
    public File[] getExternalFilesDirs(String type) { return new File[] { getExternalFilesDir(type) }; }
    public File getExternalCacheDir() { return Paths.dir("external_cache"); }
    public File[] getExternalCacheDirs() { return new File[] { getExternalCacheDir() }; }
    public File getObbDir() { return Paths.dir("obb"); }
    public File getDir(String name, int mode) { return Paths.dir("app_" + name); }
    public File getDatabasePath(String name) { File f = new File(name); return f.isAbsolute() ? f : new File(Paths.dir("databases"), name); }
    public boolean deleteDatabase(String name) { return getDatabasePath(name).delete(); }
    public String[] databaseList() { String[] l = Paths.dir("databases").list(); return l == null ? new String[0] : l; }
    public File getFileStreamPath(String name) { return new File(getFilesDir(), name); }
    public java.io.FileInputStream openFileInput(String name) throws java.io.FileNotFoundException { return new java.io.FileInputStream(getFileStreamPath(name)); }
    public java.io.FileOutputStream openFileOutput(String name, int mode) throws java.io.FileNotFoundException { return new java.io.FileOutputStream(getFileStreamPath(name), (mode & MODE_APPEND) != 0); }
    public boolean deleteFile(String name) { return getFileStreamPath(name).delete(); }
    public String[] fileList() { String[] l = getFilesDir().list(); return l == null ? new String[0] : l; }

    public final String getString(int resId) { return getResources().getString(resId); }
    public final String getString(int resId, Object... formatArgs) { return getResources().getString(resId, formatArgs); }
    public final CharSequence getText(int resId) { return getResources().getText(resId); }
    public final int getColor(int id) { return getResources().getColor(id, null); }
    public final android.graphics.drawable.Drawable getDrawable(int id) { return getResources().getDrawable(id, null); }

    public Object getSystemService(String name) { return DesktopRuntime.systemService(name); }
    @SuppressWarnings("unchecked")
    public final <T> T getSystemService(Class<T> serviceClass) { return (T) DesktopRuntime.systemService(serviceClass); }
    public String getSystemServiceName(Class<?> serviceClass) { return DesktopRuntime.systemServiceName(serviceClass); }

    public void startActivity(Intent intent) { DesktopRuntime.startActivity(this, intent, null); }
    public void startActivity(Intent intent, Bundle options) { DesktopRuntime.startActivity(this, intent, options); }
    public ComponentName startService(Intent service) { return DesktopRuntime.startService(this, service); }
    public ComponentName startForegroundService(Intent service) { return DesktopRuntime.startService(this, service); }
    public boolean stopService(Intent service) { return DesktopRuntime.stopService(service); }
    public boolean bindService(Intent service, ServiceConnection conn, int flags) { return false; }
    public void unbindService(ServiceConnection conn) {}
    public void sendBroadcast(Intent intent) { DesktopRuntime.sendBroadcast(this, intent); }
    public void sendBroadcast(Intent intent, String receiverPermission) { sendBroadcast(intent); }
    public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter) { DesktopRuntime.registerReceiver(receiver, filter); return null; }
    public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter, int flags) { return registerReceiver(receiver, filter); }
    public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter, String permission, android.os.Handler scheduler) { return registerReceiver(receiver, filter); }
    public void unregisterReceiver(BroadcastReceiver receiver) { DesktopRuntime.unregisterReceiver(receiver); }

    public int checkSelfPermission(String permission) { return DesktopRuntime.checkPermission(permission); }
    public int checkCallingOrSelfPermission(String permission) { return checkSelfPermission(permission); }
    public int checkPermission(String permission, int pid, int uid) { return checkSelfPermission(permission); }

    public Context createConfigurationContext(Configuration overrideConfiguration) { return this; }
    public Context createPackageContext(String packageName, int flags) { return this; }
    public Context createDeviceProtectedStorageContext() { return this; }
    public boolean isDeviceProtectedStorage() { return false; }
    public boolean isRestricted() { return false; }

    public final android.content.res.TypedArray obtainStyledAttributes(int[] attrs) { return new android.content.res.TypedArray(); }
    public final android.content.res.TypedArray obtainStyledAttributes(int resid, int[] attrs) { return new android.content.res.TypedArray(); }
    public final android.content.res.TypedArray obtainStyledAttributes(android.util.AttributeSet set, int[] attrs) { return new android.content.res.TypedArray(); }
    public final android.content.res.TypedArray obtainStyledAttributes(android.util.AttributeSet set, int[] attrs, int a, int b) { return new android.content.res.TypedArray(); }
}
