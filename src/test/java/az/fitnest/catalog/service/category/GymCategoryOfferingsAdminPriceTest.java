package az.fitnest.catalog.service.category;

import static az.fitnest.catalog.service.category.CategoryTestFixtures.BRONZE;
import static az.fitnest.catalog.service.category.CategoryTestFixtures.GYM_ID;
import static az.fitnest.catalog.service.category.CategoryTestFixtures.GYM_MAIN;
import static az.fitnest.catalog.service.category.CategoryTestFixtures.GYM_SUB;
import static az.fitnest.catalog.service.category.CategoryTestFixtures.category;
import static az.fitnest.catalog.service.category.CategoryTestFixtures.gym;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import az.fitnest.catalog.dto.v5.GymCategoryPriceRequestV5;
import az.fitnest.catalog.model.entity.GymCategoryPackagePrice;
import az.fitnest.catalog.repository.GymCategoryPackagePriceRepository;
import az.fitnest.catalog.repository.GymRepository;
import az.fitnest.catalog.service.admin.AdminGymAccess;
import az.fitnest.catalog.service.homegym.HomeGymRuleService;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.springframework.test.util.ReflectionTestUtils;

class GymCategoryOfferingsAdminPriceTest {

    private static final LocalDate MONTH = LocalDate.now(HomeGymRuleService.BAKU).withDayOfMonth(1);

    private final GymCategoryPackagePriceRepository prices = mock(GymCategoryPackagePriceRepository.class);
    private final AdminGymAccess access = mock(AdminGymAccess.class);
    private final HomeGymRuleService rules = mock(HomeGymRuleService.class);
    private GymCategoryOfferingsAdminService service;

    @BeforeEach
    void setUp() {
        service = mock(GymCategoryOfferingsAdminService.class, Answers.CALLS_REAL_METHODS);
        var gyms = mock(GymRepository.class);
        var gym = gym(List.of(category(GYM_MAIN, "Fitness")), List.of(category(GYM_SUB, "Hamam")), true);
        when(gyms.findById(GYM_ID)).thenReturn(Optional.of(gym));
        when(gyms.findWithDetailsById(GYM_ID)).thenReturn(Optional.of(gym));
        ReflectionTestUtils.setField(service, "gymRepository", gyms);
        ReflectionTestUtils.setField(service, "adminGymAccess", access);
        when(access.isPlatformAdmin()).thenReturn(true);
        ReflectionTestUtils.setField(service, "categoryPrices", prices);
        ReflectionTestUtils.setField(service, "ruleService", rules);
        when(rules.packageContext(BRONZE))
                .thenReturn(new HomeGymRuleService.PackageContext(BRONZE, "Bronze", 1, List.of(BRONZE)));
        when(rules.supportsPackage(any(), any())).thenReturn(true);
        when(prices.save(any())).thenAnswer(a -> a.getArgument(0));
    }

    private static GymCategoryPackagePrice row(double price, LocalDate from) {
        return GymCategoryPackagePrice.builder()
                .categoryId(GYM_SUB).packageId(BRONZE).singlePrice(price).effectiveFrom(from).build();
    }

    @Test
    void changedPriceAppliesThisMonthAndDropsPlannedOnes() {
        var current = row(10, MONTH);
        var planned = row(15, MONTH.plusMonths(1));
        when(prices.findByGymIdAndCategoryIdOrderByPackageIdAscEffectiveFromDesc(GYM_ID, GYM_SUB))
                .thenReturn(List.of(planned, current));

        var saved = service.upsertPrice(GYM_ID, GYM_SUB, new GymCategoryPriceRequestV5(BRONZE, 12.0, null, null));

        assertEquals(12.0, saved.singlePrice());
        assertEquals(MONTH, saved.effectiveFrom());
        assertEquals(12.0, current.getSinglePrice());
        verify(prices).deleteAll(List.of(planned));
    }

    @Test
    void gymStaffCannotChangeThisMonthsPrice() {
        when(access.isPlatformAdmin()).thenReturn(false);
        var current = row(10, MONTH);
        when(prices.findByGymIdAndCategoryIdOrderByPackageIdAscEffectiveFromDesc(GYM_ID, GYM_SUB))
                .thenReturn(List.of(current));

        var saved = service.upsertPrice(GYM_ID, GYM_SUB, new GymCategoryPriceRequestV5(BRONZE, 99.0, null, MONTH));

        assertEquals(MONTH.plusMonths(1), saved.effectiveFrom());
        assertEquals(10.0, current.getSinglePrice());

        // A first price for the package waits too: it would replace the lower package's price at once.
        when(prices.findByGymIdAndCategoryIdOrderByPackageIdAscEffectiveFromDesc(GYM_ID, GYM_SUB)).thenReturn(List.of());
        assertEquals(MONTH.plusMonths(1), service.upsertPrice(GYM_ID, GYM_SUB,
                new GymCategoryPriceRequestV5(BRONZE, 99.0, null, null)).effectiveFrom());
    }

    @Test
    void emptyPriceIsSavedAndClosesTheCategory() {
        when(prices.findByGymIdAndCategoryIdOrderByPackageIdAscEffectiveFromDesc(GYM_ID, GYM_SUB))
                .thenReturn(List.of(row(10, MONTH)));

        assertNull(service.upsertPrice(GYM_ID, GYM_SUB, new GymCategoryPriceRequestV5(BRONZE, null, null, null))
                .singlePrice());
    }

    @Test
    void negativePriceAndUnsoldPackageAreRefused() {
        assertThrows(RuntimeException.class,
                () -> service.upsertPrice(GYM_ID, GYM_SUB, new GymCategoryPriceRequestV5(BRONZE, -1.0, null, null)));
        when(rules.supportsPackage(any(), any())).thenReturn(false);
        assertThrows(RuntimeException.class,
                () -> service.upsertPrice(GYM_ID, GYM_SUB, new GymCategoryPriceRequestV5(BRONZE, 5.0, null, null)));
        verify(prices, never()).save(any());
    }
}
