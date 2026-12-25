package az.fitnest.catalog.landing.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

import java.util.List;

public record LandingGymDetail(
        @JsonUnwrapped LandingGymCard card,
        List<String> galleryImageUrls,
        /* General hours, or women's then men's without a label. Use workHoursByGender. */
        List<String> workHours,
        LandingWorkHours workHoursByGender,
        String description,
        List<String> amenities,
        String note,
        /* Per plan the gym admits, lowest first; empty when the gym has no services per plan. */
        List<LandingPlanServices> planServices
) {
}
