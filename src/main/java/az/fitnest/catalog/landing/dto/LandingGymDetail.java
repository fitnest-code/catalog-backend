package az.fitnest.catalog.landing.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

import java.util.List;

public record LandingGymDetail(
        @JsonUnwrapped LandingGymCard card,
        List<String> galleryImageUrls,
        List<String> workHours,
        List<String> accessMemberships,
        String description,
        List<String> amenities,
        String note
) {
}
