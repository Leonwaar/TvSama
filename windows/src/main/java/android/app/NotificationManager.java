package android.app;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Notifications Windows (zone de notification). */
public class NotificationManager {
    public static final int IMPORTANCE_UNSPECIFIED = -1000, IMPORTANCE_NONE = 0, IMPORTANCE_MIN = 1, IMPORTANCE_LOW = 2,
        IMPORTANCE_DEFAULT = 3, IMPORTANCE_HIGH = 4, IMPORTANCE_MAX = 5;
    private final Map<String, NotificationChannel> channels = new ConcurrentHashMap<>();
    public void createNotificationChannel(NotificationChannel channel) { channels.put(channel.getId(), channel); }
    public NotificationChannel getNotificationChannel(String id) { return channels.get(id); }
    public void deleteNotificationChannel(String id) { channels.remove(id); }
    public boolean areNotificationsEnabled() { return true; }
    public boolean canUseFullScreenIntent() { return true; }
    public void notify(int id, Notification notification) { notify(null, id, notification); }
    public void notify(String tag, int id, Notification notification) { android.desktop.DesktopRuntime.notify(tag, id, notification); }
    public void cancel(int id) { cancel(null, id); }
    public void cancel(String tag, int id) { android.desktop.DesktopRuntime.cancelNotification(tag, id); }
    public void cancelAll() { android.desktop.DesktopRuntime.cancelNotification(null, Integer.MIN_VALUE); }
}
