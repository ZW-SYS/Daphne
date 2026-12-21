package android.content.res;
/** getIdentifier for android:attr/* from the real android.jar R$attr constants. */
public class Resources {
    public int getIdentifier(String name, String type, String pkg) {
        try {
            String cls = ("android".equals(pkg) ? "android.R$" : pkg + ".R$") + type;
            return Class.forName(cls).getField(name).getInt(null);
        } catch (Throwable t) { return 0; }
    }
}
