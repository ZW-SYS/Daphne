package harness;
import java.io.*;
import java.util.zip.*;
/** Source-level check: AXML decode -> DOM -> encode, no edits. */
public final class AxmlRoundTrip {
    public static void main(String[] a) throws Exception {
        fun.fpa.FPAApp.appContext = new android.content.Context();
        try (ZipFile z = new ZipFile(a[0])) {
            byte[] in = z.getInputStream(z.getEntry("AndroidManifest.xml")).readAllBytes();
            org.w3c.dom.Document d = fun.fpa.utils.DocumentHelper.fromBytes(in);
            byte[] out = fun.fpa.utils.DocumentHelper.toBytes(d);
            try (FileOutputStream f = new FileOutputStream(a[1])) { f.write(out); }
            System.out.println("in=" + in.length + " out=" + out.length);
        }
    }
}
