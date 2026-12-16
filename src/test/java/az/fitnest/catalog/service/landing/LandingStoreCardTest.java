package az.fitnest.catalog.service.landing;

import az.fitnest.catalog.dto.response.LandingStoreCardResponse;
import az.fitnest.catalog.dto.response.LandingStoreDiscountResponse;
import az.fitnest.catalog.model.entity.Address;
import az.fitnest.catalog.model.entity.Store;
import az.fitnest.catalog.model.entity.StoreDiscount;
import az.fitnest.catalog.repository.StoreRepository;
import az.fitnest.catalog.service.impl.LandingPublicServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LandingStoreCardTest {

    @Test
    void cardsSayWhichPackageGivesTheDiscountAndWhereTheStoreIs() {
        Address address = new Address();
        address.setLatitude(40.4);
        address.setLongitude(49.8);
        Store full = store(1L);
        full.setAddress(address);
        // One discount has no package: it stays in the plain list only.
        full.setDiscounts(Set.of(new StoreDiscount(4L, 20), new StoreDiscount(3L, 20), new StoreDiscount(null, 5)));
        StoreRepository repository = mock(StoreRepository.class);
        when(repository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(full, store(2L))));

        List<LandingStoreCardResponse> cards = new LandingPublicServiceImpl(
                null, null, null, repository, null, null, null, null, null, null).getHomeStores().items();

        assertEquals(
                List.of(new LandingStoreDiscountResponse(3L, 20), new LandingStoreDiscountResponse(4L, 20)),
                cards.get(0).packageDiscounts());
        assertEquals(List.of("5%", "20%"), cards.get(0).discounts());
        assertEquals(40.4, cards.get(0).latitude());
        assertEquals(49.8, cards.get(0).longitude());
        assertEquals(List.of(), cards.get(1).packageDiscounts());
        assertNull(cards.get(1).latitude());
    }

    private static Store store(Long id) {
        Store store = new Store();
        store.setId(id);
        store.setName("Store");
        return store;
    }
}
