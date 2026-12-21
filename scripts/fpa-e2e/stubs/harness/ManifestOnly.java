package harness;
import fun.fpa.FPAApp;
import fun.fpa.patcher.AppPatchHandler;
import fun.fpa.patcher.PatchConfig;
import java.io.*;
import java.lang.reflect.*;
import java.util.zip.*;
/** Runs only FPA's "修改 Manifest" stage (AppPatchHandler.patchAXML, from the R8 release dex) and writes the AXML. */
public final class ManifestOnly {
    public static void main(String[] a) throws Exception {
        FPAApp.appContext = new android.content.Context();
        PatchConfig c = new PatchConfig();
        c.sourceApkPath = a[0]; c.patch_version_code = 1; c.packageName = "x";
        AppPatchHandler h = new AppPatchHandler(c, new PrintWriter(System.out, true));
        Field zf = AppPatchHandler.class.getDeclaredField("zf"); zf.setAccessible(true); zf.set(h, new ZipFile(a[0]));
        Method m = AppPatchHandler.class.getDeclaredMethod("patchAXML"); m.setAccessible(true); m.invoke(h);
        Field ax = PatchConfig.class.getDeclaredField("patched_axml"); ax.setAccessible(true);
        Field old = PatchConfig.class.getDeclaredField("old_appComponentName"); old.setAccessible(true);
        byte[] out = (byte[]) ax.get(c);
        try (FileOutputStream f = new FileOutputStream(a[1])) { f.write(out); }
        System.out.println("patched AXML bytes=" + out.length + " old appComponentFactory=" + old.get(c));
    }
}
