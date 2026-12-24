package android.view;

public class ViewPropertyAnimator {
    private final View view;
    ViewPropertyAnimator(View view) { this.view = view; }
    public ViewPropertyAnimator alpha(float v) { view.setAlpha(v); return this; }
    public ViewPropertyAnimator translationX(float v) { view.setTranslationX(v); return this; }
    public ViewPropertyAnimator translationY(float v) { view.setTranslationY(v); return this; }
    public ViewPropertyAnimator scaleX(float v) { view.setScaleX(v); return this; }
    public ViewPropertyAnimator scaleY(float v) { view.setScaleY(v); return this; }
    public ViewPropertyAnimator setDuration(long d) { return this; }
    public ViewPropertyAnimator setStartDelay(long d) { return this; }
    public ViewPropertyAnimator setInterpolator(Object i) { return this; }
    public ViewPropertyAnimator withEndAction(Runnable r) { view.post(r); return this; }
    public ViewPropertyAnimator withStartAction(Runnable r) { view.post(r); return this; }
    public void start() {}
    public void cancel() {}
}
