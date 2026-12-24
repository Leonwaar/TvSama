package android.text;

import java.util.Iterator;

public class TextUtils {
    private TextUtils() {}
    public static boolean isEmpty(CharSequence s) { return s == null || s.length() == 0; }
    public static boolean equals(CharSequence a, CharSequence b) { if (a == b) return true; if (a == null || b == null) return false; return a.toString().contentEquals(b); }
    public static String join(CharSequence delimiter, Object[] tokens) { StringBuilder sb = new StringBuilder(); for (int i = 0; i < tokens.length; i++) { if (i > 0) sb.append(delimiter); sb.append(tokens[i]); } return sb.toString(); }
    public static String join(CharSequence delimiter, Iterable<?> tokens) { StringBuilder sb = new StringBuilder(); Iterator<?> it = tokens.iterator(); boolean first = true; while (it.hasNext()) { if (!first) sb.append(delimiter); sb.append(it.next()); first = false; } return sb.toString(); }
    public static String[] split(String text, String expression) { return text.isEmpty() ? new String[0] : text.split(expression, -1); }
    public static boolean isDigitsOnly(CharSequence str) { for (int i = 0; i < str.length(); i++) if (!Character.isDigit(str.charAt(i))) return false; return true; }
    public static boolean isGraphic(CharSequence str) { for (int i = 0; i < str.length(); i++) if (!Character.isWhitespace(str.charAt(i))) return true; return false; }
    public static String htmlEncode(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '&': sb.append("&amp;"); break;
                case '\'': sb.append("&#39;"); break;
                case '"': sb.append("&quot;"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }
    public static CharSequence concat(CharSequence... text) { StringBuilder sb = new StringBuilder(); for (CharSequence t : text) sb.append(t); return sb.toString(); }
    public static int getTrimmedLength(CharSequence s) { return s.toString().trim().length(); }
}
