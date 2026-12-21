package fun.fpa;

/**
 * Daphne: values FPA's patcher writes into fpa/config.json. "ver" is what the Xposed API reports
 * as the framework version code inside patched apps; it is the FPA core these payloads were built
 * from (3.8.1 = 381), not Daphne's own version.
 */
public final class BuildConfig {
    public static final int VERSION_CODE = 381;
    public static final String BUILD_NONCE = "daphne-1.0.1";

    private BuildConfig() {}
}
