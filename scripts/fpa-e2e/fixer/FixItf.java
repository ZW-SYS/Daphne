import org.objectweb.asm.*;
import java.io.*;
import java.util.*;
import java.util.zip.*;
/** dex2jar drops the "interface" bit of invoke-static/invoke-special on interface methods (ART does not care, the JVM does). */
public class FixItf {
    public static void main(String[] a) throws Exception {
        Set<String> itfs = new HashSet<>();
        Map<String, byte[]> classes = new LinkedHashMap<>();
        try (ZipInputStream z = new ZipInputStream(new FileInputStream(a[0]))) {
            for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                byte[] b = z.readAllBytes();
                classes.put(e.getName(), b);
                if (e.getName().endsWith(".class")) {
                    ClassReader r = new ClassReader(b);
                    if ((r.getAccess() & Opcodes.ACC_INTERFACE) != 0) itfs.add(r.getClassName());
                }
            }
        }
        int[] fixed = {0};
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(a[1]))) {
            for (Map.Entry<String, byte[]> en : classes.entrySet()) {
                byte[] b = en.getValue();
                if (en.getKey().endsWith(".class")) {
                    ClassReader r = new ClassReader(b);
                    ClassWriter w = new ClassWriter(0);
                    r.accept(new ClassVisitor(Opcodes.ASM9, w) {
                        @Override public void visit(int v, int acc, String n, String sig, String sup, String[] itf) {
                            super.visit(Math.max(v & 0xFFFF, Opcodes.V1_8), acc, n, sig, sup, itf);
                        }
                        @Override public MethodVisitor visitMethod(int acc, String n, String d, String s, String[] ex) {
                            return new MethodVisitor(Opcodes.ASM9, super.visitMethod(acc, n, d, s, ex)) {
                                @Override public void visitMethodInsn(int op, String owner, String name, String desc, boolean itf) {
                                    if (!itf && (op == Opcodes.INVOKESTATIC || op == Opcodes.INVOKESPECIAL) && itfs.contains(owner)) { itf = true; fixed[0]++; }
                                    super.visitMethodInsn(op, owner, name, desc, itf);
                                }
                            };
                        }
                    }, 0);
                    b = w.toByteArray();
                }
                out.putNextEntry(new ZipEntry(en.getKey())); out.write(b); out.closeEntry();
            }
        }
        System.out.println("fixed " + fixed[0] + " call sites");
    }
}
