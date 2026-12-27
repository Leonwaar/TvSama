package android.app;

public class ActivityManager {
    /**
     * A PC counts as modest when Java has little room, when it has under 6 GB (Windows alone takes
     * a good part of 4 GB), or when its interface is drawn by the processor for want of a usable
     * graphics driver (noted at the previous launch, see fr.nekotv.desktop.RenderCheck).
     */
    public boolean isLowRamDevice() {
        if (Runtime.getRuntime().maxMemory() < 512L * 1024 * 1024) return true;
        MemoryInfo info = new MemoryInfo();
        getMemoryInfo(info);
        return lowEndPc(info.totalMem, android.desktop.Prefs.get("tvsama_desktop").getBoolean("software_rendering", false));
    }
    public static boolean lowEndPc(long totalMem, boolean softwareRendering) { return softwareRendering || totalMem < 6L * 1024 * 1024 * 1024; }
    public int getMemoryClass() { return (int) (Runtime.getRuntime().maxMemory() / (1024 * 1024)); }
    public int getLargeMemoryClass() { return getMemoryClass(); }
    public void getMemoryInfo(MemoryInfo out) {
        try {
            com.sun.management.OperatingSystemMXBean os = (com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean();
            out.totalMem = os.getTotalMemorySize();
            long available = linuxAvailable();
            // Linux : la mémoire libre au sens strict exclut le cache disque, que le système rend à la demande.
            out.availMem = available > 0 ? available : os.getFreeMemorySize();
        } catch (Throwable t) {
            out.totalMem = 8L << 30; out.availMem = 4L << 30;
        }
        out.threshold = 256L << 20;
        out.lowMemory = out.availMem < out.threshold;
    }
    /** MemAvailable de /proc/meminfo, en octets ; -1 hors Linux. */
    static long linuxAvailable() {
        java.io.File meminfo = new java.io.File("/proc/meminfo");
        if (!meminfo.isFile()) return -1;
        try (java.io.BufferedReader reader = java.nio.file.Files.newBufferedReader(meminfo.toPath())) {
            for (String line; (line = reader.readLine()) != null; ) {
                if (line.startsWith("MemAvailable:")) return Long.parseLong(line.replaceAll("[^0-9]", "")) * 1024L;
            }
        } catch (Exception ignored) { }
        return -1;
    }
    public static boolean isUserAMonkey() { return false; }
    public static boolean isRunningInTestHarness() { return false; }
    public java.util.List<RunningAppProcessInfo> getRunningAppProcesses() { return java.util.Collections.emptyList(); }
    public static class MemoryInfo { public long availMem, totalMem, threshold; public boolean lowMemory; }
    public static class RunningAppProcessInfo { public String processName; public int pid, importance; }
}
