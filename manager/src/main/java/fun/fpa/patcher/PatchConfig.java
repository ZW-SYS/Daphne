package fun.fpa.patcher;

import java.util.List;

/**
 * PatchConfig 配置类，负责承载或管理相关配置。
 */
public class PatchConfig {
    public static final int HOOK_CORE_LSPLANT = 0;
    public static final int HOOK_CORE_PINE = 1;
    public static final int BYPASS_SIGN_DISABLE = 0;
    public static final int BYPASS_SIGN_SECCOMP = 1;
    public static final int BYPASS_SIGN_HOOK = 2;
    public static final int BYPASS_SIGN_MIX = 3;

    public SignConfig signaturePath;
    public String sourceApkPath;
    public List<String> splitApkPaths;
    public String targetApkPath;


    public String packageName;
    public long patch_version_code;
    public int hook_core = HOOK_CORE_LSPLANT;
    public int bypass_sign_type = BYPASS_SIGN_SECCOMP;

    public boolean inject_file_provider;

    protected byte[] patched_axml;
    protected String old_appComponentName;
    protected String old_sign;
    public boolean useDynamicLoader;
    public long real_version_code;

    public String extra_app_apk_path;

    public static int normalizeHookCore(int hookCore) {
        return switch (hookCore) {
            case HOOK_CORE_LSPLANT, HOOK_CORE_PINE -> hookCore;
            default -> HOOK_CORE_LSPLANT;
        };
    }

    public static int normalizeBypassSignType(int bypassSignType) {
        return switch (bypassSignType) {
            case BYPASS_SIGN_DISABLE, BYPASS_SIGN_SECCOMP, BYPASS_SIGN_HOOK, BYPASS_SIGN_MIX -> bypassSignType;
            default -> BYPASS_SIGN_SECCOMP;
        };
    }
}
