package az.fitnest.catalog.landing;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class LandingText {

    private static final Locale AZ = Locale.forLanguageTag("az");
    private static final Pattern NOTE_PREFIX = Pattern.compile("(?iu)^(?:qeyd|note|примечание)\\s*[:\\-–]\\s*(.+)$");
    private static final Pattern NOTE_LINE = Pattern.compile(
            "(?ium)^[ \\t]*(?:qeyd|note|примечание)[ \\t]*[:\\-–]\\s*");

    private LandingText() {
    }

    /** Lower case without Azerbaijani letters, so "gənclik", "Genclik" and "GƏNCLİK" find the same gym. */
    static String fold(String value) {
        if (value == null) {
            return "";
        }
        String lower = value.trim().toLowerCase(AZ);
        StringBuilder out = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            out.append(switch (c) {
                case 'ə' -> 'e';
                case 'ı' -> 'i';
                case 'ö' -> 'o';
                case 'ü' -> 'u';
                case 'ş' -> 's';
                case 'ç' -> 'c';
                case 'ğ' -> 'g';
                default -> c;
            });
        }
        return out.toString();
    }

    static String clean(String value, int maxChars) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() > maxChars ? trimmed.substring(0, maxChars) : trimmed;
    }

    static String firstNonBlank(String preferred, String fallback) {
        return preferred != null && !preferred.isBlank() ? preferred : fallback;
    }

    /** The text after "Qeyd:" when the whole value is a note, otherwise null. */
    static String noteOf(String value) {
        Matcher matcher = NOTE_PREFIX.matcher(value);
        return matcher.matches() ? matcher.group(1).trim() : null;
    }

    /** Splits "text … Qeyd: note" into the text and the note; the note is null when there is none. */
    static String[] splitNote(String description) {
        if (description == null) {
            return new String[]{null, null};
        }
        int textEnd = -1;
        int noteStart = -1;
        Matcher matcher = NOTE_LINE.matcher(description);
        while (matcher.find()) {
            textEnd = matcher.start();
            noteStart = matcher.end();
        }
        if (noteStart < 0 || description.substring(noteStart).isBlank()) {
            return new String[]{description, null};
        }
        return new String[]{clean(description.substring(0, textEnd), description.length()),
                description.substring(noteStart).trim()};
    }
}
