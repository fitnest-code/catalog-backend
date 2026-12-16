package az.fitnest.catalog.landing;

import az.fitnest.catalog.landing.dto.LandingGymCard;
import az.fitnest.catalog.landing.dto.LandingGymDetail;
import az.fitnest.catalog.landing.dto.LandingGymFilters;
import az.fitnest.catalog.landing.dto.LandingLogo;
import az.fitnest.catalog.landing.dto.LandingStats;
import az.fitnest.catalog.landing.dto.LandingStoreCard;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Everything the website shows from this service, read in one go and never changed afterwards. */
record LandingCatalog(
        Map<LandingLanguage, Localized> byLanguage,
        List<LandingStoreCard> stores,
        List<LandingLogo> logos,
        LandingStats stats,
        Set<String> mediaIds
) {

    record Localized(List<GymEntry> gyms, Map<Long, LandingGymDetail> details, LandingGymFilters filters) {
    }

    /** {@code searchText} is already folded, see {@link LandingText#fold}. */
    record GymEntry(LandingGymCard card, String searchText) {
    }
}
