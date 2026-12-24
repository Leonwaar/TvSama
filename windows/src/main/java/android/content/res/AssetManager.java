package android.content.res;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;

/** Les assets Android sont copiés dans les ressources Java sous /android-assets. */
public final class AssetManager {
    public static final int ACCESS_STREAMING = 2, ACCESS_BUFFER = 3, ACCESS_RANDOM = 1, ACCESS_UNKNOWN = 0;
    public InputStream open(String fileName) throws IOException {
        InputStream in = AssetManager.class.getResourceAsStream("/android-assets/" + fileName);
        if (in == null) throw new FileNotFoundException(fileName);
        return in;
    }
    public InputStream open(String fileName, int accessMode) throws IOException { return open(fileName); }
    public String[] list(String path) throws IOException {
        String index = "/android-assets/" + (path.isEmpty() ? "" : path + "/") + ".index";
        try (InputStream in = AssetManager.class.getResourceAsStream(index)) {
            if (in == null) return new String[0];
            return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).lines().filter(s -> !s.isEmpty()).toArray(String[]::new);
        }
    }
    public void close() {}
}
