package az.fitnest.catalog.service.admin;

import az.fitnest.catalog.exception.BadRequestException;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AdminGymEntryServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 18);

    @Test
    void statusWhitelist() {
        assertEquals("SUCCESSFUL", AdminGymEntryService.normalizeStatus(" successful "));
        assertNull(AdminGymEntryService.normalizeStatus(null));
        assertNull(AdminGymEntryService.normalizeStatus(""));
        assertThrows(BadRequestException.class, () -> AdminGymEntryService.normalizeStatus("x'; DROP"));
        var ok = AdminGymEntryService.filter(1, "SUCCESSFUL", null, null, null, null);
        assertTrue(ok.where().contains(AdminGymEntryService.SUCCESS));
        var bad = AdminGymEntryService.filter(1, "UNSUCCESSFUL", null, null, null, null);
        assertTrue(bad.where().contains("NOT " + AdminGymEntryService.SUCCESS));
    }

    @Test
    void sortWhitelistFallsBackToDateDesc() {
        assertEquals("h.scan_date DESC", AdminGymEntryService.orderBy(null));
        assertEquals("h.scan_date DESC", AdminGymEntryService.orderBy("1; DROP"));
        assertEquals("h.scan_date ASC", AdminGymEntryService.orderBy("date_asc"));
        assertTrue(AdminGymEntryService.orderBy("amount_asc").contains("ASC"));
    }

    @Test
    void trendWindowRule() {
        var r = AdminGymEntryService.trendWindow(TODAY.minusDays(6), TODAY, TODAY);
        assertEquals(TODAY.minusDays(6), r[0]);
        assertEquals(TODAY, r[1]);
        // 1-day range and >92-day range and no range: last 30 days
        for (var w : List.of(AdminGymEntryService.trendWindow(TODAY, TODAY, TODAY),
                AdminGymEntryService.trendWindow(TODAY.minusDays(92), TODAY, TODAY),
                AdminGymEntryService.trendWindow(null, null, TODAY))) {
            assertEquals(TODAY.minusDays(29), w[0]);
            assertEquals(TODAY, w[1]);
        }
        // exactly 92 days is accepted
        assertEquals(TODAY.minusDays(91), AdminGymEntryService.trendWindow(TODAY.minusDays(91), TODAY, TODAY)[0]);
    }

    @Test
    void digitsSearchAddsUserIdMatch() {
        assertEquals(123L, AdminGymEntryService.digitsUserId("123"));
        assertNull(AdminGymEntryService.digitsUserId("12a"));
        assertNull(AdminGymEntryService.digitsUserId("12345678901234567890")); // > 19 chars
        assertNull(AdminGymEntryService.digitsUserId("9999999999999999999")); // overflows Long
        var f = AdminGymEntryService.filter(1, null, null, null, 123L, List.of(5L));
        assertEquals(123L, f.params().get("userIdMatch"));
        assertEquals(List.of(5L), f.params().get("userIds"));
        assertTrue(f.where().stream().anyMatch(w -> w.contains("h.user_id = :userIdMatch OR h.user_id IN (:userIds)")));
        assertFalse(AdminGymEntryService.filter(1, null, null, null, null, List.of(5L)).params().containsKey("userIdMatch"));
    }

    @Test
    void overridesOnlyWithoutRange() {
        assertTrue(AdminGymEntryService.useOverrides(null, null));
        assertFalse(AdminGymEntryService.useOverrides(TODAY, TODAY));
    }

    @Test
    void rangeIsBoundAsHalfOpenInterval() {
        var f = AdminGymEntryService.filter(1, null, TODAY, TODAY, null, null);
        assertEquals(TODAY.atStartOfDay(), f.params().get("start"));
        assertEquals(TODAY.plusDays(1).atStartOfDay(), f.params().get("end"));
    }
}
