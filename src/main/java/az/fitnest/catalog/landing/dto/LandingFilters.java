package az.fitnest.catalog.landing.dto;

import java.util.List;
import java.util.Map;

/** What can be picked above a list: only values that some gym or store really has, plus all districts of Bakı. */
public record LandingFilters(
        List<String> cities,
        Map<String, List<String>> rayonsByCity,
        List<String> categories,
        List<String> memberships
) {
}
