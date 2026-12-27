package android.os;

public final class Process {
    private Process() {}
    public static final int THREAD_PRIORITY_DEFAULT = 0, THREAD_PRIORITY_LOWEST = 19, THREAD_PRIORITY_BACKGROUND = 10,
        THREAD_PRIORITY_FOREGROUND = -2, THREAD_PRIORITY_DISPLAY = -4, THREAD_PRIORITY_URGENT_DISPLAY = -8,
        THREAD_PRIORITY_AUDIO = -16, THREAD_PRIORITY_URGENT_AUDIO = -19, THREAD_PRIORITY_MORE_FAVORABLE = -1,
        THREAD_PRIORITY_LESS_FAVORABLE = 1;
    private static final ThreadLocal<Integer> NICE = ThreadLocal.withInitial(() -> 0);
    /** Temps processeur du processus, en millisecondes (tous fils confondus). */
    public static long getElapsedCpuTime() {
        java.lang.management.OperatingSystemMXBean os = java.lang.management.ManagementFactory.getOperatingSystemMXBean();
        if (os instanceof com.sun.management.OperatingSystemMXBean) return ((com.sun.management.OperatingSystemMXBean) os).getProcessCpuTime() / 1_000_000L;
        return 0L;
    }
    public static int myPid() { return (int) ProcessHandle.current().pid(); }
    public static int myTid() { return (int) Thread.currentThread().getId(); }
    public static int myUid() { return 10000; }
    public static void killProcess(int pid) { if (pid == myPid()) { android.desktop.Prefs.flushAll(); Runtime.getRuntime().halt(0); } }
    public static void setThreadPriority(int priority) {
        NICE.set(priority);
        Thread t = Thread.currentThread();
        // nice Android -20..19 → priorité Java 10..1
        int javaPriority = Math.max(Thread.MIN_PRIORITY, Math.min(Thread.MAX_PRIORITY, 5 - priority / 4));
        t.setPriority(javaPriority);
    }
    public static void setThreadPriority(int tid, int priority) { if (tid == myTid()) setThreadPriority(priority); }
    public static int getThreadPriority(int tid) { return tid == myTid() ? NICE.get() : 0; }
}
