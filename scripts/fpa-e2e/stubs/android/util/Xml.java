package android.util;
import org.xmlpull.v1.XmlPullParser;
/** Same as the platform: KXmlParser with namespace processing on. */
public final class Xml {
    public static XmlPullParser newPullParser() {
        try { org.kxml2.io.KXmlParser p = new org.kxml2.io.KXmlParser(); p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true); return p; }
        catch (Exception e) { throw new AssertionError(e); }
    }
}
