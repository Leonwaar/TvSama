package android.desktop;

import java.io.File;

/** Dossiers de TvSama sur le PC : %APPDATA%\TvSama sous Windows, ~/.local/share/TvSama ailleurs. */
public final class Paths {
    private Paths() {}
    private static volatile File root;

    public static File root() {
        File value = root;
        if (value != null) return value;
        synchronized (Paths.class) {
            if (root != null) return root;
            String override = System.getProperty("tvsama.home");
            File dir;
            if (override != null && !override.isEmpty()) dir = new File(override);
            else if (isWindows() && System.getenv("APPDATA") != null) dir = new File(System.getenv("APPDATA"), "TvSama");
            else {
                String xdg = System.getenv("XDG_DATA_HOME");
                dir = new File(xdg != null && !xdg.isEmpty() ? xdg : System.getProperty("user.home") + "/.local/share", "TvSama");
            }
            dir.mkdirs();
            root = dir;
            return dir;
        }
    }
    public static File dir(String name) { File f = new File(root(), name); f.mkdirs(); return f; }
    public static boolean isWindows() { return System.getProperty("os.name", "").toLowerCase().contains("win"); }
}
