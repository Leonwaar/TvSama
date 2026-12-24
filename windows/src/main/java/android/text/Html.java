package android.text;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;

/** Html.fromHtml : texte brut avec les sauts de ligne de <br> et <p>, comme le rendu Android. */
public class Html {
    public static final int FROM_HTML_MODE_LEGACY = 0, FROM_HTML_MODE_COMPACT = 63, TO_HTML_PARAGRAPH_LINES_CONSECUTIVE = 0;
    private Html() {}
    public static Spanned fromHtml(String source) { return fromHtml(source, FROM_HTML_MODE_LEGACY); }
    public static Spanned fromHtml(String source, int flags) {
        if (source == null) return new SpannedString("");
        Element body = Jsoup.parseBodyFragment(source).body();
        StringBuilder sb = new StringBuilder();
        render(body, sb, flags == FROM_HTML_MODE_LEGACY);
        String out = sb.toString().replaceAll("\n{3,}", "\n\n");
        return new SpannedString(out.replaceAll("^\n+|\n+$", ""));
    }
    private static void render(Node node, StringBuilder sb, boolean legacy) {
        for (Node child : node.childNodes()) {
            if (child instanceof TextNode) sb.append(((TextNode) child).text());
            else if (child instanceof Element) {
                Element e = (Element) child;
                String tag = e.tagName();
                if (tag.equals("br")) { sb.append('\n'); continue; }
                boolean block = tag.equals("p") || tag.equals("div") || tag.matches("h[1-6]") || tag.equals("li") || tag.equals("ul") || tag.equals("ol") || tag.equals("blockquote");
                if (block && sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') sb.append('\n');
                if (tag.equals("li")) sb.append("• ");
                render(e, sb, legacy);
                if (block) sb.append(legacy && tag.equals("p") ? "\n\n" : "\n");
            }
        }
    }
    public static String escapeHtml(CharSequence text) { return TextUtils.htmlEncode(text.toString()); }
}
