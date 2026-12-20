package az.fitnest.catalog.landing;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LandingCatalogLoaderTest {

    private static final List<String> ALL = List.of("bronze", "silver", "gold", "platinum");

    @Test
    void aPlanWithoutItsOwnServicesGetsTheNearestLowerPlans() {
        var plans = LandingCatalogLoader.planServices(ALL, Map.of(
                "bronze", List.of("Fitness"),
                "gold", List.of("Fitness", "Hovuz")));

        assertEquals(List.of(
                Map.entry("bronze", List.of("Fitness")),
                Map.entry("silver", List.of("Fitness")),
                Map.entry("gold", List.of("Fitness", "Hovuz")),
                Map.entry("platinum", List.of("Fitness", "Hovuz"))), plans);
    }

    @Test
    void onlyAdmittedPlansAndNothingWhenTheGymListsNoServices() {
        assertEquals(List.of(Map.entry("gold", List.of("Spa")), Map.entry("platinum", List.of("Spa"))),
                LandingCatalogLoader.planServices(List.of("gold", "platinum"), Map.of("gold", List.of("Spa"))));
        assertEquals(List.of(), LandingCatalogLoader.planServices(ALL, Map.of("bronze", List.<String>of())));
        assertEquals(List.of(), LandingCatalogLoader.planServices(ALL, Map.<String, List<String>>of()));
    }
}
