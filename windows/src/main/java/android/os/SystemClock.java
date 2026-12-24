package android.os;

public final class SystemClock {
    private SystemClock() {}
    private static final long ORIGIN = System.nanoTime();
    public static long elapsedRealtime() { return (System.nanoTime() - ORIGIN) / 1_000_000L + 60_000L; }
    public static long elapsedRealtimeNanos() { return System.nanoTime() - ORIGIN + 60_000_000_000L; }
    public static long uptimeMillis() { return elapsedRealtime(); }
    public static long currentThreadTimeMillis() { return elapsedRealtime(); }
    public static void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }
}
