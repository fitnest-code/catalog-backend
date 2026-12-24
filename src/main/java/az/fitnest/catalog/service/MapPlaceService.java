package az.fitnest.catalog.service;

import az.fitnest.catalog.dto.response.MapPlaceResponse;
import az.fitnest.catalog.dto.response.MapPlaceResponse.Kind;
import az.fitnest.catalog.dto.response.MapPlacesResponse;
import az.fitnest.catalog.landing.LandingCatalogService;
import az.fitnest.catalog.repository.SavedGymRepository;
import az.fitnest.catalog.repository.SavedStoreRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Set;

/** The places come from memory, as on the website; only what this customer saved is read from the database. */
@Service
@RequiredArgsConstructor
public class MapPlaceService {
    private final LandingCatalogService catalog;
    private final SavedGymRepository savedGymRepository;
    private final SavedStoreRepository savedStoreRepository;

    public MapPlacesResponse places(Long userId) {
        Set<Long> gyms = savedGymRepository.findGymIdsByUserId(userId);
        Set<Long> stores = savedStoreRepository.findStoreIdsByUserId(userId);
        return new MapPlacesResponse(catalog.mapPlaces().stream()
                .map(place -> (place.kind() == Kind.GYM ? gyms : stores).contains(place.id()) ? place.saved() : place)
                .toList());
    }
}
