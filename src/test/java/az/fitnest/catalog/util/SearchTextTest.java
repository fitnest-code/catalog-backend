package az.fitnest.catalog.util;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class SearchTextTest {
    @Test
    void foldsAzerbaijaniLetters() {
        assertEquals("ismayil", SearchText.fold("İsmayıl"));
        assertEquals("ismayil", SearchText.fold("ISMAYIL"));
        assertEquals("sac", SearchText.fold("Saç"));
        assertEquals("desmal", SearchText.fold("Dəsmal"));
        assertEquals("gulsen ogun", SearchText.fold("Gülşən Öğün"));
    }

    @Test
    void normalizeTrimsCollapsesAndTruncates() {
        assertNull(SearchText.normalize("   "));
        assertNull(SearchText.normalize(null));
        assertEquals("a b", SearchText.normalize("  a   b "));
        assertEquals(100, SearchText.normalize("x".repeat(300)).length());
    }

    @Test
    void likePatternEscapesWildcards() {
        assertEquals("%50\\%\\_a\\\\b%", SearchText.likePattern("50%_A\\b"));
        assertNull(SearchText.likePattern(" "));
    }

    @Test
    void phoneDigitsNeedsThree() {
        assertNull(SearchText.phoneDigits("12"));
        assertEquals("994555", SearchText.phoneDigits("+994 55-5"));
    }
}
