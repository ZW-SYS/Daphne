import org.objectweb.asm.*;
import java.io.*;
import java.lang.reflect.Modifier;
import java.util.*;
import java.util.zip.*;
/** d2j jar + enjarify jar: take enjarify's version of classes where d2j emitted "new <abstract type>". */
public class Merge {
    static Map<String, byte[]> read(String f) throws IOException {
        Map<String, byte[]> m = new LinkedHashMap<>();
        try (ZipInputStream z = new ZipInputStream(new FileInputStream(f))) { for (ZipEntry e; (e = z.getNextEntry()) != null; ) m.put(e.getName(), z.readAllBytes()); }
        return m;
    }
    public static void main(String[] a) throws Exception {
        Map<String, byte[]> d2j = read(a[0]), enj = read(a[1]);
        Map<String, Integer> access = new HashMap<>();
        for (Map.Entry<String, byte[]> e : d2j.entrySet()) if (e.getKey().endsWith(".class")) { ClassReader r = new ClassReader(e.getValue()); access.put(r.getClassName(), r.getAccess()); }
        int replaced = 0;
        for (Map.Entry<String, byte[]> e : d2j.entrySet()) {
            if (!e.getKey().endsWith(".class")) continue;
            boolean[] bad = {false};
            new ClassReader(e.getValue()).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override public MethodVisitor visitMethod(int acc, String n, String d, String s, String[] ex) {
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override public void visitTypeInsn(int op, String type) {
                            if (op != Opcodes.NEW) return;
                            if (type.equals("java/lang/Object")) { bad[0] = true; return; }
                            Integer acc = access.get(type);
                            if (acc == null) { try { acc = Class.forName(type.replace('/', '.'), false, Merge.class.getClassLoader()).getModifiers(); if (Modifier.isAbstract(acc) || Modifier.isInterface(acc)) bad[0] = true; } catch (Throwable ignored) {} }
                            else if ((acc & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE)) != 0) bad[0] = true;
                        }
                    };
                }
            }, 0);
            if (bad[0] && enj.containsKey(e.getKey())) { e.setValue(enj.get(e.getKey())); replaced++; }
        }
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(a[2]))) {
            for (Map.Entry<String, byte[]> e : d2j.entrySet()) { out.putNextEntry(new ZipEntry(e.getKey())); out.write(e.getValue()); out.closeEntry(); }
        }
        System.out.println("replaced " + replaced + " classes with enjarify's translation");
    }
}
