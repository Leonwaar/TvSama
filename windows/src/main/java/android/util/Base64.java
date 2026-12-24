package android.util;

import java.nio.charset.StandardCharsets;

/** android.util.Base64 sur java.util.Base64, avec les mêmes options et la même tolérance au décodage. */
public final class Base64 {
    public static final int DEFAULT = 0, NO_PADDING = 1, NO_WRAP = 2, CRLF = 4, URL_SAFE = 8, NO_CLOSE = 16;
    private Base64() {}

    public static byte[] decode(String str, int flags) { return decode(str.getBytes(StandardCharsets.US_ASCII), flags); }
    public static byte[] decode(byte[] input, int flags) { return decode(input, 0, input.length, flags); }
    public static byte[] decode(byte[] input, int offset, int len, int flags) {
        // Android ignore les blancs et accepte les deux alphabets avec ou sans remplissage.
        StringBuilder sb = new StringBuilder(len);
        for (int i = offset; i < offset + len; i++) {
            char c = (char) (input[i] & 0xff);
            if (c == '-') c = '+'; else if (c == '_') c = '/';
            if (c == '=') break;
            if (Character.isWhitespace(c)) continue;
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '+' || c == '/') sb.append(c);
            else throw new IllegalArgumentException("bad base-64");
        }
        if (sb.length() % 4 == 1) throw new IllegalArgumentException("bad base-64");
        while (sb.length() % 4 != 0) sb.append('=');
        return java.util.Base64.getDecoder().decode(sb.toString());
    }

    public static String encodeToString(byte[] input, int flags) { return new String(encode(input, flags), StandardCharsets.US_ASCII); }
    public static String encodeToString(byte[] input, int offset, int len, int flags) {
        byte[] slice = new byte[len]; System.arraycopy(input, offset, slice, 0, len); return encodeToString(slice, flags);
    }
    public static byte[] encode(byte[] input, int offset, int len, int flags) {
        byte[] slice = new byte[len]; System.arraycopy(input, offset, slice, 0, len); return encode(slice, flags);
    }
    public static byte[] encode(byte[] input, int flags) {
        java.util.Base64.Encoder enc = (flags & URL_SAFE) != 0 ? java.util.Base64.getUrlEncoder() : java.util.Base64.getEncoder();
        if ((flags & NO_PADDING) != 0) enc = enc.withoutPadding();
        String out = enc.encodeToString(input);
        if ((flags & NO_WRAP) == 0) {
            StringBuilder sb = new StringBuilder();
            String nl = (flags & CRLF) != 0 ? "\r\n" : "\n";
            for (int i = 0; i < out.length(); i += 76) sb.append(out, i, Math.min(out.length(), i + 76)).append(nl);
            out = sb.toString();
        }
        return out.getBytes(StandardCharsets.US_ASCII);
    }
}
