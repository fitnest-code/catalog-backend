package az.fitnest.catalog.landing;

import az.fitnest.catalog.exception.ResourceNotFoundException;
import az.fitnest.catalog.landing.LandingCatalog.Entry;
import az.fitnest.catalog.landing.LandingCatalog.Listing;
import az.fitnest.catalog.landing.LandingCatalog.Localized;
import az.fitnest.catalog.landing.dto.LandingCategory;
import az.fitnest.catalog.landing.dto.LandingGymCard;
import az.fitnest.catalog.landing.dto.LandingGymDetail;
import az.fitnest.catalog.landing.dto.LandingPage;
import az.fitnest.catalog.landing.dto.LandingPlace;
import az.fitnest.catalog.landing.dto.LandingStoreCard;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LandingCatalogServiceTest {

    private static final Entry<LandingGymCard> GYM_1 = gym("1", "Gənclik Fitness", "Bakı", "Nərimanov", "Yoga", "bronze");
    private static final Entry<LandingGymCard> GYM_2 = gym("2", "Iron", "Bakı", "Yasamal", "Üzgüçülük", "gold");
    private static final Entry<LandingGymCard> GYM_3 = gym("3", "Ocean", "Sumqayıt", null, "Yoga", "gold");

    private static final Entry<LandingStoreCard> STORE = new Entry<>("9",
            new LandingStoreCard(9L, "Protein Evi", null, "Bakı", "Xətai", null, null, null, "Qida", List.of(), List.of(),
                    false, null, null, null),
            null, "Bakı", "Xətai", List.of("Qida"), List.of("silver", "gold"), "protein evi");

    private final LandingCatalogLoader loader = mock(LandingCatalogLoader.class);
    private final LandingCache cache = new LandingCache();
    private final LandingCatalogService service = new LandingCatalogService(cache, loader);

    LandingCatalogServiceTest() {
        Localized az = new Localized(new Listing<>(List.of(GYM_1, GYM_2, GYM_3), null),
                Map.of(1L, new LandingGymDetail(GYM_1.card(), List.of(), List.of(), null, null, List.of(), null, List.of())));
        when(loader.load()).thenReturn(
                new LandingCatalog(Map.of(LandingLanguage.AZ, az), new Listing<>(List.of(STORE), null), Map.of(9L, STORE.card()), List.of(), null, List.of(), Set.of("77")));
        cache.refreshStale();
    }

    @Test
    void findsGymsWithAnyFilterAndWithoutAzerbaijaniLetters() {
        assertEquals("1", ids("genclik", null, null, null, null));
        assertEquals("1", ids("  GƏNCLİK ", null, null, null, null));
        assertEquals("1,2", ids(null, "Bakı", null, null, null));
        assertEquals("2", ids(null, "Baku", "Yasamal", null, null));
        assertEquals("1,3", ids(null, null, null, "yoga", null));
        assertEquals("2", ids(null, null, null, " ÜZGÜÇÜLÜK ", null));
        assertEquals("2,3", ids(null, null, null, null, "Gold"));
        assertEquals("", ids("iron", "Sumqayıt", null, null, null));
        assertEquals("1,2,3", ids(" ", "", null, " ", "no-such-tier"));
    }

    @Test
    void pagesNeverFailOnStrangeNumbers() {
        LandingPage<LandingGymCard> second = page(2, 2);
        assertEquals(List.of(GYM_3.card()), second.items());
        assertEquals(3, second.total());
        assertEquals(2, page(Integer.MAX_VALUE, 2).page());
        assertEquals(second.items(), page(Integer.MAX_VALUE, 2).items());
        assertEquals(1, service.stores(new LandingQuery("yoxdur", null, null, null, null), 7, 12).page());
        assertEquals(1, page(-5, -5).items().size());
        assertEquals(500, page(1, Integer.MAX_VALUE).pageSize());
    }

    @Test
    void onlyKnownGymsAndPicturesAreReachable() {
        assertEquals("1", service.gym(LandingLanguage.AZ, 1).card().gymId());
        assertThrows(ResourceNotFoundException.class, () -> service.gym(LandingLanguage.AZ, 999));
        assertTrue(service.isPublicMedia("77"));
        assertFalse(service.isPublicMedia("78"));
    }

    @Test
    void storesUseTheSameFilters() {
        assertEquals(1, stores("PROTEİN", "Bakı", "gold"));
        assertEquals(0, stores(null, null, "bronze"));
        assertEquals(0, stores(null, "Gəncə", null));
        assertEquals("Protein Evi", service.store(9).name());
        assertThrows(ResourceNotFoundException.class, () -> service.store(10));
    }

    @Test
    void mapHasEveryMatchThatHasCoordinates() {
        LandingQuery gold = new LandingQuery(null, null, null, null, "gold");
        assertEquals(List.of("2", "3"), service.gymPlaces(LandingLanguage.AZ, gold).items().stream()
                .map(LandingPlace::id).toList());
        assertEquals(List.of(), service.storePlaces(gold).items());
    }

    private int stores(String q, String city, String membership) {
        return service.stores(new LandingQuery(q, city, null, null, membership), 1, 12).total();
    }

    private LandingPage<LandingGymCard> page(int page, int size) {
        return service.gyms(LandingLanguage.AZ, new LandingQuery(null, null, null, null, null), page, size);
    }

    private String ids(String q, String city, String rayon, String category, String membership) {
        return String.join(",", service.gyms(LandingLanguage.AZ,
                        new LandingQuery(q, city, rayon, category, membership), 1, 50)
                .items().stream().map(LandingGymCard::gymId).toList());
    }

    private static Entry<LandingGymCard> gym(String id, String name, String city, String rayon, String category, String tier) {
        return new Entry<>(id,
                new LandingGymCard(id, name, null, null, List.of(), null, null, city, rayon, null, null,
                        List.of(new LandingCategory(category, null)), tier, List.of(tier)),
                new LandingPlace(id, null, 40.4, 49.8), city, rayon, List.of(category), List.of(tier),
                LandingText.fold(name));
    }
}
