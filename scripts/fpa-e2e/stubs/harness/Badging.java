package harness;
import java.io.*;
public final class Badging {
    public static String[] of(String apk) throws Exception {
        Process p = new ProcessBuilder(System.getProperty("aapt2"), "dump", "badging", apk).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes());
        p.waitFor();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("package: name='([^']+)' versionCode='(\\d+)'").matcher(out);
        if (!m.find()) throw new IOException("badging: " + out.substring(0, Math.min(300, out.length())));
        return new String[]{m.group(1), m.group(2)};
    }
}
