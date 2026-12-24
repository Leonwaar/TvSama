package android.util;

import org.xmlpull.v1.XmlPullParser;

public final class Xml {
    private Xml() {}
    public static XmlPullParser newPullParser() {
        try {
            org.kxml2.io.KXmlParser parser = new org.kxml2.io.KXmlParser();
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true);
            return parser;
        } catch (Exception e) { throw new RuntimeException(e); }
    }
}
