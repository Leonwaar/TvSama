package android.content;

public class ContextWrapper extends Context {
    private Context base;
    public ContextWrapper(Context base) { this.base = base; }
    protected void attachBaseContext(Context base) { this.base = base; }
    @Override public Context getBaseContext() { return base != null ? base : this; }
}
