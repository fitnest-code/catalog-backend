package az.fitnest.catalog.landing;

import az.fitnest.catalog.landing.LandingCatalog.Entry;
import az.fitnest.catalog.service.landing.LandingMembershipSupport;
import az.fitnest.catalog.util.AzerbaijanLocations;

import java.util.function.Predicate;

/** What a visitor typed or picked above a list. Every part is optional. */
public record LandingQuery(
        String q,
        String city,
        String rayon,
        String category,
        String membership
) {
    private static final int MAX_CHARS = 80;

    Predicate<Entry<?>> filter() {
        Predicate<Entry<?>> matches = entry -> true;
        String text = folded(q);
        if (!text.isEmpty()) {
            matches = matches.and(entry -> entry.searchText().contains(text));
        }
        String wantedCity = LandingText.clean(city, MAX_CHARS);
        if (wantedCity != null) {
            matches = matches.and(entry -> AzerbaijanLocations.matches(entry.city(), wantedCity));
        }
        String wantedRayon = LandingText.clean(rayon, MAX_CHARS);
        if (wantedRayon != null) {
            matches = matches.and(entry -> AzerbaijanLocations.matchesRayon(entry.rayon(), wantedRayon));
        }
        String wantedCategory = folded(category);
        if (!wantedCategory.isEmpty()) {
            matches = matches.and(entry -> entry.categories().stream()
                    .anyMatch(name -> LandingText.fold(name).equals(wantedCategory)));
        }
        String tier = LandingMembershipSupport.normalizeTier(membership);
        if (tier != null) {
            matches = matches.and(entry -> entry.memberships().contains(tier));
        }
        return matches;
    }

    private static String folded(String value) {
        return LandingText.fold(LandingText.clean(value, MAX_CHARS));
    }
}
