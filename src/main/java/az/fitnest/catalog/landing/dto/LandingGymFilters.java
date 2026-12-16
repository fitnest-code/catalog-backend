package az.fitnest.catalog.landing.dto;

import java.util.List;
import java.util.Map;

public record LandingGymFilters(
        List<String> cities,
        Map<String, List<String>> rayonsByCity,
        List<String> categories,
        List<String> memberships
) {
}
