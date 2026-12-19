package az.fitnest.catalog.util;

import static az.fitnest.catalog.util.MembershipTier.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class MembershipTierTest {

    private static void is(MembershipTier expected, String... names) {
        for (String n : names) {
            assertEquals(Optional.of(expected), MembershipTier.fromName(n), n);
        }
    }

    @Test
    void recognisesAllLanguagesAndCases() {
        is(BRONZE, "Bronze", "BRONZE", "bronze", "Bürünc", "BÜRÜNC", "BURUNC", "Бронза", "БРОНЗА");
        is(SILVER, "Silver", "SILVER", "Gümüş", "GÜMÜŞ", "gumus", "Серебро", "СЕРЕБРО");
        is(GOLD, "Gold", "GOLD", "qızıl", "Qızıl", "QIZIL", "QIZIL", "Золото", "ЗОЛОТО");
        is(PLATINUM, "Platinum", "PLATINUM", "Platin", "PLATİN", "Платина", "ПЛАТИНА");
    }

    @Test
    void unknownIsEmptyAndRankZero() {
        assertTrue(MembershipTier.fromName(null).isEmpty());
        assertTrue(MembershipTier.fromName("  ").isEmpty());
        assertTrue(MembershipTier.fromName("Paket 7").isEmpty());
        assertEquals(0, MembershipTier.rankOf("Paket 7"));
        assertEquals(4, MembershipTier.rankOf("PLATİN"));
    }

    @Test
    void ranksAscend() {
        assertEquals(1, BRONZE.rank());
        assertEquals(2, SILVER.rank());
        assertEquals(3, GOLD.rank());
        assertEquals(4, PLATINUM.rank());
    }
}
