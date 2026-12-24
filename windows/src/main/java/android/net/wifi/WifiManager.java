package android.net.wifi;

/** Pas de verrou multicast à prendre sur un PC : la découverte UDP fonctionne directement. */
public class WifiManager {
    public MulticastLock createMulticastLock(String tag) { return new MulticastLock(); }
    public WifiLock createWifiLock(int mode, String tag) { return new WifiLock(); }
    public boolean isWifiEnabled() { return true; }
    public WifiInfo getConnectionInfo() { return new WifiInfo(); }
    public static final int WIFI_MODE_FULL_HIGH_PERF = 3, WIFI_MODE_FULL_LOW_LATENCY = 4;
    public class MulticastLock {
        private boolean held;
        public void acquire() { held = true; }
        public void release() { held = false; }
        public boolean isHeld() { return held; }
        public void setReferenceCounted(boolean v) {}
    }
    public class WifiLock {
        private boolean held;
        public void acquire() { held = true; }
        public void release() { held = false; }
        public boolean isHeld() { return held; }
        public void setReferenceCounted(boolean v) {}
    }
    public static class WifiInfo {
        public String getSSID() { return "<unknown ssid>"; }
        public int getIpAddress() { return 0; }
    }
}
