package android.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.view.View;

/** Rendue par AndroidView sur le bureau (DesktopViews) : bitmap ou ressource. */
public class ImageView extends View {
    public enum ScaleType { MATRIX, FIT_XY, FIT_START, FIT_CENTER, FIT_END, CENTER, CENTER_CROP, CENTER_INSIDE }
    private Bitmap bitmap;
    private int resource;
    private Drawable drawable;
    private ScaleType scaleType = ScaleType.FIT_CENTER;
    private boolean adjustViewBounds;
    private Integer tint;
    public ImageView(Context context) { super(context); }
    public ImageView(Context context, android.util.AttributeSet attrs) { super(context); }
    public void setImageBitmap(Bitmap bm) { bitmap = bm; resource = 0; drawable = null; invalidate(); }
    public Bitmap getImageBitmap() { return bitmap; }
    public void setImageResource(int resId) { resource = resId; bitmap = null; drawable = null; invalidate(); }
    public int getImageResource() { return resource; }
    public void setImageDrawable(Drawable d) { drawable = d; bitmap = d instanceof android.graphics.drawable.BitmapDrawable ? ((android.graphics.drawable.BitmapDrawable) d).getBitmap() : null; resource = d instanceof android.graphics.drawable.ResourceDrawable ? ((android.graphics.drawable.ResourceDrawable) d).getResourceId() : 0; }
    public Drawable getDrawable() { return drawable; }
    public ScaleType getScaleType() { return scaleType; }
    public void setScaleType(ScaleType scaleType) { this.scaleType = scaleType; }
    public void setAdjustViewBounds(boolean v) { adjustViewBounds = v; }
    public void setColorFilter(int color) { tint = color; }
    public Integer getTintDesktop() { return tint; }
    public void setImageTintList(android.content.res.ColorStateList list) { tint = list == null ? null : list.getDefaultColor(); }
    public void setMaxWidth(int maxWidth) {}
    public void setMaxHeight(int maxHeight) {}
}
