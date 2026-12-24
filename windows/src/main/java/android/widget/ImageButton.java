package android.widget;

import android.content.Context;

public class ImageButton extends ImageView {
    public ImageButton(Context context) { super(context); setFocusable(true); setClickable(true); }
    public ImageButton(Context context, android.util.AttributeSet attrs) { this(context); }
}
