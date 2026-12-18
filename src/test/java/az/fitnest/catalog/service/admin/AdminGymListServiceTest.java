package az.fitnest.catalog.service.admin;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdminGymListServiceTest {

    @Test
    void draftsAreAlwaysExcluded() {
        var f = AdminGymListService.filter(null, null, null);
        assertEquals("g.status <> 'DRAFT'", f.where().get(0));
        assertEquals(1, f.where().size());
        assertTrue(f.params().isEmpty());
    }

    @Test
    void statusIsBoundOnlyWhenKnown() {
        var f = AdminGymListService.filter(null, "inactive", null);
        assertTrue(f.where().contains("g.status = :status"));
        assertEquals("INACTIVE", f.params().get("status"));
        // DRAFT cannot be requested through the status filter
        assertFalse(AdminGymListService.filter(null, "DRAFT", null).params().containsKey("status"));
    }

    @Test
    void staffScopeBindsTheUserId() {
        var f = AdminGymListService.filter(null, null, 42L);
        assertTrue(f.where().stream().anyMatch(w -> w.contains(":uid")));
        assertEquals(42L, f.params().get("uid"));
    }

    @Test
    void searchIsBoundNotConcatenated() {
        var f = AdminGymListService.filter("x'; DROP", null, null);
        assertTrue(f.params().containsKey("q"));
        assertFalse(f.where().stream().anyMatch(w -> w.contains("DROP")));
    }

    @Test
    void unknownSortFallsBackToNewest() {
        assertEquals("g.created_date DESC NULLS LAST", AdminGymListService.orderBy("bogus; DROP"));
        assertEquals("g.created_date DESC NULLS LAST", AdminGymListService.orderBy(null));
        assertEquals("g.created_date ASC NULLS LAST", AdminGymListService.orderBy("oldest"));
    }
}
