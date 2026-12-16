package az.fitnest.catalog.landing;

import az.fitnest.catalog.exception.ResourceNotFoundException;
import az.fitnest.catalog.landing.LandingCatalog.GymEntry;
import az.fitnest.catalog.landing.dto.LandingGymCard;
import az.fitnest.catalog.landing.dto.LandingGymDetail;
import az.fitnest.catalog.landing.dto.LandingGymFilters;
import az.fitnest.catalog.landing.dto.LandingLogos;
import az.fitnest.catalog.landing.dto.LandingPage;
import az.fitnest.catalog.landing.dto.LandingStats;
import az.fitnest.catalog.landing.dto.LandingStoreCard;
import az.fitnest.catalog.service.landing.LandingMembershipSupport;
import az.fitnest.catalog.util.AzerbaijanLocations;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.function.Predicate;

/** Answers every website request from memory; nothing here reaches the database. */
@Service
@RequiredArgsConstructor
class LandingCatalogService {

    private static final int MAX_PAGE_SIZE = 500;
    private static final int MAX_FILTER_CHARS = 80;

    private final LandingCache cache;
    private final LandingCatalogLoader loader;

    LandingPage<LandingGymCard> gyms(LandingLanguage language, LandingGymQuery query, int page, int pageSize) {
        List<LandingGymCard> found = catalog().byLanguage().get(language).gyms().stream()
                .filter(matches(query))
                .map(GymEntry::card)
                .toList();
        return LandingPage.of(found, page, pageSize, MAX_PAGE_SIZE);
    }

    LandingGymDetail gym(LandingLanguage language, long gymId) {
        LandingGymDetail detail = catalog().byLanguage().get(language).details().get(gymId);
        if (detail == null) {
            throw new ResourceNotFoundException("GYM_NOT_FOUND", "error.gym_not_found");
        }
        return detail;
    }

    LandingGymFilters gymFilters(LandingLanguage language) {
        return catalog().byLanguage().get(language).filters();
    }

    LandingLogos logos(int limit) {
        var logos = catalog().logos();
        return new LandingLogos(logos.subList(0, Math.clamp(limit, 0, logos.size())));
    }

    LandingPage<LandingStoreCard> stores(int page, int pageSize) {
        return LandingPage.of(catalog().stores(), page, pageSize, MAX_PAGE_SIZE);
    }

    LandingStats stats() {
        return catalog().stats();
    }

    boolean isPublicMedia(String fileId) {
        return catalog().mediaIds().contains(fileId);
    }

    private LandingCatalog catalog() {
        return cache.get("catalog", loader::load);
    }

    static Predicate<GymEntry> matches(LandingGymQuery query) {
        Predicate<GymEntry> matches = gym -> true;
        String text = LandingText.fold(LandingText.clean(query.q(), MAX_FILTER_CHARS));
        if (!text.isEmpty()) {
            matches = matches.and(gym -> gym.searchText().contains(text));
        }
        String city = LandingText.clean(query.city(), MAX_FILTER_CHARS);
        if (city != null) {
            matches = matches.and(gym -> AzerbaijanLocations.matches(gym.card().city(), city));
        }
        String rayon = LandingText.clean(query.rayon(), MAX_FILTER_CHARS);
        if (rayon != null) {
            matches = matches.and(gym -> AzerbaijanLocations.matchesRayon(gym.card().rayon(), rayon));
        }
        String category = LandingText.fold(LandingText.clean(query.category(), MAX_FILTER_CHARS));
        if (!category.isEmpty()) {
            matches = matches.and(gym -> gym.card().categories().stream()
                    .anyMatch(item -> LandingText.fold(item.name()).equals(category)));
        }
        String tier = LandingMembershipSupport.normalizeTier(query.membership());
        if (tier != null) {
            matches = matches.and(gym -> tier.equals(gym.card().minEntryMembership()));
        }
        return matches;
    }
}
