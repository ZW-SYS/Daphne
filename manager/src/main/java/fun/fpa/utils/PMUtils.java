package fun.fpa.utils;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

/** The two helpers of FPA's PMUtils the patcher needs (FPA, GPL-3.0, HiCore / QTool). */
public class PMUtils {
    public static String getApkPackageName(Context context, String apkPath) {
        try {
            PackageInfo info = context.getPackageManager().getPackageArchiveInfo(apkPath, 0);
            return info.packageName;
        } catch (Exception e) {
            return "";
        }
    }

    public static long getApkVersionCode(Context context, String apkPath) {
        try {
            PackageInfo info = context.getPackageManager().getPackageArchiveInfo(apkPath, 0);
            return info.getLongVersionCode();
        } catch (Exception e) {
            return 0;
        }
    }
}
