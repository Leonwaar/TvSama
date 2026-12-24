package android.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/**
 * Vue Android minimale. Sur le bureau, l'interface est en Compose ; les rares vues créées par le
 * code partagé (ImageView d'un QR code, WebView) sont rendues par AndroidView (DesktopViews).
 */
public class View {
    public static final int VISIBLE = 0, INVISIBLE = 4, GONE = 8;
    public static final int LAYER_TYPE_NONE = 0, LAYER_TYPE_SOFTWARE = 1, LAYER_TYPE_HARDWARE = 2;
    public static final int FOCUS_BACKWARD = 1, FOCUS_FORWARD = 2, FOCUS_LEFT = 17, FOCUS_UP = 33, FOCUS_RIGHT = 66, FOCUS_DOWN = 130;
    public static final int SYSTEM_UI_FLAG_VISIBLE = 0, SYSTEM_UI_FLAG_LOW_PROFILE = 1, SYSTEM_UI_FLAG_HIDE_NAVIGATION = 2,
        SYSTEM_UI_FLAG_FULLSCREEN = 4, SYSTEM_UI_FLAG_LAYOUT_STABLE = 0x100, SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION = 0x200,
        SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN = 0x400, SYSTEM_UI_FLAG_IMMERSIVE = 0x800, SYSTEM_UI_FLAG_IMMERSIVE_STICKY = 0x1000;
    public static final int IMPORTANT_FOR_ACCESSIBILITY_AUTO = 0, IMPORTANT_FOR_ACCESSIBILITY_YES = 1, IMPORTANT_FOR_ACCESSIBILITY_NO = 2;
    public static final int TEXT_ALIGNMENT_CENTER = 4, LAYOUT_DIRECTION_LTR = 0, NO_ID = -1;
    public static final int SCROLLBARS_INSIDE_OVERLAY = 0, OVER_SCROLL_NEVER = 2, DRAWING_CACHE_QUALITY_HIGH = 0x100000;
    public static final int SHOW_BUFFERING_WHEN_PLAYING = 1;

    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int visibility = VISIBLE, id = NO_ID, layerType, systemUiVisibility, backgroundColor;
    private float alpha = 1f, translationX, translationY, scaleX = 1f, scaleY = 1f, elevation;
    private boolean focusable = true, focusableInTouchMode, clickable, longClickable, enabled = true, keepScreenOn, focused, selected, activated, attached;
    private CharSequence contentDescription;
    private Object tag;
    private ViewGroup.LayoutParams layoutParams;
    ViewParent parent;
    private int left, top, width, height, paddingLeft, paddingTop, paddingRight, paddingBottom;
    private OnClickListener onClick;
    private OnTouchListener onTouch;
    private OnKeyListener onKey;
    private OnFocusChangeListener onFocusChange;
    private Drawable background;

    private static final java.util.concurrent.atomic.AtomicInteger NEXT_ID = new java.util.concurrent.atomic.AtomicInteger(1);
    public static int generateViewId() { return NEXT_ID.getAndIncrement(); }
    private Object stateListAnimator;
    public Object getStateListAnimator() { return stateListAnimator; }
    public void setStateListAnimator(Object animator) { stateListAnimator = animator; }
    public View(Context context) { this.context = context; }
    public View(Context context, android.util.AttributeSet attrs) { this(context); }
    public View(Context context, android.util.AttributeSet attrs, int defStyleAttr) { this(context); }

    public final Context getContext() { return context; }
    public android.content.res.Resources getResources() { return context.getResources(); }
    public Handler getHandler() { return handler; }
    public boolean post(Runnable action) { return handler.post(action); }
    public boolean postDelayed(Runnable action, long delayMillis) { return handler.postDelayed(action, delayMillis); }
    public void postOnAnimation(Runnable action) { handler.post(action); }
    public boolean removeCallbacks(Runnable action) { handler.removeCallbacks(action); return true; }
    public void invalidate() {}
    public void postInvalidate() {}
    public void requestLayout() {}
    public void forceLayout() {}

