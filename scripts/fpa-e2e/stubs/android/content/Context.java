package android.content;
import java.io.File;
/** JVM stand-in for the framework Context: just what FPA's patcher calls. */
public class Context {
    public static File cacheDir = new File("/tmp/fpa-e2e-cache");
    public static String assetsRoot;
    public android.content.pm.PackageManager getPackageManager() { return new android.content.pm.PackageManager(); }
    public android.content.res.AssetManager getAssets() { return new android.content.res.AssetManager(assetsRoot); }
    public android.content.res.Resources getResources() { return new android.content.res.Resources(); }
    public File getCacheDir() { cacheDir.mkdirs(); return cacheDir; }
    public String getPackageName() { return "moe.shizuku.privileged.api"; }
    public Context getApplicationContext() { return this; }
}
