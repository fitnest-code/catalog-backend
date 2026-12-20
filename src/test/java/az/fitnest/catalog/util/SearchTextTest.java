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

    @Test
    void sqlFoldMapsCapitalDottedIBeforeLower() {
        String sql = SearchText.sqlFold("g.name");
        assertTrue(sql.contains("replace(coalesce(g.name,''), 'İ', 'i')"));
        assertTrue(sql.contains("translate(lower("));
    }

    @Test
    void containsFoldedMatchesAzerbaijaniLetters() {
        assertTrue(SearchText.containsFolded("İSBO fitness ACADEMY", SearchText.fold("İsb")));
        assertTrue(SearchText.containsFolded("İSBO fitness ACADEMY", SearchText.fold("isb")));
        assertTrue(SearchText.containsFolded("İsbo fitness", SearchText.fold("ISBO")));
    }
}
