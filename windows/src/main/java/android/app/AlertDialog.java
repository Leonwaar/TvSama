package android.app;

import android.content.Context;
import android.content.DialogInterface;

/** Boîte de dialogue simple : rendue dans la fenêtre TvSama (DesktopRuntime.alert). */
public class AlertDialog implements DialogInterface {
    final Builder builder;
    private boolean showing;
    AlertDialog(Builder builder) { this.builder = builder; }
    public void show() { showing = true; android.desktop.DesktopRuntime.alert(this, builder.title, builder.message, builder.positive, builder.negative, builder.neutral); }
    @Override public void dismiss() { if (showing) { showing = false; android.desktop.DesktopRuntime.dismissAlert(this); if (builder.onDismiss != null) builder.onDismiss.onDismiss(this); } }
    @Override public void cancel() { if (builder.onCancel != null) builder.onCancel.onCancel(this); dismiss(); }
    public boolean isShowing() { return showing; }
    /** Vue personnalisée (setView), affichée en plein écran par la fenêtre du bureau. */
    public android.view.View desktopView() { return builder.view; }
    public boolean desktopCancel() { cancel(); return true; }
    public void setCancelable(boolean v) {}
    public void setCanceledOnTouchOutside(boolean v) {}
    public android.view.Window getWindow() { return null; }
    public void setOnDismissListener(OnDismissListener l) { builder.onDismiss = l; }
    public void setOnShowListener(Object l) {}
    public android.widget.Button getButton(int which) { return null; }
    public void desktopClick(int which) {
        Builder.Action a = which == BUTTON_POSITIVE ? builder.positive : which == BUTTON_NEGATIVE ? builder.negative : builder.neutral;
        if (a != null && a.listener != null) a.listener.onClick(this, which);
        dismiss();
    }

    public static class Builder {
        public static final class Action {
            public final CharSequence text; public final OnClickListener listener;
            Action(CharSequence text, OnClickListener listener) { this.text = text; this.listener = listener; }
        }
        private final Context context;
        CharSequence title, message;
        Action positive, negative, neutral;
        OnDismissListener onDismiss;
        OnCancelListener onCancel;
        public Builder(Context context) { this.context = context; }
        public Builder(Context context, int theme) { this.context = context; }
        public Builder setTitle(CharSequence t) { title = t; return this; }
        public Builder setTitle(int id) { title = context.getString(id); return this; }
        public Builder setMessage(CharSequence m) { message = m; return this; }
        public Builder setMessage(int id) { message = context.getString(id); return this; }
        public Builder setPositiveButton(CharSequence text, OnClickListener l) { positive = new Action(text, l); return this; }
        public Builder setPositiveButton(int id, OnClickListener l) { return setPositiveButton(context.getString(id), l); }
        public Builder setNegativeButton(CharSequence text, OnClickListener l) { negative = new Action(text, l); return this; }
        public Builder setNegativeButton(int id, OnClickListener l) { return setNegativeButton(context.getString(id), l); }
        public Builder setNeutralButton(CharSequence text, OnClickListener l) { neutral = new Action(text, l); return this; }
        public Builder setNeutralButton(int id, OnClickListener l) { return setNeutralButton(context.getString(id), l); }
        public Builder setCancelable(boolean v) { return this; }
        public android.view.View view;
        public Builder setView(android.view.View v) { view = v; return this; }
        public Builder setView(int layoutId) { return this; }
        public Builder setOnDismissListener(OnDismissListener l) { onDismiss = l; return this; }
        public Builder setOnCancelListener(OnCancelListener l) { onCancel = l; return this; }
        public Builder setOnKeyListener(OnKeyListener l) { return this; }
        public Builder setItems(CharSequence[] items, OnClickListener l) { return this; }
        public AlertDialog create() { return new AlertDialog(this); }
        public AlertDialog show() { AlertDialog d = create(); d.show(); return d; }
    }
}
