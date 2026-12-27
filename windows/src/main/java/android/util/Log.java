package android.util;

/** android.util.Log : écrit sur la sortie d'erreur et dans le journal de l'application. */
public final class Log {
    public static final int VERBOSE = 2, DEBUG = 3, INFO = 4, WARN = 5, ERROR = 6, ASSERT = 7;
    private Log() {}
    public interface Sink { void write(int priority, String tag, String message); }
    public static volatile Sink sink;
    private static final boolean QUIET = !Boolean.getBoolean("tvsama.verbose");

    public static int println(int priority, String tag, String msg) {
        String text = msg == null ? "null" : msg;
        Sink s = sink;
        if (s != null) s.write(priority, tag, text);
        if (!QUIET || priority >= WARN) System.err.println("[" + "VDIWEA".charAt(Math.max(0, Math.min(5, priority - 2))) + "/" + tag + "] " + text);
        return text.length();
    }
    private static String withThrowable(String msg, Throwable tr) { return tr == null ? msg : msg + "\n" + getStackTraceString(tr); }
    public static int v(String tag, String msg) { return println(VERBOSE, tag, msg); }
    public static int v(String tag, String msg, Throwable tr) { return println(VERBOSE, tag, withThrowable(msg, tr)); }
    public static int d(String tag, String msg) { return println(DEBUG, tag, msg); }
    public static int d(String tag, String msg, Throwable tr) { return println(DEBUG, tag, withThrowable(msg, tr)); }
    public static int i(String tag, String msg) { return println(INFO, tag, msg); }
    public static int i(String tag, String msg, Throwable tr) { return println(INFO, tag, withThrowable(msg, tr)); }
    public static int w(String tag, String msg) { return println(WARN, tag, msg); }
    public static int w(String tag, String msg, Throwable tr) { return println(WARN, tag, withThrowable(msg, tr)); }
    public static int w(String tag, Throwable tr) { return println(WARN, tag, getStackTraceString(tr)); }
    public static int e(String tag, String msg) { return println(ERROR, tag, msg); }
    public static int e(String tag, String msg, Throwable tr) { return println(ERROR, tag, withThrowable(msg, tr)); }
    public static int wtf(String tag, String msg) { return println(ASSERT, tag, msg); }
    public static int wtf(String tag, String msg, Throwable tr) { return println(ASSERT, tag, withThrowable(msg, tr)); }
    public static boolean isLoggable(String tag, int level) { return level >= (QUIET ? WARN : VERBOSE); }
    /** Frames kept per exception (and per « Caused by ») in the journal: the place it failed, not the whole call chain. */
    private static final int FRAMES = 6;
    public static String getStackTraceString(Throwable tr) {
        if (tr == null) return "";
        java.io.StringWriter sw = new java.io.StringWriter();
        tr.printStackTrace(new java.io.PrintWriter(sw));
        return shorten(sw.toString());
    }
    /** A network error repeated by every provider wrote 60 lines each time; a few frames are enough to read it. */
    public static String shorten(String trace) {
        StringBuilder out = new StringBuilder();
        int frames = 0, skipped = 0;
        for (String line : trace.split("\n")) {
            String trimmed = line.trim();
            boolean frame = trimmed.startsWith("at ") || trimmed.startsWith("... ");
            if (frame && frames >= FRAMES) { if (trimmed.startsWith("at ")) skipped++; continue; }
            if (!frame) {
                if (skipped > 0) out.append("\t… ").append(skipped).append(" autres\n");
                frames = 0; skipped = 0;
            } else frames++;
            out.append(line).append('\n');
        }
        if (skipped > 0) out.append("\t… ").append(skipped).append(" autres\n");
        return out.toString();
    }
}
