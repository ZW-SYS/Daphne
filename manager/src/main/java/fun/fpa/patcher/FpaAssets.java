package fun.fpa.patcher;

import java.io.IOException;
import java.io.InputStream;

import fun.fpa.FPAApp;

/**
 * Daphne: FPA packs its runtime payloads as Java resources (extra/*); Daphne ships the same files,
 * built from FPA's published source by build-fpa.sh, as assets under fpa/extra/.
 */
final class FpaAssets {
    /** The manager the patched apps look for (queries + the signature check in core.so). */
    static final String MANAGER_PACKAGE = "moe.shizuku.privileged.api";

    private FpaAssets() {}

    static InputStream open(String relativePath) throws IOException {
        return FPAApp.appContext.getAssets().open("fpa/" + relativePath);
    }
}
