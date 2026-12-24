package android.content;

import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;

/** Presse-papiers Windows (AWT). */
public class ClipboardManager {
    public void setPrimaryClip(ClipData clip) {
        CharSequence text = clip.getItemCount() > 0 ? clip.getItemAt(0).getText() : "";
        try { Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text == null ? "" : text.toString()), null); }
        catch (Exception ignored) { }
    }
    public ClipData getPrimaryClip() {
        try {
            Object data = Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
            return data == null ? null : ClipData.newPlainText("", data.toString());
        } catch (Exception e) { return null; }
    }
    public boolean hasPrimaryClip() { return getPrimaryClip() != null; }
    public void clearPrimaryClip() { setPrimaryClip(ClipData.newPlainText("", "")); }
    public void setText(CharSequence text) { setPrimaryClip(ClipData.newPlainText("", text)); }
    public CharSequence getText() { ClipData c = getPrimaryClip(); return c == null ? null : c.getItemAt(0).getText(); }
}
