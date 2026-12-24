package android.net;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * android.net.Uri, fidèle à l'implémentation Android (StringUri) : mêmes découpages, même
 * encodage, mêmes exceptions sur les URI opaques (magnet:, mailto:).
 */
public abstract class Uri implements Comparable<Uri> {
    public static final Uri EMPTY = new StringUri("");
    private static final String DEFAULT_ALLOWED = "_-!.~'()*";

    public abstract boolean isHierarchical();
    public boolean isOpaque() { return !isHierarchical(); }
    public abstract boolean isRelative();
    public boolean isAbsolute() { return !isRelative(); }
    public abstract String getScheme();
    public abstract String getSchemeSpecificPart();
    public abstract String getEncodedSchemeSpecificPart();
    public abstract String getAuthority();
    public abstract String getEncodedAuthority();
    public abstract String getUserInfo();
    public abstract String getEncodedUserInfo();
    public abstract String getHost();
    public abstract int getPort();
    public abstract String getPath();
    public abstract String getEncodedPath();
    public abstract String getQuery();
    public abstract String getEncodedQuery();
    public abstract String getFragment();
    public abstract String getEncodedFragment();
    public abstract List<String> getPathSegments();
    public abstract String getLastPathSegment();
    public abstract String toString();
    public abstract Builder buildUpon();

    @Override public boolean equals(Object o) { return o instanceof Uri && toString().equals(o.toString()); }
    @Override public int hashCode() { return toString().hashCode(); }
    @Override public int compareTo(Uri other) { return toString().compareTo(other.toString()); }

    public Uri normalizeScheme() {
        String scheme = getScheme();
        if (scheme == null) return this;
        String lower = scheme.toLowerCase(Locale.ROOT);
        if (scheme.equals(lower)) return this;
        return buildUpon().scheme(lower).build();
    }

    public Set<String> getQueryParameterNames() {
        if (isOpaque()) throw new UnsupportedOperationException("This isn't a hierarchical URI.");
        String query = getEncodedQuery();
        if (query == null) return Collections.emptySet();
        Set<String> names = new LinkedHashSet<>();
        int start = 0;
        do {
            int next = query.indexOf('&', start);
            int end = next == -1 ? query.length() : next;
            int sep = query.indexOf('=', start);
            if (sep > end || sep == -1) sep = end;
            names.add(decode(query.substring(start, sep)));
            start = end + 1;
        } while (start < query.length());
        return Collections.unmodifiableSet(names);
    }

    public List<String> getQueryParameters(String key) {
        if (isOpaque()) throw new UnsupportedOperationException("This isn't a hierarchical URI.");
        if (key == null) throw new NullPointerException("key");
        String query = getEncodedQuery();
        if (query == null) return Collections.emptyList();
        String encodedKey = encode(key, null);
        List<String> values = new ArrayList<>();
        int start = 0;
        do {
            int next = query.indexOf('&', start);
            int end = next != -1 ? next : query.length();
            int sep = query.indexOf('=', start);
            if (sep > end || sep == -1) sep = end;
            if (sep - start == encodedKey.length() && query.regionMatches(start, encodedKey, 0, encodedKey.length())) {
                values.add(sep == end ? "" : decodeQueryValue(query.substring(sep + 1, end)));
            }
            start = end + 1;
        } while (start < query.length());
        return Collections.unmodifiableList(values);
    }

    public String getQueryParameter(String key) {
        if (isOpaque()) throw new UnsupportedOperationException("This isn't a hierarchical URI.");
        if (key == null) throw new NullPointerException("key");
        String query = getEncodedQuery();
        if (query == null) return null;
        String encodedKey = encode(key, null);
        int length = query.length();
        int start = 0;
        while (true) {
            int nextAmpersand = query.indexOf('&', start);
            int end = nextAmpersand != -1 ? nextAmpersand : length;
            int separator = query.indexOf('=', start);
            if (separator > end || separator == -1) separator = end;
            if (separator - start == encodedKey.length() && query.regionMatches(start, encodedKey, 0, encodedKey.length())) {
                return separator == end ? "" : decodeQueryValue(query.substring(separator + 1, end));
            }
            if (nextAmpersand != -1) start = nextAmpersand + 1; else break;
        }
        return null;
    }

