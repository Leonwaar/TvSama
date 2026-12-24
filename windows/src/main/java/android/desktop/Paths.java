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
            File portable = override == null || override.isEmpty() ? portableData() : null;
            if (override != null && !override.isEmpty()) dir = new File(override);
            else if (portable != null) dir = portable;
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
    /** Marque de la version portable, à côté de TvSama.exe. */
    public static final String PORTABLE_MARK = "portable.txt";

    /** Version portable (zip) : le dossier de TvSama.exe quand il contient portable.txt ; sinon null. */
    public static File portableDir() {
        if (!isWindows()) return null;
        String app = System.getProperty("jpackage.app-path");
        if (app == null || app.isEmpty()) return null;
        File dir = new File(app).getAbsoluteFile().getParentFile();
        return dir != null && new File(dir, PORTABLE_MARK).isFile() ? dir : null;
    }

    /**
     * Données de la version portable : data/ à côté de TvSama.exe, si ce dossier accepte l'écriture
     * (sinon %APPDATA%\TvSama). Au premier lancement, la bibliothèque, les réglages et l'historique
     * d'une copie installée sont repris (copiés, pas déplacés).
     */
    private static File portableData() {
        File app = portableDir();
        if (app == null) return null;
        File data = new File(app, "data");
        if (!data.isDirectory() && !data.mkdirs()) return null;
        try {
            java.nio.file.Files.delete(java.nio.file.Files.createTempFile(data.toPath(), "essai", ".tmp"));
        } catch (Exception e) {
            return null;
        }
        String appData = System.getenv("APPDATA");
        if (appData != null && !new File(data, "shared_prefs").exists()) importFrom(new File(appData, "TvSama"), data);
        return data;
    }

    /** Ce qui fait la mémoire de l'application : pas les caches, journaux ni bibliothèques extraites. */
    static final String[] KEPT = {"shared_prefs", "databases", "files", "cookies.json"};

    static void importFrom(File from, File to) {
        if (!from.isDirectory()) return;
        for (String name : KEPT) {
            java.nio.file.Path source = new File(from, name).toPath();
            if (!java.nio.file.Files.exists(source)) continue;
            try (java.util.stream.Stream<java.nio.file.Path> walk = java.nio.file.Files.walk(source)) {
                for (java.nio.file.Path p : (Iterable<java.nio.file.Path>) walk::iterator) {
                    java.nio.file.Path target = to.toPath().resolve(from.toPath().relativize(p).toString());
                    if (java.nio.file.Files.isDirectory(p)) java.nio.file.Files.createDirectories(target);
                    else java.nio.file.Files.copy(p, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (Exception ignored) {
                // Une donnée illisible n'empêche pas le lancement : l'application repart de zéro pour elle.
            }
        }
    }

    public static File dir(String name) { File f = new File(root(), name); f.mkdirs(); return f; }
    public static boolean isWindows() { return System.getProperty("os.name", "").toLowerCase().contains("win"); }
}
