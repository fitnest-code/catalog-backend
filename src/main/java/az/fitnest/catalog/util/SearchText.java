package az.fitnest.catalog.util;

import java.util.Locale;

/**
 * Shared admin search normalisation. The Java fold and the SQL fold ({@link #SQL_FROM} -> {@link #SQL_TO})
 * must stay identical: "ismayil" matches "İsmayıl", "sac" matches "Saç", "desmal" matches "dəsmal".
 */
public final class SearchText {
    public static final int MAX_LENGTH = 100;
    /** Native-SQL fold of a column: {@code translate(lower(col), 'ıəöüşçğİ', 'ieouscgi')}. */
    public static final String SQL_FROM = "ıəöüşçğİ";
    public static final String SQL_TO = "ieouscgi";

    /**
     * Compile-time SQL fold fragments matching {@link #fold(String)}: maps {@code İ} before
     * {@code lower()} so UTF-8 locales where {@code lower('İ')} expands to {@code i + U+0307}
     * still fold to ASCII {@code i}.
     */
    public static final String SQL_FOLD_PRE = "translate(lower(replace(coalesce(";
    public static final String SQL_FOLD_POST = ",''), 'İ', 'i')), 'ıəöüşçğ', 'ieouscg')";

    private static final Locale AZ = Locale.forLanguageTag("az");

    private SearchText() {}

    /** Runtime helper wrapping {@code expr} with {@link #SQL_FOLD_PRE} and {@link #SQL_FOLD_POST}. */
    public static String sqlFold(String expr) {
        return SQL_FOLD_PRE + expr + SQL_FOLD_POST;
    }

    /** Returns true when {@code text} contains {@code foldedQuery} after {@link #fold(String)}. */
    public static boolean containsFolded(String text, String foldedQuery) {
        return text != null && foldedQuery != null && fold(text).contains(foldedQuery);
    }

    /** Trim + collapse spaces; null/blank -> null. Longer than {@link #MAX_LENGTH} is truncated (not rejected). */
    public static String normalize(String raw) {
        if (raw == null) return null;
        String s = raw.trim().replaceAll("\\s+", " ");
        if (s.isEmpty()) return null;
        return s.length() > MAX_LENGTH ? s.substring(0, MAX_LENGTH).trim() : s;
    }

    /** Lower-case and map Azerbaijani letters to ASCII, same as the SQL fold. */
    public static String fold(String s) {
        if (s == null) return null;
        String m = s.replace('İ', 'i').replace('I', 'ı').toLowerCase(AZ);
        StringBuilder out = new StringBuilder(m.length());
        for (char c : m.toCharArray()) {
            int i = SQL_FROM.indexOf(c);
            out.append(i >= 0 ? SQL_TO.charAt(i) : c);
        }
        return out.toString();
    }

    /** {@code %folded%} with LIKE wildcards escaped (use with {@code ESCAPE '\'}); null when blank. */
    public static String likePattern(String raw) {
        String n = normalize(raw);
        if (n == null) return null;
        return "%" + fold(n).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }

    /** Digits of the query when at least 3, else null (phone search). */
    public static String phoneDigits(String raw) {
        String d = raw == null ? "" : raw.replaceAll("\\D", "");
        return d.length() >= 3 ? d : null;
    }
}
