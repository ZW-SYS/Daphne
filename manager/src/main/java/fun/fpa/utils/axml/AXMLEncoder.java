package fun.fpa.utils.axml;

import android.content.Context;


import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringReader;

import fun.fpa.utils.axml.utils.Chunk;
import fun.fpa.utils.axml.utils.IntWriter;
import fun.fpa.utils.axml.utils.StringPoolChunk;
import fun.fpa.utils.axml.utils.TagChunk;
import fun.fpa.utils.axml.utils.XmlChunk;

/**
 * 负责AXMLEncoder相关逻辑。
 */
public class AXMLEncoder {

    /**
     * Config 配置类，负责承载或管理相关配置。
     */
    public static class Config {
        public static StringPoolChunk.Encoding encoding = StringPoolChunk.Encoding.UNICODE;
        public static int defaultReferenceRadix = 16;
    }

    /**
     * 处理encodeString相关逻辑。
     */
    public byte[] encodeString(Context context, String xml) throws XmlPullParserException, IOException {
        // Daphne: the framework parser directly. XmlPullParserFactory.newInstance() looked up a
        // parser class list and, in R8 builds, ended up in ARSCLib's renamed copy of the xmlpull
        // API ("Invalid parser class list"). android.util.Xml.newPullParser() is the platform
        // KXmlParser with namespace processing already on.
        XmlPullParser p = android.util.Xml.newPullParser();
        try {
            p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true);
        } catch (XmlPullParserException ignored) {
            // already on and fixed after construction on some releases
        }
        p.setInput(new StringReader(xml));
        return encode(context,p);
    }

    /**
     * 处理encode相关逻辑。
     */
    private static byte[] encode(Context context, XmlPullParser p) throws XmlPullParserException, IOException {
        XmlChunk chunk = new XmlChunk(context);
        TagChunk current = null;
        for (int i=p.getEventType(); i!=XmlPullParser.END_DOCUMENT; i=p.next()) {
            switch (i){
                case XmlPullParser.START_TAG:
                    current = new TagChunk(current == null ? chunk : current, p);
                    break;
                case XmlPullParser.END_TAG:
                    Chunk c = current.getParent();
                    current = c instanceof TagChunk?(TagChunk)c:null;
                    break;
                default:
                    break;

            }
        }
        ByteArrayOutputStream os=new ByteArrayOutputStream();
        IntWriter w = new IntWriter(os);
        chunk.write(w);
        w.close();
        return os.toByteArray();
    }

}
