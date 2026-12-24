package android.os;

import java.awt.EventQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

/** Le fil principal Android est le fil d'interface AWT (celui de Compose Desktop). */
public final class Looper {
    private static final Looper MAIN = new Looper(null);
    private static final ThreadLocal<Looper> CURRENT = new ThreadLocal<>();

    private final Thread thread;
    private final BlockingQueue<Runnable> queue;
    private volatile boolean quitting;

    private Looper(Thread thread) {
        this.thread = thread;
        this.queue = thread == null ? null : new LinkedBlockingQueue<>();
    }

    public static Looper getMainLooper() { return MAIN; }
    public static Looper myLooper() {
        if (EventQueue.isDispatchThread()) return MAIN;
        return CURRENT.get();
    }
    public static void prepare() {
        if (CURRENT.get() != null) throw new RuntimeException("Only one Looper may be created per thread");
        CURRENT.set(new Looper(Thread.currentThread()));
    }
    public static void prepareMainLooper() {}
    public static void loop() {
        Looper me = CURRENT.get();
        if (me == null) throw new RuntimeException("No Looper; Looper.prepare() wasn't called on this thread.");
        while (!me.quitting) {
            try {
                Runnable next = me.queue.take();
                next.run();
            } catch (InterruptedException e) {
                return;
            }
        }
    }
    public Thread getThread() { return thread != null ? thread : mainThread(); }
    public boolean isCurrentThread() { return this == MAIN ? EventQueue.isDispatchThread() : Thread.currentThread() == thread; }
    public void quit() { quitting = true; if (queue != null) queue.offer(() -> {}); }
    public void quitSafely() { quit(); }

    void execute(Runnable task) {
        if (this == MAIN) EventQueue.invokeLater(task);
        else if (!quitting) queue.offer(task);
    }

    private static volatile Thread mainThread;
    private static Thread mainThread() {
        if (mainThread == null) {
            try { EventQueue.invokeAndWait(() -> mainThread = Thread.currentThread()); }
            catch (Exception ignored) { }
        }
        return mainThread;
    }
}
