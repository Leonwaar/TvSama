package android.content;

import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

import java.io.*;

/** Résolution des URI file: (les seules que produit le bureau, y compris le sélecteur de fichiers). */
public class ContentResolver {
    public static final String SCHEME_FILE = "file", SCHEME_CONTENT = "content", SCHEME_ANDROID_RESOURCE = "android.resource";

    public static File fileOf(Uri uri) {
        if (uri == null) return null;
        String scheme = uri.getScheme();
        if (scheme == null) return new File(uri.toString());
        if ("file".equalsIgnoreCase(scheme)) {
            String path = uri.getPath();
            if (path != null && path.matches("^/[A-Za-z]:.*")) path = path.substring(1);
            return new File(path);
        }
        if (scheme.length() == 1) return new File(uri.toString()); // C:\…
        return null;
    }
    public InputStream openInputStream(Uri uri) throws FileNotFoundException {
        File f = fileOf(uri);
        if (f == null) throw new FileNotFoundException("URI non prise en charge : " + uri);
        return new FileInputStream(f);
    }
    public OutputStream openOutputStream(Uri uri) throws FileNotFoundException { return openOutputStream(uri, "w"); }
    public OutputStream openOutputStream(Uri uri, String mode) throws FileNotFoundException {
        File f = fileOf(uri);
        if (f == null) throw new FileNotFoundException("URI non prise en charge : " + uri);
        File parent = f.getParentFile();
        if (parent != null) parent.mkdirs();
        return new FileOutputStream(f, mode != null && mode.contains("a"));
    }
    public android.os.ParcelFileDescriptor openFileDescriptor(Uri uri, String mode) throws FileNotFoundException {
        File f = fileOf(uri);
        if (f == null) throw new FileNotFoundException("URI non prise en charge : " + uri);
        return new android.os.ParcelFileDescriptor(f);
    }
    public String getType(Uri uri) {
        File f = fileOf(uri);
        if (f == null) return null;
        try { return java.nio.file.Files.probeContentType(f.toPath()); } catch (IOException e) { return null; }
    }
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        File f = fileOf(uri);
        if (f == null) return null;
        MatrixCursor c = new MatrixCursor(new String[] { "_display_name", "_size" });
        c.addRow(new Object[] { f.getName(), f.length() });
        return c;
    }
    public int delete(Uri uri, String where, String[] args) { File f = fileOf(uri); return f != null && f.delete() ? 1 : 0; }
    public void takePersistableUriPermission(Uri uri, int flags) {}
    public void releasePersistableUriPermission(Uri uri, int flags) {}
    public void notifyChange(Uri uri, Object observer) {}
}