    public boolean getBooleanQueryParameter(String key, boolean defaultValue) {
        String flag = getQueryParameter(key);
        if (flag == null) return defaultValue;
        flag = flag.toLowerCase(Locale.ROOT);
        return !"false".equals(flag) && !"0".equals(flag);
    }

    private static String decodeQueryValue(String value) { return decode(value.replace('+', ' ')); }

    public static Uri parse(String uriString) { return new StringUri(Objects.requireNonNull(uriString, "uriString")); }
    public static Uri fromFile(File file) {
        if (file == null) throw new NullPointerException("file");
        String path = file.getAbsolutePath().replace('\\', '/');
        if (!path.startsWith("/")) path = "/" + path;
        return new Builder().scheme("file").authority("").path(path).build();
    }
    public static Uri fromParts(String scheme, String ssp, String fragment) {
        StringBuilder sb = new StringBuilder();
        sb.append(scheme).append(':').append(encode(ssp, "/:@?=&;+$,"));
        if (fragment != null) sb.append('#').append(encode(fragment));
        return parse(sb.toString());
    }
    public static Uri withAppendedPath(Uri baseUri, String pathSegment) { return baseUri.buildUpon().appendEncodedPath(pathSegment).build(); }

    public static String encode(String s) { return encode(s, null); }
    public static String encode(String s, String allow) {
        if (s == null) return null;
        StringBuilder out = null;
        int oldLength = s.length();
        int current = 0;
        while (current < oldLength) {
            int nextToEncode = current;
            while (nextToEncode < oldLength && isAllowed(s.charAt(nextToEncode), allow)) nextToEncode++;
            if (nextToEncode == oldLength) {
                if (current == 0) return s;
                out.append(s, current, oldLength);
                return out.toString();
            }
            if (out == null) out = new StringBuilder();
            if (nextToEncode > current) out.append(s, current, nextToEncode);
            current = nextToEncode;
            int nextAllowed = current + 1;
            while (nextAllowed < oldLength && !isAllowed(s.charAt(nextAllowed), allow)) nextAllowed++;
            byte[] bytes = s.substring(current, nextAllowed).getBytes(StandardCharsets.UTF_8);
            for (byte b : bytes) {
                out.append('%');
                out.append("0123456789ABCDEF".charAt((b & 0xf0) >> 4));
                out.append("0123456789ABCDEF".charAt(b & 0xf));
            }
            current = nextAllowed;
        }
        return out == null ? s : out.toString();
    }
    private static boolean isAllowed(char c, String allow) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
            || DEFAULT_ALLOWED.indexOf(c) != -1 || (allow != null && allow.indexOf(c) != -1);
    }
    public static String decode(String s) {
        if (s == null) return null;
        if (s.indexOf('%') < 0) return s;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(s.length());
        StringBuilder out = new StringBuilder(s.length());
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '%' && i + 2 < s.length() && hex(s.charAt(i + 1)) >= 0 && hex(s.charAt(i + 2)) >= 0) {
                bytes.write((hex(s.charAt(i + 1)) << 4) | hex(s.charAt(i + 2)));
                i += 3;
                continue;
            }
            flush(bytes, out);
            out.append(c == '%' ? '\uFFFD' : c);
            i++;
        }
        flush(bytes, out);
        return out.toString();
    }
    private static void flush(ByteArrayOutputStream bytes, StringBuilder out) {
        if (bytes.size() > 0) { out.append(new String(bytes.toByteArray(), StandardCharsets.UTF_8)); bytes.reset(); }
    }
    private static int hex(char c) {
        if (c >= '0' && c <= '9') return c - '0';
        if (c >= 'a' && c <= 'f') return c - 'a' + 10;
        if (c >= 'A' && c <= 'F') return c - 'A' + 10;
        return -1;
    }

    private static final class StringUri extends Uri {
        private final String uriString;
        private final int cachedSsi;
        private final int cachedFsi;

        StringUri(String s) {
            uriString = s;
            int ssi = -1;
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c == ':') { ssi = i; break; }
                if (c == '/' || c == '?' || c == '#') break;
            }
            cachedSsi = ssi;
            cachedFsi = s.indexOf('#', Math.max(0, ssi));
        }
        @Override public String getScheme() { return cachedSsi == -1 ? null : uriString.substring(0, cachedSsi); }
        @Override public String getEncodedSchemeSpecificPart() {
            int start = cachedSsi + 1, end = cachedFsi == -1 ? uriString.length() : cachedFsi;
            return uriString.substring(start, end);
        }
        @Override public String getSchemeSpecificPart() { return decode(getEncodedSchemeSpecificPart()); }
        @Override public boolean isHierarchical() {
            if (cachedSsi == -1) return true;
            if (uriString.length() == cachedSsi + 1) return false;
            return uriString.charAt(cachedSsi + 1) == '/';
        }
        @Override public boolean isRelative() { return cachedSsi == -1; }
        @Override public String getEncodedAuthority() {
            int length = uriString.length();
            int start = cachedSsi + 1;
            if (length > start + 1 && uriString.charAt(start) == '/' && uriString.charAt(start + 1) == '/') {
                int i = start + 2;
                while (i < length) { char c = uriString.charAt(i); if (c == '/' || c == '\\' || c == '?' || c == '#') break; i++; }
                return uriString.substring(start + 2, i);
            }
            return null;
        }
        @Override public String getAuthority() { return decode(getEncodedAuthority()); }
        @Override public String getEncodedUserInfo() {
            String a = getEncodedAuthority(); if (a == null) return null;
            int end = a.lastIndexOf('@'); return end == -1 ? null : a.substring(0, end);
        }
        @Override public String getUserInfo() { return decode(getEncodedUserInfo()); }
        @Override public String getHost() {
            String a = getEncodedAuthority(); if (a == null) return null;
            int userInfoSeparator = a.lastIndexOf('@');
            int portSeparator = findPortSeparator(a);
            String encodedHost = portSeparator == -1 ? a.substring(userInfoSeparator + 1) : a.substring(userInfoSeparator + 1, portSeparator);
            return decode(encodedHost);
        }
        @Override public int getPort() {
            String a = getEncodedAuthority(); if (a == null) return -1;
            int portSeparator = findPortSeparator(a);
            if (portSeparator == -1) return -1;
            try { return Integer.parseInt(decode(a.substring(portSeparator + 1))); } catch (NumberFormatException e) { return -1; }
        }
        private static int findPortSeparator(String authority) {
            int ipv6End = authority.lastIndexOf(']');
            int colon = authority.lastIndexOf(':');
            if (colon <= ipv6End) return -1;
            for (int i = colon + 1; i < authority.length(); i++) if (!Character.isDigit(authority.charAt(i))) return -1;
            return colon;
        }
        @Override public String getEncodedPath() {
            if (!isHierarchical()) return null;
            int ssi = cachedSsi, length = uriString.length();
            int pathStart;
            if (length > ssi + 2 && uriString.charAt(ssi + 1) == '/' && uriString.charAt(ssi + 2) == '/') {
                pathStart = ssi + 3;
                while (pathStart < length) { char c = uriString.charAt(pathStart); if (c == '?' || c == '#') return ""; if (c == '/' || c == '\\') break; pathStart++; }
            } else pathStart = ssi + 1;
            int pathEnd = pathStart;
            while (pathEnd < length) { char c = uriString.charAt(pathEnd); if (c == '?' || c == '#') break; pathEnd++; }
            return uriString.substring(pathStart, pathEnd);
        }
        @Override public String getPath() { return decode(getEncodedPath()); }
        @Override public String getEncodedQuery() {
            int qsi = uriString.indexOf('?', Math.max(0, cachedSsi));
            if (qsi == -1) return null;
            if (cachedFsi != -1 && cachedFsi < qsi) return null;
            return cachedFsi == -1 ? uriString.substring(qsi + 1) : uriString.substring(qsi + 1, cachedFsi);
        }
        @Override public String getQuery() { return decode(getEncodedQuery()); }
        @Override public String getEncodedFragment() { return cachedFsi == -1 ? null : uriString.substring(cachedFsi + 1); }
        @Override public String getFragment() { return decode(getEncodedFragment()); }
        @Override public List<String> getPathSegments() {
            String path = getEncodedPath();
            if (path == null) return Collections.emptyList();
            List<String> segments = new ArrayList<>();
            int previous = 0, current;
            while ((current = path.indexOf('/', previous)) > -1) {
                if (previous < current) segments.add(decode(path.substring(previous, current)));
                previous = current + 1;
            }
            if (previous < path.length()) segments.add(decode(path.substring(previous)));
            return Collections.unmodifiableList(segments);
        }
        @Override public String getLastPathSegment() {
            List<String> segments = getPathSegments();
            return segments.isEmpty() ? null : segments.get(segments.size() - 1);
        }
        @Override public String toString() { return uriString; }
        @Override public Builder buildUpon() {
            if (isHierarchical()) {
                return new Builder().scheme(getScheme()).encodedAuthority(getEncodedAuthority())
                    .encodedPath(getEncodedPath()).encodedQuery(getEncodedQuery()).encodedFragment(getEncodedFragment());
            }
            return new Builder().scheme(getScheme()).encodedOpaquePart(getEncodedSchemeSpecificPart()).encodedFragment(getEncodedFragment());
        }
    }

    public static final class Builder {
        private String scheme, opaquePart, authority, path, query, fragment;

        public Builder scheme(String scheme) { this.scheme = scheme; return this; }
        public Builder opaquePart(String opaquePart) { this.opaquePart = encode(opaquePart, "/:@?=&;+$,"); return this; }
        public Builder encodedOpaquePart(String opaquePart) { this.opaquePart = opaquePart; return this; }
        public Builder authority(String authority) { opaquePart = null; this.authority = encode(authority, "@:[]"); return this; }
        public Builder encodedAuthority(String authority) { opaquePart = null; this.authority = authority; return this; }
        public Builder path(String path) { opaquePart = null; this.path = encode(path, "/"); return this; }
        public Builder encodedPath(String path) { opaquePart = null; this.path = path; return this; }
        public Builder appendPath(String newSegment) { return appendEncodedPath(encode(newSegment)); }
        public Builder appendEncodedPath(String newSegment) {
            opaquePart = null;
            if (path == null || path.isEmpty()) path = newSegment.startsWith("/") ? newSegment : "/" + newSegment;
            else if (path.endsWith("/")) path = path + (newSegment.startsWith("/") ? newSegment.substring(1) : newSegment);
            else path = path + (newSegment.startsWith("/") ? newSegment : "/" + newSegment);
            return this;
        }
        public Builder query(String query) { opaquePart = null; this.query = encode(query, "=&"); return this; }
        public Builder encodedQuery(String query) { opaquePart = null; this.query = query; return this; }
        public Builder fragment(String fragment) { this.fragment = encode(fragment); return this; }
        public Builder encodedFragment(String fragment) { this.fragment = fragment; return this; }
        public Builder appendQueryParameter(String key, String value) {
            opaquePart = null;
            String encoded = encode(key, null) + "=" + encode(value, null);
            query = (query == null || query.isEmpty()) ? encoded : query + "&" + encoded;
            return this;
        }
        public Builder clearQuery() { query = null; return this; }
        public Uri build() {
            StringBuilder sb = new StringBuilder();
            if (scheme != null) sb.append(scheme).append(':');
            if (opaquePart != null) {
                sb.append(opaquePart);
            } else {
                if (authority != null) sb.append("//").append(authority);
                if (path != null && !path.isEmpty()) {
                    if (authority != null && !path.startsWith("/")) sb.append('/');
                    sb.append(path);
                }
                if (query != null) sb.append('?').append(query);
            }
            if (fragment != null) sb.append('#').append(fragment);
            return parse(sb.toString());
        }
        @Override public String toString() { return build().toString(); }
    }
}
