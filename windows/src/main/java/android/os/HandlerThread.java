package android.os;

public class HandlerThread extends Thread {
    private volatile Looper looper;
    private final Object lock = new Object();
    public HandlerThread(String name) { super(name); setDaemon(true); }
    public HandlerThread(String name, int priority) { this(name); }
    protected void onLooperPrepared() {}
    @Override public void run() {
        Looper.prepare();
        synchronized (lock) { looper = Looper.myLooper(); lock.notifyAll(); }
        onLooperPrepared();
        Looper.loop();
    }
    public Looper getLooper() {
        if (!isAlive()) return null;
        synchronized (lock) {
            while (isAlive() && looper == null) { try { lock.wait(); } catch (InterruptedException ignored) { } }
        }
        return looper;
    }
    public boolean quit() { Looper l = getLooper(); if (l != null) { l.quit(); return true; } return false; }
    public boolean quitSafely() { return quit(); }
    public int getThreadId() { return (int) getId(); }
}
