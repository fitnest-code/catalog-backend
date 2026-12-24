package az.fitnest.catalog.service;

import az.fitnest.catalog.model.entity.Category;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.service.category.CategoryEntryPriceResolver;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.Set;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GymEntranceV4ServiceTest {

    @Test
    void zonesWithTheirOwnPriceCannotEnterAtTheMainPrice() {
        var main = new Category();
        main.setId(1L);
        var sub = new Category();
        sub.setId(2L);
        var gym = new Gym();
        gym.setMainCategories(Set.of(main));
        gym.setSubCategories(Set.of(sub));
        var checkIn = mock(PrimaryGymCheckIn.class);
        when(checkIn.validatedGym(any(), any(), any(), any(), any(), anyBoolean())).thenReturn(gym);
        var service = new GymEntranceV4Service(checkIn);

        for (Long zone : List.of(2L, CategoryEntryPriceResolver.ALL_SERVICES_ID)) {
            var refused = assertThrows(ResponseStatusException.class, () -> service.scan(scan(zone), true));
            assertEquals("CATEGORY_REQUIRES_ENTRANCE_SCAN", refused.getReason());
        }
        verify(checkIn, never()).post(any(), any(), any());

        service.scan(scan(1L), true);
        service.scan(scan(null), false);
        verify(checkIn, org.mockito.Mockito.times(2)).post(any(), any(), any());
    }

    private static GymEntranceV4Service.Scan scan(Long categoryId) {
        return new GymEntranceV4Service.Scan(5L, "qr", 40.0, 49.0, "r", false, categoryId);
    }
}
