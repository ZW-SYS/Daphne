package fun.fpa;

import android.content.Context;

/**
 * Daphne: the manager-side state FPA's patcher reads (FPA is GPL-3.0, by HiCore / QTool,
 * https://github.com/armv7a/FPA). Daphne is the manager, so this is just Daphne's context.
 */
public final class FPAApp {
    public static Context appContext;
    /** MT file-provider dex; Daphne does not offer that option, so it stays null. */
    public static String fp_path;

    private FPAApp() {}
}
