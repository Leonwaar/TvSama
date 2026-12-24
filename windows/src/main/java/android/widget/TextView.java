package android.widget;

import android.content.Context;
import android.view.View;

public class TextView extends View {
    private CharSequence text = "";
    private int textColor = android.graphics.Color.WHITE, gravity, maxLines = Integer.MAX_VALUE;
    private float textSize = 14f;
    public TextView(Context context) { super(context); }
    public TextView(Context context, android.util.AttributeSet attrs) { super(context); }
    public CharSequence getText() { return text; }
    public void setText(CharSequence text) { this.text = text == null ? "" : text; }
    public void setText(int resId) { setText(getContext().getString(resId)); }
    public void setTextColor(int color) { textColor = color; }
    public int getCurrentTextColor() { return textColor; }
    public void setTextSize(float size) { textSize = size; }
    public void setTextSize(int unit, float size) { textSize = size; }
    public float getTextSize() { return textSize; }
    public void setGravity(int gravity) { this.gravity = gravity; }
    public void setMaxLines(int maxLines) { this.maxLines = maxLines; }
    public void setSingleLine(boolean single) { maxLines = single ? 1 : Integer.MAX_VALUE; }
    public void setTypeface(android.graphics.Typeface tf) {}
    public void setTypeface(android.graphics.Typeface tf, int style) {}
    public void setEllipsize(Object where) {}
    public void setLineSpacing(float add, float mult) {}
    public void setShadowLayer(float radius, float dx, float dy, int color) {}
    public void setCompoundDrawablesWithIntrinsicBounds(int l, int t, int r, int b) {}
    public void setAllCaps(boolean allCaps) {}
    public void setIncludeFontPadding(boolean include) {}
}
