package android.app;

public class ActivityManager {
    public boolean isLowRamDevice() { return Runtime.getRuntime().maxMemory() < 512L * 1024 * 1024; }
    public int getMemoryClass() { return (int) (Runtime.getRuntime().maxMemory() / (1024 * 1024)); }
    public int getLargeMemoryClass() { return getMemoryClass(); }
    public void getMemoryInfo(MemoryInfo out) {
        try {
            com.sun.management.OperatingSystemMXBean os = (com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean();
            out.totalMem = os.getTotalMemorySize();
            out.availMem = os.getFreeMemorySize();
        } catch (Throwable t) {
            out.totalMem = 8L << 30; out.availMem = 4L << 30;
        }
        out.threshold = 256L << 20;
        out.lowMemory = out.availMem < out.threshold;
    }
    public static boolean isUserAMonkey() { return false; }
    public static boolean isRunningInTestHarness() { return false; }
    public java.util.List<RunningAppProcessInfo> getRunningAppProcesses() { return java.util.Collections.emptyList(); }
    public static class MemoryInfo { public long availMem, totalMem, threshold; public boolean lowMemory; }
    public static class RunningAppProcessInfo { public String processName; public int pid, importance; }
}
