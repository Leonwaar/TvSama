package android.os;

import java.io.*;

public class ParcelFileDescriptor implements Closeable {
    private final File file;
    public ParcelFileDescriptor(File file) { this.file = file; }
    public long getStatSize() { return file.length(); }
    public FileDescriptor getFileDescriptor() { try { return new FileInputStream(file).getFD(); } catch (IOException e) { return new FileDescriptor(); } }
    public int getFd() { return -1; }
    @Override public void close() {}
}
