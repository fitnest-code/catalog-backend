package az.fitnest.catalog.landing;

import az.fitnest.catalog.dto.response.GenderWorkHoursResponse;
import az.fitnest.catalog.model.entity.GymWorkHour;
import az.fitnest.catalog.model.enums.GymWorkHourPeriod;
import java.time.LocalTime;
import java.util.Set;
import az.fitnest.catalog.dto.response.MapPlaceResponse;
import az.fitnest.catalog.dto.response.MapPlaceResponse.Kind;
import az.fitnest.catalog.dto.v4.GymMembershipPolicyV4.Tier;
import az.fitnest.catalog.landing.LandingCatalog.Entry;
import az.fitnest.catalog.landing.dto.LandingGymCard;
import az.fitnest.catalog.landing.dto.LandingPlace;
import az.fitnest.catalog.landing.dto.LandingStoreCard;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.model.entity.Store;
import az.fitnest.catalog.service.homegym.HomeGymRuleService.HomeGymInfo;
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

    @Test
    void aMapPlaceHasTheAddressesAndTiersTheAppsUse() {
        Gym gym = new Gym();
        gym.setId(73L);
        gym.setRating(4.5);
        gym.setWorkHoursWoman(Set.of(new GymWorkHour(GymWorkHourPeriod.MONDAY, LocalTime.of(8, 0), LocalTime.of(22, 0))));
        gym.setCoverImageUrl("https://fitnest.az/api/media/11");
        LandingGymCard card = new LandingGymCard("73", "Ocean", "/landing/v1/media/11", "/landing/v1/media/22", List.of(),
                null, "Nizami 1", null, null, 40.4, 49.8, List.of(), "gold", List.of("gold", "platinum"));
        Entry<LandingGymCard> entry = new Entry<>("73", card, new LandingPlace("73", null, 40.4, 49.8), null, null,
                List.of(), List.of(), "");

        assertEquals(new MapPlaceResponse(Kind.GYM, 73, "Ocean", "https://fitnest.az/api/media/11", "22", "Nizami 1", 40.4, 49.8,
                        4.5, false, Tier.GOLD, Tier.PLATINUM, null, null, false,
                        null, new GenderWorkHoursResponse("Bazar ertəsi: 08:00 - 22:00", null)),
                LandingCatalogLoader.mapPlace(entry, gym, new HomeGymInfo(Tier.PLATINUM, List.of(Tier.PLATINUM), null)));
    }

    @Test
    void aStoreOnTheMapShowsItsHighestDiscountAndWorksWithoutPictures() {
        LandingStoreCard card = new LandingStoreCard(5L, "Evi", null, null, null, null, 40.4, 49.8, null, List.of(),
                List.of(new LandingStoreCard.PackageDiscount(1L, 10), new LandingStoreCard.PackageDiscount(4L, 25)), true,
                null, null, "https://evi.az");
        Entry<LandingStoreCard> entry = new Entry<>("5", card, new LandingPlace("5", null, 40.4, 49.8), null, null,
                List.of(), List.of(), "");

        assertEquals(new MapPlaceResponse(Kind.STORE, 5, "Evi", null, null, null, 40.4, 49.8, null, true, null, null, 25,
                "https://evi.az", false, null, null), LandingCatalogLoader.mapPlace(entry, new Store()));
    }
}
