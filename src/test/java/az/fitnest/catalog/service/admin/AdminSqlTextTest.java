package az.fitnest.catalog.service.admin;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdminSqlTextTest {

    @Test
    void foldsAzerbaijaniLettersAndCase() {
        assertEquals("resad", AdminSqlText.foldJava("Rəşad"));
        assertEquals("iigcou", AdminSqlText.foldJava("İığçöü"));
    }

    @Test
    void escapesLikeWildcardsInTheTerm() {
        assertEquals("%a\\%b\\_c\\\\%", AdminSqlText.likePattern("A%b_c\\"));
    }

    @Test
    void foldsTheColumnWithTheSameLetters() {
        assertTrue(AdminSqlText.fold("c.name").startsWith("translate(lower(c.name), '"));
    }
}
