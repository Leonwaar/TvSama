package android.app;

import android.util.Rational;

public final class PictureInPictureParams {
    public final Rational aspectRatio;
    public final boolean autoEnter;
    private PictureInPictureParams(Rational aspectRatio, boolean autoEnter) { this.aspectRatio = aspectRatio; this.autoEnter = autoEnter; }
    public boolean isAutoEnterEnabled() { return autoEnter; }
    public static class Builder {
        private Rational aspectRatio = new Rational(16, 9);
        private boolean autoEnter;
        public Builder setAspectRatio(Rational r) { aspectRatio = r; return this; }
        public Builder setAutoEnterEnabled(boolean v) { autoEnter = v; return this; }
        public Builder setSeamlessResizeEnabled(boolean v) { return this; }
        public Builder setSourceRectHint(android.graphics.Rect r) { return this; }
        public Builder setActions(java.util.List<?> actions) { return this; }
        public Builder setTitle(CharSequence title) { return this; }
        public PictureInPictureParams build() { return new PictureInPictureParams(aspectRatio, autoEnter); }
    }
}
