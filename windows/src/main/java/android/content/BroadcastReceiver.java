package android.content;

public abstract class BroadcastReceiver {
    public abstract void onReceive(Context context, Intent intent);
    public final PendingResult goAsync() { return new PendingResult(); }
    public static final class PendingResult { public void finish() {} }
}
