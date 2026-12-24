package android.app;

import android.content.ContextWrapper;
import android.content.Intent;
import android.os.IBinder;

/** Service Android exécuté dans le processus du bureau (DesktopRuntime.startService). */
public abstract class Service extends ContextWrapper {
    public static final int START_STICKY = 1, START_NOT_STICKY = 2, START_REDELIVER_INTENT = 3, START_STICKY_COMPATIBILITY = 0;
    public static final int STOP_FOREGROUND_REMOVE = 1, STOP_FOREGROUND_DETACH = 2;
    public Service() { super(null); }
    public void onCreate() {}
    public int onStartCommand(Intent intent, int flags, int startId) { return START_NOT_STICKY; }
    public abstract IBinder onBind(Intent intent);
    public boolean onUnbind(Intent intent) { return false; }
    public void onDestroy() {}
    public void onTimeout(int startId) {}
    public void onTimeout(int startId, int fgsType) {}
    public void onTaskRemoved(Intent rootIntent) {}
    public void onLowMemory() {}
    public void onTrimMemory(int level) {}
    public final void startForeground(int id, Notification notification) { android.desktop.DesktopRuntime.foregroundNotification(this, id, notification); }
    public final void startForeground(int id, Notification notification, int foregroundServiceType) { startForeground(id, notification); }
    public final void stopForeground(boolean removeNotification) { android.desktop.DesktopRuntime.stopForeground(this, removeNotification); }
    public final void stopForeground(int flags) { stopForeground((flags & STOP_FOREGROUND_REMOVE) != 0); }
    public final void stopSelf() { android.desktop.DesktopRuntime.stopService(this); }
    public final void stopSelf(int startId) { stopSelf(); }
    public final boolean stopSelfResult(int startId) { stopSelf(); return true; }
    public final Application getApplication() { return android.desktop.DesktopRuntime.application(); }
}
