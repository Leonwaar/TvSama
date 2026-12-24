package android.os;

import java.util.Locale;

public final class LocaleList {
    private final Locale[] locales;
    public LocaleList(Locale... locales) { this.locales = locales; }
    public static LocaleList getDefault() { return new LocaleList(Locale.getDefault()); }
    public static LocaleList getAdjustedDefault() { return getDefault(); }
    public static LocaleList forLanguageTags(String tags) {
        if (tags == null || tags.isEmpty()) return new LocaleList();
        String[] parts = tags.split(",");
        Locale[] out = new Locale[parts.length];
        for (int i = 0; i < parts.length; i++) out[i] = Locale.forLanguageTag(parts[i].trim());
        return new LocaleList(out);
    }
    public static void setDefault(LocaleList list) { if (list.size() > 0) Locale.setDefault(list.get(0)); }
    public Locale get(int index) { return locales[index]; }
    public int size() { return locales.length; }
    public boolean isEmpty() { return locales.length == 0; }
    public String toLanguageTags() { StringBuilder sb = new StringBuilder(); for (Locale l : locales) { if (sb.length() > 0) sb.append(','); sb.append(l.toLanguageTag()); } return sb.toString(); }
}
