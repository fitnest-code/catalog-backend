package az.fitnest.catalog.landing;

import az.fitnest.catalog.landing.dto.LandingFilters;
import az.fitnest.catalog.dto.response.MapPlaceResponse;
import az.fitnest.catalog.landing.dto.LandingGymCard;
import az.fitnest.catalog.landing.dto.LandingGymDetail;
import az.fitnest.catalog.landing.dto.LandingLogo;
import az.fitnest.catalog.landing.dto.LandingPlace;
import az.fitnest.catalog.landing.dto.LandingStats;
import az.fitnest.catalog.landing.dto.LandingStoreCard;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Everything the website shows from this service, read in one go and never changed afterwards. */
record LandingCatalog(
        Map<LandingLanguage, Localized> byLanguage,
        Listing<LandingStoreCard> stores,
        Map<Long, LandingStoreCard> storesById,
        List<LandingLogo> logos,
        LandingStats stats,
        List<MapPlaceResponse> mapPlaces,
        Set<String> mediaIds
) {

    record Localized(Listing<LandingGymCard> gyms, Map<Long, LandingGymDetail> details) {
    }

    /** A list of the website with what it can be filtered by. */
    record Listing<T>(List<Entry<T>> entries, LandingFilters filters) {
    }

    /**
     * A card with everything the filters and the map need. {@code memberships} are the ones it is found by,
     * {@code searchText} and {@code foldedCategories} are already folded, see {@link LandingText#fold}; {@code place}
     * is null without coordinates.
     */
    record Entry<T>(String id, T card, LandingPlace place, String city, String rayon, List<String> categories,
                    List<String> foldedCategories, List<String> memberships, String searchText) {

        Entry(String id, T card, LandingPlace place, String city, String rayon, List<String> categories,
              List<String> memberships, String searchText) {
            this(id, card, place, city, rayon, categories, categories.stream().map(LandingText::fold).toList(),
                    memberships, searchText);
        }
    }
}
