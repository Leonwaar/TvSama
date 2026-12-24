package android.net;

@Deprecated
public class NetworkInfo {
    public boolean isConnected() { return true; }
    public boolean isConnectedOrConnecting() { return true; }
    public boolean isAvailable() { return true; }
    public int getType() { return ConnectivityManager.TYPE_ETHERNET; }
    public String getTypeName() { return "ETHERNET"; }
}
