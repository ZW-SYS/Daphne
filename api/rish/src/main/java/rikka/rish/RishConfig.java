package rikka.rish;

import android.annotation.SuppressLint;
import android.os.IBinder;
import android.util.Log;

public class RishConfig {

    private static final String TAG = "RISHConfig";

    static final int TRANSACTION_createHost = 0;
    static final int TRANSACTION_setWindowSize = 1;
    static final int TRANSACTION_getExitCode = 2;

    private static IBinder binder;
    private static String interfaceToken;
    private static int transactionCodeStart;
    private static String libraryPath;

    static IBinder getBinder() {
        return binder;
    }

    static String getInterfaceToken() {
        return interfaceToken;
    }

    static int getTransactionCode(int code) {
        return transactionCodeStart + code;
    }

    public static void setLibraryPath(String path) {
        libraryPath = path;
    }

    @SuppressLint("UnsafeDynamicallyLoadedCode")
    private static void loadLibrary() {
        if (libraryPath == null) {
            System.loadLibrary("rish");
            return;
        }
        try {
            System.load(libraryPath + "/librish.so");
        } catch (UnsatisfiedLinkError e) {
            // Daphne (Java port of GentleClash/Shizuku ef91b57): on Android 16 / One UI 8.5 the
            // app_process classloader namespace may refuse an absolute path inside the APK's
            // lib dir. A copy under /data/local/tmp (writable and loadable for shell/root) works.
            Log.w(TAG, "System.load failed, trying /data/local/tmp copy: " + e.getMessage());
            try {
                java.io.File dir = new java.io.File("/data/local/tmp/daphne/lib");
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
                java.io.File dst = new java.io.File(dir, "librish.so");
                try (java.io.InputStream in = new java.io.FileInputStream(libraryPath + "/librish.so");
                     java.io.OutputStream out = new java.io.FileOutputStream(dst)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                //noinspection ResultOfMethodCallIgnored
                dst.setReadable(true, false);
                System.load(dst.getAbsolutePath());
            } catch (Throwable t) {
                Log.w(TAG, "copy fallback failed, falling back to loadLibrary: " + t.getMessage());
                System.loadLibrary("rish");
            }
        }
    }

    public static void init(String interfaceToken, int transactionCodeStart) {
        Log.d(TAG, "init (server) " + interfaceToken + " " + transactionCodeStart);
        RishConfig.interfaceToken = interfaceToken;
        RishConfig.transactionCodeStart = transactionCodeStart;
        loadLibrary();
    }

    public static void init(IBinder binder, String interfaceToken, int transactionCodeStart) {
        Log.d(TAG, "init (client) " + binder + " " + interfaceToken + " " + transactionCodeStart);
        RishConfig.binder = binder;
        RishConfig.interfaceToken = interfaceToken;
        RishConfig.transactionCodeStart = transactionCodeStart;
        loadLibrary();
    }
}
