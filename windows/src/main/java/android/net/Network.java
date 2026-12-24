package android.net;

public class Network {
    public java.net.InetAddress[] getAllByName(String host) throws java.net.UnknownHostException { return java.net.InetAddress.getAllByName(host); }
    public javax.net.SocketFactory getSocketFactory() { return javax.net.SocketFactory.getDefault(); }
}
