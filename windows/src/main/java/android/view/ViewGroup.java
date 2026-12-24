package android.view;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

public class ViewGroup extends View implements ViewParent {
    private final List<View> children = new ArrayList<>();
    public static final int FOCUS_BEFORE_DESCENDANTS = 0x20000, FOCUS_AFTER_DESCENDANTS = 0x40000, FOCUS_BLOCK_DESCENDANTS = 0x60000;
    public ViewGroup(Context context) { super(context); }
    public ViewGroup(Context context, android.util.AttributeSet attrs) { super(context); }
    public void addView(View child) { addView(child, -1, child.getLayoutParams()); }
    public void addView(View child, int index) { addView(child, index, child.getLayoutParams()); }
    public void addView(View child, LayoutParams params) { addView(child, -1, params); }
    public void addView(View child, int width, int height) { addView(child, -1, new LayoutParams(width, height)); }
    public void addView(View child, int index, LayoutParams params) {
        if (child.parent instanceof ViewGroup) ((ViewGroup) child.parent).removeView(child);
        child.parent = this;
        if (params != null) child.setLayoutParams(params);
        if (index < 0 || index > children.size()) children.add(child); else children.add(index, child);
        if (isAttachedToWindow()) child.setAttachedToWindow(true);
    }
    public void removeView(View child) { if (children.remove(child)) { child.parent = null; if (child.isAttachedToWindow()) child.setAttachedToWindow(false); } }
    public void removeViewAt(int index) { removeView(children.get(index)); }
    public void removeAllViews() { for (View v : new ArrayList<>(children)) removeView(v); }
    public int getChildCount() { return children.size(); }
    public View getChildAt(int index) { return index >= 0 && index < children.size() ? children.get(index) : null; }
    public int indexOfChild(View child) { return children.indexOf(child); }
    public void setDescendantFocusability(int focusability) {}
    public void setClipChildren(boolean clip) {}
    public void setClipToPadding(boolean clip) {}
    @Override public void setAttachedToWindow(boolean attached) { super.setAttachedToWindow(attached); for (View c : children) c.setAttachedToWindow(attached); }
    @Override @SuppressWarnings("unchecked") public <T extends View> T findViewById(int id) {
        if (getId() == id) return (T) this;
        for (View c : children) { View f = c.findViewById(id); if (f != null) return (T) f; }
        return null;
    }
    public boolean onInterceptTouchEvent(MotionEvent ev) { return false; }

    public static class LayoutParams {
        public static final int MATCH_PARENT = -1, FILL_PARENT = -1, WRAP_CONTENT = -2;
        public int width, height;
        public LayoutParams(int width, int height) { this.width = width; this.height = height; }
        public LayoutParams(LayoutParams source) { this(source.width, source.height); }
    }
    public static class MarginLayoutParams extends LayoutParams {
        public int leftMargin, topMargin, rightMargin, bottomMargin;
        public MarginLayoutParams(int width, int height) { super(width, height); }
        public MarginLayoutParams(LayoutParams source) { super(source); }
        public void setMargins(int left, int top, int right, int bottom) { leftMargin = left; topMargin = top; rightMargin = right; bottomMargin = bottom; }
        public void setMarginStart(int start) { leftMargin = start; }
        public void setMarginEnd(int end) { rightMargin = end; }
    }
}