    public int getVisibility() { return visibility; }
    public void setVisibility(int visibility) { this.visibility = visibility; }
    public boolean isShown() { return visibility == VISIBLE; }
    public float getAlpha() { return alpha; }
    public void setAlpha(float alpha) { this.alpha = alpha; }
    public int getId() { return id; }
    public void setId(int id) { this.id = id; }
    public Object getTag() { return tag; }
    public void setTag(Object tag) { this.tag = tag; }
    public CharSequence getContentDescription() { return contentDescription; }
    public void setContentDescription(CharSequence d) { contentDescription = d; }
    public boolean isFocusable() { return focusable; }
    public void setFocusable(boolean v) { focusable = v; }
    public void setFocusable(int v) { focusable = v != 0; }
    public boolean isFocusableInTouchMode() { return focusableInTouchMode; }
    public void setFocusableInTouchMode(boolean v) { focusableInTouchMode = v; }
    public boolean isClickable() { return clickable; }
    public void setClickable(boolean v) { clickable = v; }
    public boolean isLongClickable() { return longClickable; }
    public void setLongClickable(boolean v) { longClickable = v; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean v) { enabled = v; }
    public boolean isSelected() { return selected; }
    public void setSelected(boolean v) { selected = v; }
    public boolean isActivated() { return activated; }
    public void setActivated(boolean v) { activated = v; }
    public boolean getKeepScreenOn() { return keepScreenOn; }
    public void setKeepScreenOn(boolean v) { keepScreenOn = v; android.desktop.DesktopRuntime.keepScreenOn(this, v); }
    public boolean hasFocus() { return focused; }
    public boolean isFocused() { return focused; }
    public boolean requestFocus() { focused = true; if (onFocusChange != null) onFocusChange.onFocusChange(this, true); return true; }
    public boolean requestFocus(int direction) { return requestFocus(); }
    public boolean requestFocusFromTouch() { return requestFocus(); }
    public void clearFocus() { focused = false; if (onFocusChange != null) onFocusChange.onFocusChange(this, false); }
    public View findFocus() { return focused ? this : null; }
    public View focusSearch(int direction) { return null; }
    public boolean isInTouchMode() { return false; }
    public boolean isAttachedToWindow() { return attached; }
    public void setAttachedToWindow(boolean attached) { this.attached = attached; if (attached) onAttachedToWindow(); else onDetachedFromWindow(); }
    protected void onAttachedToWindow() {}
    protected void onDetachedFromWindow() {}
    public void onWindowFocusChanged(boolean hasWindowFocus) {}
    public boolean isLaidOut() { return attached; }
    public IBinder getWindowToken() { return null; }
    public View getRootView() { View v = this; while (v.parent instanceof View) v = (View) v.parent; return v; }
    public final ViewParent getParent() { return parent; }
    public ViewGroup.LayoutParams getLayoutParams() { return layoutParams; }
    public void setLayoutParams(ViewGroup.LayoutParams params) { layoutParams = params; }
    public int getLayerType() { return layerType; }
    public void setLayerType(int layerType, android.graphics.Paint paint) { this.layerType = layerType; }
    public int getSystemUiVisibility() { return systemUiVisibility; }
    public void setSystemUiVisibility(int v) { systemUiVisibility = v; android.desktop.DesktopRuntime.systemUiVisibility(v); }
    public void setBackgroundColor(int color) { backgroundColor = color; }
    public int getBackgroundColorDesktop() { return backgroundColor; }
    public void setBackground(Drawable d) { background = d; }
    public void setBackgroundDrawable(Drawable d) { background = d; }
    public Drawable getBackground() { return background; }
    public void setBackgroundResource(int resid) {}
    public float getTranslationX() { return translationX; }
    public void setTranslationX(float v) { translationX = v; }
    public float getTranslationY() { return translationY; }
    public void setTranslationY(float v) { translationY = v; }
    public float getScaleX() { return scaleX; }
    public void setScaleX(float v) { scaleX = v; }
    public float getScaleY() { return scaleY; }
    public void setScaleY(float v) { scaleY = v; }
    public float getElevation() { return elevation; }
    public void setElevation(float v) { elevation = v; }
    public void setPadding(int l, int t, int r, int b) { paddingLeft = l; paddingTop = t; paddingRight = r; paddingBottom = b; }
    public int getPaddingLeft() { return paddingLeft; }
    public int getPaddingTop() { return paddingTop; }
    public int getPaddingRight() { return paddingRight; }
    public int getPaddingBottom() { return paddingBottom; }
    public final int getWidth() { return width; }
    public final int getHeight() { return height; }
    public final int getMeasuredWidth() { return width; }
    public final int getMeasuredHeight() { return height; }
    public final int getLeft() { return left; }
    public final int getTop() { return top; }
    public final int getRight() { return left + width; }
    public final int getBottom() { return top + height; }
    public float getX() { return left + translationX; }
    public float getY() { return top + translationY; }
    public void setX(float x) { translationX = x - left; }
    public void setY(float y) { translationY = y - top; }
    public void layout(int l, int t, int r, int b) { left = l; top = t; width = r - l; height = b - t; }
    public void measure(int widthMeasureSpec, int heightMeasureSpec) {}
    public void getLocationOnScreen(int[] outLocation) { outLocation[0] = left; outLocation[1] = top; }
    public void getLocationInWindow(int[] outLocation) { getLocationOnScreen(outLocation); }
    public boolean getGlobalVisibleRect(Rect r) { r.set(left, top, left + width, top + height); return visibility == VISIBLE; }
    public void getHitRect(Rect r) { r.set(left, top, left + width, top + height); }
    public void setImportantForAccessibility(int mode) {}
    public void setOverScrollMode(int mode) {}
    public void setScrollBarStyle(int style) {}
    public void setVerticalScrollBarEnabled(boolean enabled) {}
    public void setHorizontalScrollBarEnabled(boolean enabled) {}
    public void setSoundEffectsEnabled(boolean enabled) {}
    public void setHapticFeedbackEnabled(boolean enabled) {}
    public boolean performHapticFeedback(int feedbackConstant) { return false; }
    public void setTextAlignment(int alignment) {}
    public void setLayoutDirection(int direction) {}
    public void bringToFront() {}
    public void setWillNotDraw(boolean willNotDraw) {}
    public void setDrawingCacheEnabled(boolean enabled) {}
    public void setFitsSystemWindows(boolean fit) {}
    public void setOnApplyWindowInsetsListener(Object listener) {}
    public void onDraw(Canvas canvas) {}
    public void draw(Canvas canvas) { onDraw(canvas); }
    public ViewPropertyAnimator animate() { return new ViewPropertyAnimator(this); }
    @SuppressWarnings("unchecked") public <T extends View> T findViewById(int id) { return this.id == id ? (T) this : null; }

