package android.os;

import java.io.File;

public class StatFs {
    private final File path;
    public StatFs(String path) { this.path = new File(path); }
    public long getAvailableBytes() { return path.getUsableSpace(); }
    public long getFreeBytes() { return path.getFreeSpace(); }
    public long getTotalBytes() { return path.getTotalSpace(); }
    public long getBlockSizeLong() { return 4096; }
    public long getAvailableBlocksLong() { return getAvailableBytes() / 4096; }
    public long getBlockCountLong() { return getTotalBytes() / 4096; }
}
