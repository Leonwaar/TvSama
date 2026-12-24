package android.widget;

import android.content.Context;

/** Message bref affiché en bas de la fenêtre TvSama. */
public class Toast {
    public static final int LENGTH_SHORT = 0, LENGTH_LONG = 1;
    private final CharSequence text;
    private final int duration;
    private Toast(CharSequence text, int duration) { this.text = text; this.duration = duration; }
    public static Toast makeText(Context context, CharSequence text, int duration) { return new Toast(text, duration); }
    public static Toast makeText(Context context, int resId, int duration) { return new Toast(context.getString(resId), duration); }
    public void show() { android.desktop.DesktopRuntime.toast(text == null ? "" : text.toString(), duration == LENGTH_LONG); }
    public void cancel() {}
    public void setGravity(int gravity, int x, int y) {}
    public int getDuration() { return duration; }
}
