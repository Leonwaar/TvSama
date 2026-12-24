package android.widget;

import android.content.Context;
import android.view.ViewGroup;

public class AbsoluteLayout extends ViewGroup {
    public AbsoluteLayout(Context context) { super(context); }
    public static class LayoutParams extends ViewGroup.LayoutParams {
        public int x, y;
        public LayoutParams(int width, int height, int x, int y) { super(width, height); this.x = x; this.y = y; }
    }
}
