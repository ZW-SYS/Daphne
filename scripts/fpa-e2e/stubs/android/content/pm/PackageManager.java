package android.content.pm;
import java.io.File;
import java.security.cert.X509Certificate;
import java.util.List;
public class PackageManager {
    public static final int GET_SIGNATURES = 64;
    public PackageInfo getPackageArchiveInfo(String path, int flags) {
        try {
            PackageInfo pi = new PackageInfo();
            // aapt2 dump badging, done by the harness beforehand would be simpler; parse the AXML with apksig instead
            com.android.apksig.ApkVerifier.Result r = new com.android.apksig.ApkVerifier.Builder(new File(path)).build().verify();
            List<X509Certificate> certs = r.getSignerCertificates();
            pi.signatures = new Signature[certs.size()];
            for (int i = 0; i < certs.size(); i++) pi.signatures[i] = new Signature(certs.get(i).getEncoded());
            String[] badging = harness.Badging.of(path);
            pi.packageName = badging[0];
            pi.versionCode = Integer.parseInt(badging[1]);
            return pi;
        } catch (Exception e) { throw new RuntimeException(e); }
    }
}
