package android.app;

import android.content.Context;
import android.content.Intent;

public final class PendingIntent {
    public static final int FLAG_ONE_SHOT = 0x40000000, FLAG_NO_CREATE = 0x20000000, FLAG_CANCEL_CURRENT = 0x10000000,
        FLAG_UPDATE_CURRENT = 0x08000000, FLAG_IMMUTABLE = 0x04000000, FLAG_MUTABLE = 0x02000000;
    public enum Kind { ACTIVITY, BROADCAST, SERVICE }
    public final Kind kind;
    public final Intent intent;
    public final int requestCode;
    private final Context context;
    private PendingIntent(Context context, Kind kind, int requestCode, Intent intent) { this.context = context; this.kind = kind; this.requestCode = requestCode; this.intent = intent; }
    public static PendingIntent getActivity(Context c, int requestCode, Intent intent, int flags) { return new PendingIntent(c, Kind.ACTIVITY, requestCode, intent); }
    public static PendingIntent getBroadcast(Context c, int requestCode, Intent intent, int flags) {
        if ((flags & FLAG_NO_CREATE) != 0 && !android.desktop.DesktopRuntime.hasAlarm(intent)) return null;
        return new PendingIntent(c, Kind.BROADCAST, requestCode, intent);
    }
    public static PendingIntent getService(Context c, int requestCode, Intent intent, int flags) { return new PendingIntent(c, Kind.SERVICE, requestCode, intent); }
    public static PendingIntent getForegroundService(Context c, int requestCode, Intent intent, int flags) { return getService(c, requestCode, intent, flags); }
    public void send() {
        switch (kind) {
            case ACTIVITY: context.startActivity(intent); break;
            case BROADCAST: context.sendBroadcast(intent); break;
            case SERVICE: context.startService(intent); break;
        }
    }
    public void cancel() { android.desktop.DesktopRuntime.cancelAlarm(intent); }
    @Override public boolean equals(Object o) { return o instanceof PendingIntent && ((PendingIntent) o).kind == kind && ((PendingIntent) o).intent.filterEquals(intent); }
    @Override public int hashCode() { return java.util.Objects.hash(kind, intent.getAction(), intent.getData()); }
}
