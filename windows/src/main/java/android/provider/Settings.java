package android.provider;

import android.content.ContentResolver;

public final class Settings {
    private Settings() {}
    public static final String ACTION_SETTINGS = "android.settings.SETTINGS",
        ACTION_MANAGE_UNKNOWN_APP_SOURCES = "android.settings.MANAGE_UNKNOWN_APP_SOURCES",
        ACTION_REQUEST_SCHEDULE_EXACT_ALARM = "android.settings.REQUEST_SCHEDULE_EXACT_ALARM",
        ACTION_APPLICATION_DETAILS_SETTINGS = "android.settings.APPLICATION_DETAILS_SETTINGS",
        ACTION_APP_NOTIFICATION_SETTINGS = "android.settings.APP_NOTIFICATION_SETTINGS",
        ACTION_WIFI_SETTINGS = "android.settings.WIFI_SETTINGS",
        ACTION_MANAGE_OVERLAY_PERMISSION = "android.settings.action.MANAGE_OVERLAY_PERMISSION",
        EXTRA_APP_PACKAGE = "android.provider.extra.APP_PACKAGE";
    public static final class Secure {
        public static final String ANDROID_ID = "android_id";
        public static String getString(ContentResolver resolver, String name) {
            if (ANDROID_ID.equals(name)) return android.desktop.DesktopRuntime.installationId();
            return null;
        }
    }
    public static final class Global {
        public static final String DEVICE_NAME = "device_name", ANIMATOR_DURATION_SCALE = "animator_duration_scale", TRANSITION_ANIMATION_SCALE = "transition_animation_scale";
        public static String getString(ContentResolver resolver, String name) { return DEVICE_NAME.equals(name) ? android.desktop.DesktopRuntime.deviceName() : null; }
        public static float getFloat(ContentResolver resolver, String name, float def) { return def; }
        public static int getInt(ContentResolver resolver, String name, int def) { return def; }
    }
    public static final class System {
        public static String getString(ContentResolver resolver, String name) { return null; }
        public static int getInt(ContentResolver resolver, String name, int def) { return def; }
        public static boolean canWrite(android.content.Context context) { return true; }
    }
    public static boolean canDrawOverlays(android.content.Context context) { return true; }
}
