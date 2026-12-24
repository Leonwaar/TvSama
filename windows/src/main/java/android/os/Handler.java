package android.os;

import java.util.*;
import java.util.concurrent.*;

/** Handler sur le fil d'interface (Looper principal) ou sur un HandlerThread. */
public class Handler {
    public interface Callback { boolean handleMessage(Message msg); }

    private static final ScheduledExecutorService TIMER = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "tvsama-handler-timer"); t.setDaemon(true); return t;
    });

    private final Looper looper;
    private final Callback callback;
    private final Set<Entry> pending = ConcurrentHashMap.newKeySet();

    private static final class Entry {
        final Message message;
        volatile boolean cancelled;
        ScheduledFuture<?> future;
        Entry(Message message) { this.message = message; }
    }

    public Handler() { this(Looper.myLooper() != null ? Looper.myLooper() : Looper.getMainLooper(), null); }
    public Handler(Callback callback) { this(Looper.myLooper() != null ? Looper.myLooper() : Looper.getMainLooper(), callback); }
    public Handler(Looper looper) { this(looper, null); }
    public Handler(Looper looper, Callback callback) { this.looper = looper; this.callback = callback; }
    public static Handler createAsync(Looper looper) { return new Handler(looper); }
    public static Handler createAsync(Looper looper, Callback callback) { return new Handler(looper, callback); }

    /** Utilitaire du bureau : exécute sur le fil d'interface. */
    public static void runOnMain(Runnable task) { Looper.getMainLooper().execute(task); }

    public final Looper getLooper() { return looper; }

    public void handleMessage(Message msg) {}
    public void dispatchMessage(Message msg) {
        if (msg.callback != null) { msg.callback.run(); return; }
        if (callback != null && callback.handleMessage(msg)) return;
        handleMessage(msg);
    }

    private boolean enqueue(Message msg, long delayMillis) {
        msg.target = this;
        Entry entry = new Entry(msg);
        pending.add(entry);
        Runnable fire = () -> {
            if (entry.cancelled) return;
            pending.remove(entry);
            dispatchMessage(msg);
        };
        if (delayMillis <= 0) looper.execute(fire);
        else entry.future = TIMER.schedule(() -> looper.execute(fire), delayMillis, TimeUnit.MILLISECONDS);
        return true;
    }

    public final boolean post(Runnable r) { return enqueue(Message.obtain(this, r), 0); }
    public final boolean postDelayed(Runnable r, long delayMillis) { return enqueue(Message.obtain(this, r), delayMillis); }
    public final boolean postDelayed(Runnable r, Object token, long delayMillis) { Message m = Message.obtain(this, r); m.obj = token; return enqueue(m, delayMillis); }
    public final boolean postAtTime(Runnable r, long uptimeMillis) { return enqueue(Message.obtain(this, r), uptimeMillis - SystemClock.uptimeMillis()); }
    public final boolean postAtTime(Runnable r, Object token, long uptimeMillis) { Message m = Message.obtain(this, r); m.obj = token; return enqueue(m, uptimeMillis - SystemClock.uptimeMillis()); }
    public final boolean postAtFrontOfQueue(Runnable r) { return post(r); }
    public final boolean sendMessage(Message msg) { return enqueue(msg, 0); }
    public final boolean sendMessageDelayed(Message msg, long delayMillis) { return enqueue(msg, delayMillis); }
    public final boolean sendMessageAtTime(Message msg, long uptimeMillis) { return enqueue(msg, uptimeMillis - SystemClock.uptimeMillis()); }
    public final boolean sendEmptyMessage(int what) { return sendMessage(Message.obtain(this, what)); }
    public final boolean sendEmptyMessageDelayed(int what, long delayMillis) { return sendMessageDelayed(Message.obtain(this, what), delayMillis); }
    public final Message obtainMessage() { return Message.obtain(this); }
    public final Message obtainMessage(int what) { return Message.obtain(this, what); }
    public final Message obtainMessage(int what, Object obj) { return Message.obtain(this, what, obj); }
    public final Message obtainMessage(int what, int arg1, int arg2) { return Message.obtain(this, what, arg1, arg2, null); }
    public final Message obtainMessage(int what, int arg1, int arg2, Object obj) { return Message.obtain(this, what, arg1, arg2, obj); }

    private void cancelWhere(java.util.function.Predicate<Message> filter) {
        for (Entry e : new ArrayList<>(pending)) {
            if (filter.test(e.message)) {
                e.cancelled = true;
                if (e.future != null) e.future.cancel(false);
                pending.remove(e);
            }
        }
    }
    public final void removeCallbacks(Runnable r) { cancelWhere(m -> m.callback == r); }
    public final void removeCallbacks(Runnable r, Object token) { cancelWhere(m -> m.callback == r && (token == null || m.obj == token)); }
    public final void removeMessages(int what) { cancelWhere(m -> m.callback == null && m.what == what); }
    public final void removeMessages(int what, Object object) { cancelWhere(m -> m.callback == null && m.what == what && (object == null || m.obj == object)); }
    public final void removeCallbacksAndMessages(Object token) { cancelWhere(m -> token == null || m.obj == token); }
    public final boolean hasMessages(int what) { for (Entry e : pending) if (e.message.callback == null && e.message.what == what) return true; return false; }
    public final boolean hasCallbacks(Runnable r) { for (Entry e : pending) if (e.message.callback == r) return true; return false; }
}
