package android.os;

/** Valeurs d'un « appareil » Windows : le code partagé prend les chemins Android récents. */
public final class Build {
    private Build() {}
    public static final String MANUFACTURER = "Microsoft";
    public static final String BRAND = "Windows";
    // Nom montré aux autres appareils TvSama du Wi-Fi (télécommande).
    public static final String MODEL = System.getProperty("os.name", "").toLowerCase().contains("win") ? "PC Windows" : "PC Linux";
    public static final String DEVICE = "desktop";
    public static final String PRODUCT = "tvsama_desktop";
    public static final String HARDWARE = System.getProperty("os.arch", "x86_64");
    public static final String BOARD = "desktop";
    public static final String FINGERPRINT = "windows/desktop/" + System.getProperty("os.version", "10");
    public static final String TYPE = "user";
    public static final String TAGS = "release-keys";
    public static final String DISPLAY = System.getProperty("os.name", "Windows");
    public static final String[] SUPPORTED_ABIS = { "x86_64" };
    public static final String[] SUPPORTED_64_BIT_ABIS = { "x86_64" };
    public static final String[] SUPPORTED_32_BIT_ABIS = { };
    public static final String UNKNOWN = "unknown";

    public static final class VERSION {
        private VERSION() {}
        public static final int SDK_INT = 34;
        public static final String RELEASE = "14";
        public static final String CODENAME = "REL";
        public static final int PREVIEW_SDK_INT = 0;
    }
    public static final class VERSION_CODES {
        private VERSION_CODES() {}
        public static final int BASE = 1, KITKAT = 19, LOLLIPOP = 21, LOLLIPOP_MR1 = 22, M = 23, N = 24, N_MR1 = 25,
            O = 26, O_MR1 = 27, P = 28, Q = 29, R = 30, S = 31, S_V2 = 32, TIRAMISU = 33, UPSIDE_DOWN_CAKE = 34,
            VANILLA_ICE_CREAM = 35, BAKLAVA = 36, CUR_DEVELOPMENT = 10000;
    }
}
