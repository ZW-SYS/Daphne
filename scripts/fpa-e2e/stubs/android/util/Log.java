package android.util;
import java.io.*;
public final class Log {
    public static int e(String t, String m) { System.err.println("E/" + t + ": " + m); return 0; }
    public static int e(String t, String m, Throwable e) { System.err.println("E/" + t + ": " + m); e.printStackTrace(); return 0; }
    public static int w(String t, String m) { System.err.println("W/" + t + ": " + m); return 0; }
    public static int w(String t, String m, Throwable e) { System.err.println("W/" + t + ": " + m + " " + e); return 0; }
    public static int i(String t, String m) { System.err.println("I/" + t + ": " + m); return 0; }
    public static int d(String t, String m) { return 0; }
    public static String getStackTraceString(Throwable t) { StringWriter sw = new StringWriter(); t.printStackTrace(new PrintWriter(sw)); return sw.toString(); }
}
