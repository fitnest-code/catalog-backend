package az.fitnest.catalog.landing.dto;

import java.util.List;

/**
 * {@code photoUrls} are the first real photos, {@code photoUrl} is one of them; {@code coverImageUrl} is usually the logo.
 * {@code summary} is the start of the description, enough for a card; {@code accessMemberships} is lowest first.
 */
public record LandingGymCard(
        String gymId,
        String name,
        String coverImageUrl,
        String photoUrl,
        List<String> photoUrls,
        String summary,
        String location,
        String city,
        String rayon,
        Double latitude,
        Double longitude,
        List<LandingCategory> categories,
        String minEntryMembership,
        List<String> accessMemberships
) {
}
