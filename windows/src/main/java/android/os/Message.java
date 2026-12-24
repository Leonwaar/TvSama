package android.os;

public final class Message {
    public int what, arg1, arg2;
    public Object obj;
    public Handler target;
    Runnable callback;
    private Bundle data;
    public long when;
    public static Message obtain() { return new Message(); }
    public static Message obtain(Handler h) { Message m = new Message(); m.target = h; return m; }
    public static Message obtain(Handler h, int what) { Message m = obtain(h); m.what = what; return m; }
    public static Message obtain(Handler h, int what, Object obj) { Message m = obtain(h, what); m.obj = obj; return m; }
    public static Message obtain(Handler h, int what, int arg1, int arg2, Object obj) { Message m = obtain(h, what, obj); m.arg1 = arg1; m.arg2 = arg2; return m; }
    public static Message obtain(Handler h, Runnable callback) { Message m = obtain(h); m.callback = callback; return m; }
    public Bundle getData() { if (data == null) data = new Bundle(); return data; }
    public Bundle peekData() { return data; }
    public void setData(Bundle data) { this.data = data; }
    public Runnable getCallback() { return callback; }
    public Handler getTarget() { return target; }
    public void sendToTarget() { target.sendMessage(this); }
    public void recycle() {}
}
