package android.widget;

import android.content.Context;
import android.view.ViewGroup;

public class RelativeLayout extends ViewGroup {
    public static final int TRUE = -1, ALIGN_PARENT_TOP = 10, ALIGN_PARENT_BOTTOM = 12, ALIGN_PARENT_LEFT = 9, ALIGN_PARENT_RIGHT = 11,
        ALIGN_PARENT_START = 20, ALIGN_PARENT_END = 21, CENTER_IN_PARENT = 13, CENTER_HORIZONTAL = 14, CENTER_VERTICAL = 15,
        BELOW = 3, ABOVE = 2, LEFT_OF = 0, RIGHT_OF = 1;
    public RelativeLayout(Context context) { super(context); }
    public RelativeLayout(Context context, android.util.AttributeSet attrs) { super(context); }
    public static class LayoutParams extends ViewGroup.MarginLayoutParams {
        private final int[] rules = new int[22];
        public LayoutParams(int width, int height) { super(width, height); }
        public LayoutParams(ViewGroup.LayoutParams source) { super(source); }
        public void addRule(int verb) { rules[verb] = TRUE; }
        public void addRule(int verb, int subject) { rules[verb] = subject; }
        public void removeRule(int verb) { rules[verb] = 0; }
        public int[] getRules() { return rules; }
    }
}
