package az.fitnest.catalog.service.admin;

import java.util.Locale;

/**
 * Search text for the admin tables. Matching ignores case and Azerbaijani letters, so "resad" finds "Rəşad":
 * the column is folded in SQL and the term in Java with the same rules.
 */
final class AdminSqlText {

    /** lower() + Azerbaijani letters folded to Latin (ı/İ→i, ə→e, ş→s, ç→c, ğ→g, ö→o, ü→u); U+0307 from lower('İ') is dropped. */
    private static final String FROM = "ıİəşçğöü̇";
    private static final String TO = "iiescgou";
    private static final String FOLD = "translate(lower(%s), '" + FROM + "', '" + TO + "')";

    private AdminSqlText() {
    }

    static String fold(String column) {
        return FOLD.formatted(column);
    }

    /** The LIKE pattern for a folded column, to use with {@code ESCAPE '\\'}. */
    static String likePattern(String term) {
        return "%" + likeEscape(foldJava(term)) + "%";
    }

    static String foldJava(String text) {
        StringBuilder out = new StringBuilder();
        for (char c : text.toLowerCase(Locale.ROOT).toCharArray()) {
            int i = FROM.indexOf(c);
            if (i < 0) out.append(c);
            else if (i < TO.length()) out.append(TO.charAt(i));
        }
        return out.toString();
    }

    private static String likeEscape(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
