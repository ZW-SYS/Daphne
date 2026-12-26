package moe.daphne.server;

import android.system.Os;

import java.util.Arrays;

/**
 * Daphne 1.0.4: started by a root server through app_process to run one command as another uid
 * (the "shell" per-UID policy). Usage: DropUid <uid> <program> [args...].
 * setgid/setuid only; supplementary groups and the SELinux domain stay those of the server.
 */
public final class DropUid {
    public static void main(String[] args) {
        if (args.length < 2) {
            System.err.println("usage: DropUid <uid> <program> [args...]");
            System.exit(2);
            return;
        }
        try {
            int uid = Integer.parseInt(args[0]);
            if (Os.getuid() == 0) {
                Os.setgid(uid);
                Os.setuid(uid);
            }
            String[] argv = Arrays.copyOfRange(args, 1, args.length);
            Os.execv(argv[0], argv);
        } catch (Throwable t) {
            System.err.println("DropUid: " + t);
            System.exit(126);
        }
    }
}
