package fun.fpa.patcher;

import fun.fpa.FPAApp;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Arrays;

/** Reads signing credentials by file content, independent of the file extension. */
public final class SigningKeys {
    private SigningKeys() {}
    private static final String ASSET = "target-signing/public-test.p12";
    private static final String ASSET_PREFIX = "asset://";
    private static final int LIMIT = 16 * 1024 * 1024;
    private static final int JKS = 0xfeedfeed;

    public static KeyStore.PrivateKeyEntry load(SignConfig config) throws IOException, GeneralSecurityException {
        if (config == null || config.path == null || config.path.isEmpty()) throw new IOException("Missing keystore path");
        // Daphne: built-in keys live under assets/fpa/ (asset://<name> -> assets/fpa/<name>).
        try (InputStream in = config.path.startsWith(ASSET_PREFIX)
                ? FPAApp.appContext.getAssets().open("fpa/" + config.path.substring(ASSET_PREFIX.length()))
                : new FileInputStream(config.path)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) != -1;) {
                if (out.size() + n > LIMIT) throw new IOException("Keystore exceeds 16 MiB");
                out.write(buf, 0, n);
            }
            return load(out.toByteArray(), config);
        }
    }

    public static KeyStore.PrivateKeyEntry load(byte[] content, SignConfig config) throws IOException, GeneralSecurityException {
        if (config == null || config.alias == null || config.alias.trim().isEmpty()) throw new KeyStoreException("Missing key alias");
        if (content == null || content.length < 4) throw new IOException("Unknown keystore format");
        if (content.length > LIMIT) throw new IOException("Keystore exceeds 16 MiB");
        char[] store = (config.key == null ? "" : config.key).toCharArray();
        char[] key = config.aliasKey == null || config.aliasKey.trim().isEmpty() ? store : config.aliasKey.toCharArray();
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(content))) {
            int magic = in.readInt();
            if (magic == JKS) return readJks(content, config.alias, store, key);
            String type;
            if (content[0] == 0x30) type = "PKCS12";
            else if (magic == 1 || magic == 2) type = "BKS";
            else throw new IOException("Unknown keystore format");
            KeyStore ks = KeyStore.getInstance(type);
            try { ks.load(new ByteArrayInputStream(content), store); }
            catch (IOException e) { throw new IOException(type + ": wrong store password or invalid keystore", e); }
            if (!ks.containsAlias(config.alias)) throw new KeyStoreException("Unknown alias: " + config.alias);
            if (!ks.isKeyEntry(config.alias)) throw new KeyStoreException("Alias is not a private key: " + config.alias);
            Key k;
            try { k = ks.getKey(config.alias, key); }
            catch (UnrecoverableKeyException e) { throw new KeyStoreException("Incorrect key password for alias: " + config.alias, e); }
            Certificate[] chain = ks.getCertificateChain(config.alias);
            if (!(k instanceof PrivateKey) || chain == null || chain.length == 0) throw new KeyStoreException("Missing private key or certificate chain: " + config.alias);
            return new KeyStore.PrivateKeyEntry((PrivateKey) k, chain);
        } finally { Arrays.fill(store, '\0'); Arrays.fill(key, '\0'); }
    }

    private static void password(MessageDigest sha, char[] pass) {
        for (char c : pass) { sha.update((byte)(c >>> 8)); sha.update((byte)c); }
    }

    private static byte[] bytes(DataInputStream in, int n) throws IOException {
        if (n < 0 || n > in.available()) throw new IOException("Invalid JKS length");
        byte[] out = new byte[n]; in.readFully(out); return out;
    }

    // Android does not ship the JDK's JKS private-key provider. Authenticate before parsing.
    private static KeyStore.PrivateKeyEntry readJks(byte[] data, String alias, char[] store, char[] key) throws IOException, GeneralSecurityException {
        int end = data.length - 20;
        if (end < 12) throw new IOException("Truncated JKS");
        MessageDigest sha = MessageDigest.getInstance("SHA-1");
        password(sha, store); sha.update("Mighty Aphrodite".getBytes(StandardCharsets.US_ASCII)); sha.update(data, 0, end);
        if (!MessageDigest.isEqual(sha.digest(), Arrays.copyOfRange(data, end, data.length))) throw new IOException("JKS: wrong store password or invalid keystore");
        byte[] encrypted = null; Certificate[] chain = null; boolean found = false;
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(data, 4, end - 4))) {
            int version = in.readInt(), count = in.readInt();
            if ((version != 1 && version != 2) || count < 0 || count > in.available() / 14) throw new IOException("Invalid JKS header");
            for (int i = 0; i < count; i++) {
                int tag = in.readInt(); boolean selected = alias.equalsIgnoreCase(in.readUTF()); in.readLong();
                if (tag != 1 && tag != 2) throw new IOException("Invalid JKS entry");
                if (selected && found) throw new IOException("Duplicate JKS alias: " + alias);
                found |= selected;
                int certs = 1;
                if (tag == 1) {
                    byte[] blob = bytes(in, in.readInt()); if (selected) encrypted = blob;
                    certs = in.readInt();
                    if (certs < 0 || certs > in.available() / 5) throw new IOException("Invalid JKS chain length");
                    if (selected) chain = new Certificate[certs];
                }
                for (int j = 0; j < certs; j++) {
                    String type = version == 2 ? in.readUTF() : "X.509";
                    byte[] cert = bytes(in, in.readInt());
                    if (selected && tag == 1) {
                        if (!"X.509".equalsIgnoreCase(type) && !"X509".equalsIgnoreCase(type)) throw new IOException("Expected X.509 certificate");
                        chain[j] = CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(cert));
                    }
                }
            }
            if (in.available() != 0) throw new IOException("Trailing JKS data");
        }
        if (!found) throw new KeyStoreException("Unknown alias: " + alias);
        if (encrypted == null || chain == null || chain.length == 0) throw new KeyStoreException("Missing private key or certificate chain: " + alias);
        return new KeyStore.PrivateKeyEntry(unprotect(encrypted, key, chain[0].getPublicKey().getAlgorithm()), chain);
    }

    private static int length(DataInputStream in, int tag) throws IOException {
        if (in.readUnsignedByte() != tag) throw new IOException("Invalid encrypted key envelope");
        int n = in.readUnsignedByte();
        if (n >= 128) {
            int width = n - 128; n = 0;
            if (width < 1 || width > 4) throw new IOException("Invalid DER length");
            while (width-- > 0) n = (n << 8) | in.readUnsignedByte();
        }
        if (n < 0 || n > in.available()) throw new IOException("Invalid encrypted key length");
        return n;
    }

    // Sun KeyProtector OID 1.3.6.1.4.1.42.2.17.1.1; digest chaining is dictated by the JKS format.
    private static PrivateKey unprotect(byte[] envelope, char[] key, String alg) throws IOException, GeneralSecurityException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(envelope))) {
            if (length(in, 0x30) != in.available()) throw new IOException("Invalid encrypted key envelope");
            byte[] id = bytes(in, length(in, 0x30));
            byte[] oid = {6,10,43,6,1,4,1,42,2,17,1,1};
            byte[] idWithNull = Arrays.copyOf(oid, oid.length + 2); idWithNull[oid.length] = 5;
            if (!Arrays.equals(id, oid) && !Arrays.equals(id, idWithNull)) throw new IOException("Unsupported JKS key protection");
            int size = length(in, 4);
            if (size <= 40 || size != in.available()) throw new IOException("Invalid protected key length");
            byte[] salt = bytes(in, 20), plain = bytes(in, size - 40), check = bytes(in, 20);
            try {
                MessageDigest sha = MessageDigest.getInstance("SHA-1");
                for (int i = 0; i < plain.length; i++) {
                    if (i % 20 == 0) { password(sha, key); salt = sha.digest(salt); }
                    plain[i] ^= salt[i % 20];
                }
                password(sha, key);
                if (!MessageDigest.isEqual(sha.digest(plain), check)) throw new UnrecoverableKeyException("Incorrect JKS key password");
                return KeyFactory.getInstance(alg).generatePrivate(new PKCS8EncodedKeySpec(plain));
            } finally { Arrays.fill(plain, (byte)0); }
        }
    }
}
