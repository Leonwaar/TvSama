package android.os;

public class PowerManager {
    public static final int PARTIAL_WAKE_LOCK = 1, SCREEN_DIM_WAKE_LOCK = 6, FULL_WAKE_LOCK = 26, ACQUIRE_CAUSES_WAKEUP = 0x10000000, ON_AFTER_RELEASE = 0x20000000;
    public boolean isInteractive() { return true; }
    public boolean isPowerSaveMode() { return false; }
    public boolean isIgnoringBatteryOptimizations(String packageName) { return true; }
    public WakeLock newWakeLock(int levelAndFlags, String tag) { return new WakeLock(); }
    public static final class WakeLock {
        private boolean held;
        public void acquire() { held = true; }
        public void acquire(long timeout) { held = true; }
        public void release() { held = false; }
        public boolean isHeld() { return held; }
        public void setReferenceCounted(boolean value) {}
    }
}
