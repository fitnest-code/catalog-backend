package az.fitnest.catalog.landing.dto;

import java.util.List;

/** {@code photoUrl} is the first real photo; {@code coverImageUrl} is usually the logo. */
public record LandingGymCard(
        String gymId,
        String name,
        String coverImageUrl,
        String photoUrl,
        String location,
        String city,
        String rayon,
        Double latitude,
        Double longitude,
        List<LandingCategory> categories,
        String minEntryMembership
) {
}