    public interface OnClickListener { void onClick(View v); }
    public interface OnLongClickListener { boolean onLongClick(View v); }
    public interface OnTouchListener { boolean onTouch(View v, MotionEvent event); }
    public interface OnKeyListener { boolean onKey(View v, int keyCode, KeyEvent event); }
    public interface OnFocusChangeListener { void onFocusChange(View v, boolean hasFocus); }
    public interface OnGenericMotionListener { boolean onGenericMotion(View v, MotionEvent event); }
    public interface OnLayoutChangeListener { void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob); }
    public interface OnAttachStateChangeListener { void onViewAttachedToWindow(View v); void onViewDetachedFromWindow(View v); }
    public void setOnClickListener(OnClickListener l) { onClick = l; clickable = true; }
    public void setOnLongClickListener(OnLongClickListener l) {}
    public void setOnTouchListener(OnTouchListener l) { onTouch = l; }
    public void setOnKeyListener(OnKeyListener l) { onKey = l; }
    public void setOnFocusChangeListener(OnFocusChangeListener l) { onFocusChange = l; }
    public OnFocusChangeListener getOnFocusChangeListener() { return onFocusChange; }
    public void setOnGenericMotionListener(OnGenericMotionListener l) {}
    public void addOnLayoutChangeListener(OnLayoutChangeListener l) {}
    public void removeOnLayoutChangeListener(OnLayoutChangeListener l) {}
    public void addOnAttachStateChangeListener(OnAttachStateChangeListener l) {}
    public void removeOnAttachStateChangeListener(OnAttachStateChangeListener l) {}
    public boolean performClick() { if (onClick != null) { onClick.onClick(this); return true; } return false; }
    public boolean callOnClick() { return performClick(); }
    public boolean dispatchTouchEvent(MotionEvent event) { if (onTouch != null && onTouch.onTouch(this, event)) return true; return onTouchEvent(event); }
    public boolean onTouchEvent(MotionEvent event) { if (event.getActionMasked() == MotionEvent.ACTION_UP && clickable) return performClick(); return clickable; }
    public boolean dispatchGenericMotionEvent(MotionEvent event) { return onGenericMotionEvent(event); }
    public boolean onGenericMotionEvent(MotionEvent event) { return false; }
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (onKey != null && onKey.onKey(this, event.getKeyCode(), event)) return true;
        return event.getAction() == KeyEvent.ACTION_DOWN ? onKeyDown(event.getKeyCode(), event) : onKeyUp(event.getKeyCode(), event);
    }
    public boolean onKeyDown(int keyCode, KeyEvent event) { return false; }
    public boolean onKeyUp(int keyCode, KeyEvent event) { return false; }
    public boolean onKeyLongPress(int keyCode, KeyEvent event) { return false; }
}
