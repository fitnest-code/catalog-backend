package az.fitnest.catalog.landing.dto;

/** One pin on the map of gyms or stores. */
public record LandingPlace(String id, String coverImageUrl, double latitude, double longitude) {
}
