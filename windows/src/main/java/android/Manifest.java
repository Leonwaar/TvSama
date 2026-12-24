package android;

public final class Manifest {
    private Manifest() {}
    public static final class permission {
        private permission() {}
        public static final String CAMERA = "android.permission.CAMERA", POST_NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS",
            RECORD_AUDIO = "android.permission.RECORD_AUDIO", INTERNET = "android.permission.INTERNET",
            READ_EXTERNAL_STORAGE = "android.permission.READ_EXTERNAL_STORAGE", WRITE_EXTERNAL_STORAGE = "android.permission.WRITE_EXTERNAL_STORAGE",
            SCHEDULE_EXACT_ALARM = "android.permission.SCHEDULE_EXACT_ALARM", USE_EXACT_ALARM = "android.permission.USE_EXACT_ALARM",
            REQUEST_INSTALL_PACKAGES = "android.permission.REQUEST_INSTALL_PACKAGES", ACCESS_NETWORK_STATE = "android.permission.ACCESS_NETWORK_STATE",
            CHANGE_WIFI_MULTICAST_STATE = "android.permission.CHANGE_WIFI_MULTICAST_STATE", WAKE_LOCK = "android.permission.WAKE_LOCK",
            FOREGROUND_SERVICE = "android.permission.FOREGROUND_SERVICE", READ_MEDIA_VIDEO = "android.permission.READ_MEDIA_VIDEO";
    }
}
