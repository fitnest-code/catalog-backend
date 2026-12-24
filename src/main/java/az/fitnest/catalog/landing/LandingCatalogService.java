package az.fitnest.catalog.landing;

import az.fitnest.catalog.dto.response.MapPlaceResponse;
import az.fitnest.catalog.exception.ResourceNotFoundException;
import az.fitnest.catalog.landing.LandingCatalog.Entry;
import az.fitnest.catalog.landing.LandingCatalog.Listing;
import az.fitnest.catalog.landing.dto.LandingFilters;
import az.fitnest.catalog.landing.dto.LandingGymCard;
import az.fitnest.catalog.landing.dto.LandingGymDetail;
import az.fitnest.catalog.landing.dto.LandingLogos;
import az.fitnest.catalog.landing.dto.LandingPage;
import az.fitnest.catalog.landing.dto.LandingPlaces;
import az.fitnest.catalog.landing.dto.LandingStats;
import az.fitnest.catalog.landing.dto.LandingStoreCard;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;

/** Answers every website request from memory; nothing here reaches the database. */
@Service
public class LandingCatalogService {

    private static final int MAX_PAGE_SIZE = 500;

    private final LandingCache cache;

    LandingCatalogService(LandingCache cache, LandingCatalogLoader loader) {
        this.cache = cache;
        cache.register("catalog", loader::load);
    }

    LandingPage<LandingGymCard> gyms(LandingLanguage language, LandingQuery query, int page, int pageSize) {
        return page(gymList(language), query, page, pageSize);
    }

    LandingPlaces gymPlaces(LandingLanguage language, LandingQuery query) {
        return places(gymList(language), query);
    }

    LandingFilters gymFilters(LandingLanguage language) {
        return gymList(language).filters();
    }

    LandingGymDetail gym(LandingLanguage language, long gymId) {
        LandingGymDetail detail = catalog().byLanguage().get(language).details().get(gymId);
        if (detail == null) {
            throw new ResourceNotFoundException("GYM_NOT_FOUND", "error.gym_not_found");
        }
        return detail;
    }

    LandingLogos logos(int limit) {
        var logos = catalog().logos();
        return new LandingLogos(logos.subList(0, Math.clamp(limit, 0, logos.size())));
    }

    LandingPage<LandingStoreCard> stores(LandingQuery query, int page, int pageSize) {
        return page(catalog().stores(), query, page, pageSize);
    }

    LandingPlaces storePlaces(LandingQuery query) {
        return places(catalog().stores(), query);
    }

    LandingFilters storeFilters() {
        return catalog().stores().filters();
    }

    LandingStoreCard store(long storeId) {
        LandingStoreCard card = catalog().storesById().get(storeId);
        if (card == null) {
            throw new ResourceNotFoundException("STORE_NOT_FOUND", "error.store_not_found");
        }
        return card;
    }

    LandingStats stats() {
        return catalog().stats();
    }

    /** For the map of the apps: gyms, then stores, nobody's saved places marked. */
    public List<MapPlaceResponse> mapPlaces() {
        return catalog().mapPlaces();
    }

    boolean isPublicMedia(String fileId) {
        return catalog().mediaIds().contains(fileId);
    }

    private LandingCatalog catalog() {
        return cache.get("catalog");
    }

    private Listing<LandingGymCard> gymList(LandingLanguage language) {
        return catalog().byLanguage().get(language).gyms();
    }

    private static <T> LandingPage<T> page(Listing<T> list, LandingQuery query, int page, int pageSize) {
        var found = list.entries().stream().filter(query.filter()).map(Entry::card).toList();
        return LandingPage.of(found, page, pageSize, MAX_PAGE_SIZE);
    }

    private static LandingPlaces places(Listing<?> list, LandingQuery query) {
        return new LandingPlaces(list.entries().stream().filter(query.filter()).map(Entry::place)
                .filter(Objects::nonNull).toList());
    }
}
