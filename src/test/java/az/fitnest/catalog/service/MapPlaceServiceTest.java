package az.fitnest.catalog.service;

import az.fitnest.catalog.dto.response.MapPlaceResponse;
import az.fitnest.catalog.dto.response.MapPlaceResponse.Kind;
import az.fitnest.catalog.landing.LandingCatalogService;
import az.fitnest.catalog.repository.SavedGymRepository;
import az.fitnest.catalog.repository.SavedStoreRepository;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MapPlaceServiceTest {

    @Test
    void marksOnlyWhatThisCustomerSavedAndKeepsGymAndStoreIdsApart() {
        LandingCatalogService catalog = mock(LandingCatalogService.class);
        SavedGymRepository gyms = mock(SavedGymRepository.class);
        SavedStoreRepository stores = mock(SavedStoreRepository.class);
        MapPlaceResponse gym5 = place(Kind.GYM, 5);
        MapPlaceResponse gym6 = place(Kind.GYM, 6);
        MapPlaceResponse store5 = place(Kind.STORE, 5);
        when(catalog.mapPlaces()).thenReturn(List.of(gym5, gym6, store5));
        when(gyms.findGymIdsByUserId(7L)).thenReturn(Set.of(5L));
        when(stores.findStoreIdsByUserId(7L)).thenReturn(Set.of(6L));
        MapPlaceService service = new MapPlaceService(catalog, gyms, stores);

        assertEquals(List.of(gym5.saved(), gym6, store5), service.places(7L).items());
        assertEquals(List.of(gym5, gym6, store5), service.places(8L).items());
    }

    private static MapPlaceResponse place(Kind kind, long id) {
        return new MapPlaceResponse(kind, id, "A", null, null, null, 40.4, 49.8, null, false, null, null, null, null, false, null, null);
    }
}
