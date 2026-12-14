package az.fitnest.catalog.service;

import static az.fitnest.catalog.service.category.CategoryTestFixtures.GYM_ID;
import static az.fitnest.catalog.service.category.CategoryTestFixtures.GYM_MAIN;
import static az.fitnest.catalog.service.category.CategoryTestFixtures.GYM_MAIN_2;
import static az.fitnest.catalog.service.category.CategoryTestFixtures.GYM_SUB;
import static az.fitnest.catalog.service.category.CategoryTestFixtures.category;
import static az.fitnest.catalog.service.category.CategoryTestFixtures.gym;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import az.fitnest.catalog.client.OrderServiceGrpcClient;
import az.fitnest.catalog.dto.response.GymEntranceEligibilityResponse;
import az.fitnest.catalog.dto.v5.GymEntranceEligibilityRequestV5;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.model.entity.GymEntranceHistory;
import az.fitnest.catalog.repository.GymEntranceHistoryRepository;
import az.fitnest.catalog.repository.GymRepository;
import az.fitnest.catalog.service.category.CategoryEntryPriceResolver;
import az.fitnest.catalog.service.category.GymCategoryOfferingsService;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class GymEntranceV5ServiceTest {

    private GymEntranceService classic;
    private GymRepository gymRepository;
    private GymCategoryOfferingsService offerings;
    private GymEntranceV5Service service;
    private final OrderServiceGrpcClient orderClient = mock(OrderServiceGrpcClient.class);
    private final GymEntranceHistoryRepository history = mock(GymEntranceHistoryRepository.class);

    @BeforeEach
    void setUp() {
        classic = mock(GymEntranceService.class);
        gymRepository = mock(GymRepository.class);
        offerings = mock(GymCategoryOfferingsService.class);
        // Real resolver: validateCategory only touches the static owned-category checks, no repos needed.
        CategoryEntryPriceResolver resolver = new CategoryEntryPriceResolver(null, null, null);
        service = new GymEntranceV5Service(classic, gymRepository, offerings, resolver, orderClient, history);
    }

    @Test
    void eligibilityReturnsChipsAndRequiresSelectionWhenSubsExist() {
        var crossfit = category(GYM_SUB, "Crossfit");
        crossfit.setIconUrl("/api/v1/media/stream/9");
        Gym gym = gym(List.of(category(GYM_MAIN, "Fitness")), List.of(crossfit), true);
        when(orderClient.getActiveSubscription(1L)).thenReturn(
                az.fitnest.order.grpc.ActiveSubscriptionResponse.newBuilder().setPackageId(3L).build());
        when(offerings.categoryAccess(gym, 3L)).thenReturn(java.util.Map.of(
                GYM_MAIN, new GymCategoryOfferingsService.Access(true, "Bronze"),
                GYM_SUB, new GymCategoryOfferingsService.Access(false, "Platinum")));
        when(history.findFirstByUserIdAndGymIdAndStatusInAndCategoryIdIsNotNullOrderByScanDateDesc(
                1L, GYM_ID, List.of("ELIGIBLE", "Uğurlu")))
                .thenReturn(Optional.of(GymEntranceHistory.builder().categoryId(GYM_MAIN).build()));
        when(classic.checkGymEntranceEligibility(org.mockito.ArgumentMatchers.any()))
                .thenReturn(GymEntranceEligibilityResponse.builder().allowed(true).build());
        when(gymRepository.findWithDetailsById(GYM_ID)).thenReturn(Optional.of(gym));
        when(offerings.localizedCategoryName(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenAnswer(inv -> ((az.fitnest.catalog.model.entity.Category) inv.getArgument(0)).getName());

        var response = service.checkEligibility(1L, new GymEntranceEligibilityRequestV5(GYM_ID, null));

        assertTrue(response.eligible());
        assertTrue(response.categorySelectionRequired());
        assertEquals(2, response.categories().size());
        assertEquals(GYM_MAIN, response.categories().get(0).categoryId());
        assertEquals("MAIN", response.categories().get(0).role());
        assertEquals(GYM_SUB, response.categories().get(1).categoryId());
        assertEquals("SUB", response.categories().get(1).role());
        assertEquals("Test gym", response.gymName());
        assertTrue(response.categories().get(0).included());
        assertTrue(response.categories().get(0).lastSelected());
        assertEquals("/api/v1/media/stream/9", response.categories().get(1).iconUrl());
        assertFalse(response.categories().get(1).included());
        assertEquals("Platinum", response.categories().get(1).minPackageName());
        assertFalse(response.categories().get(1).lastSelected());
    }

    @Test
    void ineligibleUserGetsTheCodeAndNoPackageHints() throws Exception {
        Gym gym = gym(List.of(category(GYM_MAIN, "Fitness")), List.of(), false);
        var base = GymEntranceEligibilityResponse.builder().allowed(false)
                .reason("Aktiv abunəliyiniz yoxdur").reasonCode("NO_ACTIVE_SUBSCRIPTION").build();
        when(classic.checkGymEntranceEligibility(1L)).thenReturn(base);
        when(gymRepository.findWithDetailsById(GYM_ID)).thenReturn(Optional.of(gym));
        when(offerings.categoryAccess(gym, null)).thenReturn(java.util.Map.of(
                GYM_MAIN, new GymCategoryOfferingsService.Access(null, "Bronze")));

        var response = service.checkEligibility(1L, new GymEntranceEligibilityRequestV5(GYM_ID, null));

        assertEquals("NO_ACTIVE_SUBSCRIPTION", response.reasonCode());
        org.junit.jupiter.api.Assertions.assertNull(response.categories().get(0).included());
        // v1 returns the base record directly: its JSON must not change.
        assertFalse(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(base).contains("reasonCode"));
    }

    @Test
    void validateCategoryThrowsWhenRequiredAndMissing() {
        Gym gym = gym(List.of(category(GYM_MAIN, "Fitness")), List.of(category(GYM_SUB, "Crossfit")), true);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.validateCategory(gym, null));
        assertEquals("CATEGORY_ID_REQUIRED", ex.getReason());
    }

    @Test
    void validateCategoryThrowsForTwoMainsWithoutSelection() {
        Gym gym = gym(List.of(category(GYM_MAIN, "Fitness"), category(GYM_MAIN_2, "Yoga")), List.of(), false);

        assertThrows(ResponseStatusException.class, () -> service.validateCategory(gym, null));
    }

    @Test
    void validateCategoryAllowsMissingCategoryOnMainOnlyGym() {
        Gym gym = gym(List.of(category(GYM_MAIN, "Fitness")), List.of(), false);

        assertDoesNotThrow(() -> service.validateCategory(gym, null));
        assertFalse(GymCategoryOfferingsService.categorySelectionRequired(gym));
    }

    @Test
    void validateCategoryRejectsCategoryNotOnGym() {
        Gym gym = gym(List.of(category(GYM_MAIN, "Fitness")), List.of(category(GYM_SUB, "Crossfit")), true);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.validateCategory(gym, 999L));
        assertEquals("CATEGORY_NOT_ON_GYM", ex.getReason());
    }
}
