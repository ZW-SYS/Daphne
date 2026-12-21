package harness;
import fun.fpa.FPAApp;
import fun.fpa.patcher.AppPatchHandler;
import fun.fpa.patcher.PatchConfig;
import fun.fpa.patcher.SignConfig;
import java.io.PrintWriter;
/** Runs Daphne's FPA patcher (classes taken from the R8 release dex) on a real APK. */
public final class Main {
    public static void main(String[] a) throws Exception {
        android.content.Context.assetsRoot = a[2];
        FPAApp.appContext = new android.content.Context();
        PatchConfig c = new PatchConfig();
        c.sourceApkPath = a[0];
        c.targetApkPath = a[1];
        c.bypass_sign_type = Integer.parseInt(a[3]);
        c.useDynamicLoader = Boolean.parseBoolean(a[4]);
        c.hook_core = PatchConfig.HOOK_CORE_LSPLANT;
        c.patch_version_code = Long.parseLong(a[5]);
        if (a.length > 6 && !a[6].isEmpty()) c.extra_app_apk_path = a[6];
        SignConfig k = new SignConfig();
        k.name = "FPAAppSign"; k.path = "asset://target-signing/public-test.p12"; k.alias = "fpa-target-test"; k.key = "public-test"; k.aliasKey = "public-test";
        c.signaturePath = k;
        AppPatchHandler h = new AppPatchHandler(c, new PrintWriter(System.out, true),
                (stage, status, detail) -> System.out.println("[stage " + stage + " status " + status + "] " + detail));
        boolean ok = h.startPatch();
        System.out.println("RESULT=" + ok);
        System.exit(ok ? 0 : 1);
    }
}
