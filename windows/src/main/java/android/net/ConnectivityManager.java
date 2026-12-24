package android.net;

import java.net.NetworkInterface;
import java.util.Collections;

/** État du réseau du PC : une interface active et non bouclée suffit. */
public class ConnectivityManager {
    public static final int TYPE_MOBILE = 0, TYPE_WIFI = 1, TYPE_ETHERNET = 9;
    public static final String CONNECTIVITY_ACTION = "android.net.conn.CONNECTIVITY_CHANGE";
    private final Network network = new Network();
    static boolean online() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces()))
                if (ni.isUp() && !ni.isLoopback() && !ni.isVirtual() && ni.getInetAddresses().hasMoreElements()) return true;
        } catch (Exception ignored) { }
        return false;
    }
    public Network getActiveNetwork() { return online() ? network : null; }
    public Network[] getAllNetworks() { return online() ? new Network[] { network } : new Network[0]; }
    public NetworkCapabilities getNetworkCapabilities(Network n) { return n == null ? null : new NetworkCapabilities(); }
    @Deprecated public NetworkInfo getActiveNetworkInfo() { return online() ? new NetworkInfo() : null; }
    public boolean isActiveNetworkMetered() { return false; }
    public void registerDefaultNetworkCallback(NetworkCallback callback) {}
    public void registerNetworkCallback(NetworkRequest request, NetworkCallback callback) {}
    public void unregisterNetworkCallback(NetworkCallback callback) {}
    public boolean bindProcessToNetwork(Network network) { return true; }
    public static class NetworkCallback {
        public void onAvailable(Network network) {}
        public void onLost(Network network) {}
        public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {}
        public void onUnavailable() {}
    }
}
