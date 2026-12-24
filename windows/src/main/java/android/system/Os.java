package android.system;

public final class Os {
    private Os() {}
    public static String getenv(String name) { return System.getenv(name); }
    public static void setenv(String name, String value, boolean overwrite) {}
    public static long sysconf(int name) { return name == OsConstants._SC_NPROCESSORS_CONF || name == OsConstants._SC_NPROCESSORS_ONLN ? Runtime.getRuntime().availableProcessors() : 0; }
    /**
     * st_blocks est l'espace réellement occupé, comme sur Android : un fichier de torrent est creux
     * (sa taille apparente est celle du film entier) tant qu'il n'est pas téléchargé.
     */
    public static StructStat stat(String path) throws ErrnoException {
        java.io.File f = new java.io.File(path);
        if (!f.exists()) throw new ErrnoException("stat", 2);
        long allocated = Allocated.of(f);
        long blocks = allocated >= 0 ? (allocated + 511) / 512 : (f.length() + 511) / 512;
        return new StructStat(f.length(), blocks, f.lastModified() / 1000);
    }

    /** Espace disque occupé par un fichier, ou -1 s'il ne peut être lu. */
    static final class Allocated {
        interface Kernel32 extends com.sun.jna.Library {
            int GetCompressedFileSizeW(com.sun.jna.WString name, com.sun.jna.ptr.IntByReference high);
            com.sun.jna.Pointer CreateFileW(com.sun.jna.WString name, int access, int share, com.sun.jna.Pointer security,
                int disposition, int flags, com.sun.jna.Pointer template);
            boolean GetFileInformationByHandleEx(com.sun.jna.Pointer handle, int infoClass, com.sun.jna.Pointer buffer, int size);
            boolean CloseHandle(com.sun.jna.Pointer handle);
        }
        interface LibC extends com.sun.jna.Library {
            int stat(String path, com.sun.jna.Pointer buffer);
        }
        private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase().contains("win");
        private static final boolean LINUX_X64 = System.getProperty("os.name", "").toLowerCase().contains("linux")
            && System.getProperty("os.arch", "").matches("amd64|x86_64");
        private static volatile Object library;
        private static volatile boolean unavailable;

        private static Object library() {
            if (library == null && !unavailable) {
                try {
                    library = WINDOWS ? com.sun.jna.Native.load("kernel32", Kernel32.class)
                        : LINUX_X64 ? com.sun.jna.Native.load("c", LibC.class) : null;
                } catch (Throwable e) { unavailable = true; }
                if (library == null) unavailable = true;
            }
            return library;
        }

        static long of(java.io.File file) {
            Object lib = library();
            try {
                if (lib instanceof Kernel32) {
                    // Deux mesures qui majorent chacune l'espace occupé : la taille compressée (exacte
                    // pour un fichier creux sous Windows) et l'espace alloué (exact sous Wine).
                    Kernel32 k = (Kernel32) lib;
                    com.sun.jna.WString name = new com.sun.jna.WString(file.getAbsolutePath());
                    long best = -1;
                    com.sun.jna.ptr.IntByReference high = new com.sun.jna.ptr.IntByReference();
                    int low = k.GetCompressedFileSizeW(name, high);
                    if (low != -1 || com.sun.jna.Native.getLastError() == 0) best = ((long) high.getValue() << 32) | (low & 0xFFFFFFFFL);
                    // FILE_READ_ATTRIBUTES, partage total, OPEN_EXISTING, FILE_FLAG_BACKUP_SEMANTICS.
                    com.sun.jna.Pointer handle = k.CreateFileW(name, 0x80, 7, null, 3, 0x02000000, null);
                    if (handle != null && com.sun.jna.Pointer.nativeValue(handle) != -1L) {
                        try {
                            com.sun.jna.Memory info = new com.sun.jna.Memory(24); // FILE_STANDARD_INFO
                            if (k.GetFileInformationByHandleEx(handle, 1, info, 24)) {
                                long allocation = info.getLong(0);
                                if (allocation >= 0 && (best < 0 || allocation < best)) best = allocation;
                            }
                        } finally { k.CloseHandle(handle); }
                    }
                    return best;
                }
                if (lib instanceof LibC) {
                    // struct stat de glibc x86_64 : st_blocks (unités de 512 octets) à l'octet 64.
                    com.sun.jna.Memory buffer = new com.sun.jna.Memory(256);
                    if (((LibC) lib).stat(file.getAbsolutePath(), buffer) != 0) return -1;
                    return buffer.getLong(64) * 512L;
                }
            } catch (Throwable ignored) { }
            return -1;
        }
    }
    public static int getpid() { return android.os.Process.myPid(); }
    public static int gettid() { return android.os.Process.myTid(); }
}
