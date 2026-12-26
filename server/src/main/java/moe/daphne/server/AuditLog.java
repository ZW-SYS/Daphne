package moe.daphne.server;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Daphne 1.0.4: in-memory audit log of processes clients start through the service (newProcess,
 * rish, the SU bridge). Kept in the server process, read by the manager over a manager-only
 * transaction. Idea from ShizukuPlus / ShizukuX activity log (Apache-2.0); written for Daphne.
 */
public final class AuditLog {
    private static final int MAX = 300;
    private static final ArrayDeque<String> ENTRIES = new ArrayDeque<>();

    private AuditLog() {
    }

    /** One line: millis \t uid \t route \t outcome \t command. */
    public static void add(int uid, String route, String outcome, String command) {
        String cmd = command == null ? "" : command.replace('\n', ' ').replace('\t', ' ');
        if (cmd.length() > 600) cmd = cmd.substring(0, 600) + "…";
        String line = System.currentTimeMillis() + "\t" + uid + "\t" + route + "\t" + outcome + "\t" + cmd;
        synchronized (ENTRIES) {
            ENTRIES.addLast(line);
            while (ENTRIES.size() > MAX) ENTRIES.removeFirst();
        }
    }

    public static List<String> snapshot() {
        synchronized (ENTRIES) {
            return new ArrayList<>(ENTRIES);
        }
    }

    public static void clear() {
        synchronized (ENTRIES) {
            ENTRIES.clear();
        }
    }
}
