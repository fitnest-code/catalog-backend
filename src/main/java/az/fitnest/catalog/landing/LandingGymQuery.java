package az.fitnest.catalog.landing;

/** What a visitor typed or picked in the gym list. Every part is optional. */
public record LandingGymQuery(
        String q,
        String city,
        String rayon,
        String category,
        String membership
) {
}
