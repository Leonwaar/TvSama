package android;

/** Ressources du système Android citées par le code partagé. */
public final class R {
    private R() {}
    public static final class drawable {
        public static final int ic_media_play = 0x01080023, ic_media_pause = 0x01080022, ic_dialog_info = 0x01080041,
            stat_sys_download = 0x01080081, stat_sys_download_done = 0x01080082, ic_menu_close_clear_cancel = 0x01080038, ic_menu_mylocation = 0x01080041,
            ic_delete = 0x0108001d, ic_dialog_alert = 0x01080027, presence_online = 0x01080078;
    }
    public static final class style {
        public static final int Theme_DeviceDefault_NoActionBar_Fullscreen = 0x010301a7, Theme_Black_NoTitleBar_Fullscreen = 0x01030007,
            Theme_DeviceDefault_Dialog = 0x010301a0, Theme_Material_Dialog = 0x01030217;
    }
    public static final class id {
        public static final int content = 0x01020002, home = 0x0102002c;
    }
    public static final class string {
        public static final int ok = 0x0104000a, cancel = 0x01040000, yes = 0x01040013, no = 0x01040009;
    }
    public static final class color {
        public static final int transparent = 0x0106000d, black = 0x0106000c, white = 0x0106000b;
    }
    public static final class attr {
        public static final int state_focused = 0x0101009c, state_pressed = 0x010100a7, state_selected = 0x010100a1, selectableItemBackground = 0x0101030e;
    }
    public static final class anim {
        public static final int fade_in = 0x010a0000, fade_out = 0x010a0001;
    }
}
