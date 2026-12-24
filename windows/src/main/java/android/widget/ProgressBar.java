package android.widget;

import android.content.Context;
import android.view.View;

public class ProgressBar extends View {
    private int progress, max = 100;
    private boolean indeterminate = true;
    public ProgressBar(Context context) { super(context); }
    public ProgressBar(Context context, android.util.AttributeSet attrs) { super(context); }
    public ProgressBar(Context context, android.util.AttributeSet attrs, int style) { super(context); }
    public void setProgress(int p) { progress = p; }
    public int getProgress() { return progress; }
    public void setMax(int m) { max = m; }
    public int getMax() { return max; }
    public void setIndeterminate(boolean v) { indeterminate = v; }
    public boolean isIndeterminate() { return indeterminate; }
}
