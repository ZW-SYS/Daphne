package rikka.shizuku.server;

public class ServerConstants {

    public static final int MANAGER_APP_NOT_FOUND = 50;

    public static final String PERMISSION = "moe.shizuku.manager.permission.API_V23";

    /**
     * The action the manager's permission prompt answers, as [managerPackage] is installed.
     *
     * This used to be built from the package the manager was *built* with, which is the same
     * string only while the app runs under its original name. Stealth mode renames the package,
     * and the manifest rewrite covers the activity's action along with everything else - so a
     * hidden copy declares its own name + ".intent.action.REQUEST_PERMISSION" while the server
     * went on asking for the original spelling. The intent named a package that is installed and
     * an action nothing there answers, which is a request that reaches nobody: the app asking for
     * permission is left waiting with no prompt to answer it.
     *
     * The server knows the manager's package as it is now - it reads it off the APK it was started
     * from, see [ShizukuService.MANAGER_APPLICATION_ID] - so the request is built from that rather
     * than from moe.shizuku.server.BuildConfig.MANAGER_APPLICATION_ID.
     */
    public static String requestPermissionAction(String managerPackage) {
        return managerPackage + ".intent.action.REQUEST_PERMISSION";
    }

    public static final int BINDER_TRANSACTION_getApplications = 10001;
    public static final int BINDER_TRANSACTION_getClientProcesses = 10002;
    public static final int BINDER_TRANSACTION_stopClientProcess = 10003;
    /** Per-app API scope rules, stored by the manager and applied by the server (Shizuku-Next). */
    public static final int BINDER_TRANSACTION_setScopeRules = 10006;
    /** Daphne 1.0.4: per-UID policy (root/shell/deny/hide) and the command audit log. */
    public static final int BINDER_TRANSACTION_daphneSetUidPolicies = 10110;
    public static final int BINDER_TRANSACTION_daphneGetAuditLog = 10111;
    public static final int BINDER_TRANSACTION_daphneClearAuditLog = 10112;
    // Daphne additions (manager only)
    public static final int BINDER_TRANSACTION_daphneStellarApps = 10101;
    public static final int BINDER_TRANSACTION_daphneStellarSetFlag = 10102;
    public static final int BINDER_TRANSACTION_daphneStellarBinder = 10103;

    public static final String KEY_CLIENT_PROCESS_UID = "client_process_uid";
    public static final String KEY_CLIENT_PROCESS_PID = "client_process_pid";
    public static final String KEY_CLIENT_PROCESS_PACKAGE = "client_process_package";
    public static final String KEY_CLIENT_PROCESS_API_VERSION = "client_process_api_version";
    public static final String KEY_CLIENT_PROCESS_ALLOWED = "client_process_allowed";
}
