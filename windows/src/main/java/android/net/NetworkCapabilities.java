package android.net;

public final class NetworkCapabilities {
    public static final int NET_CAPABILITY_INTERNET = 12, NET_CAPABILITY_VALIDATED = 16, NET_CAPABILITY_NOT_METERED = 11, NET_CAPABILITY_NOT_VPN = 15;
    public static final int TRANSPORT_CELLULAR = 0, TRANSPORT_WIFI = 1, TRANSPORT_BLUETOOTH = 2, TRANSPORT_ETHERNET = 3, TRANSPORT_VPN = 4;
    public boolean hasCapability(int capability) { return capability != NET_CAPABILITY_NOT_VPN || true; }
    public boolean hasTransport(int transport) { return transport == TRANSPORT_ETHERNET || transport == TRANSPORT_WIFI; }
    public int getLinkDownstreamBandwidthKbps() { return 100_000; }
    public int getLinkUpstreamBandwidthKbps() { return 20_000; }
}
