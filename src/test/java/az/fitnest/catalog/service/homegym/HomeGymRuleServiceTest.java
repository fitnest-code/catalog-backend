package az.fitnest.catalog.service.homegym;

import az.fitnest.catalog.client.OrderServiceGrpcClient;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.model.entity.GymPackagePrice;
import az.fitnest.catalog.model.entity.GymSubscription;
import az.fitnest.catalog.model.entity.GymTimeSlotRule;
import az.fitnest.catalog.repository.GymPackagePriceRepository;
import az.fitnest.catalog.repository.GymTimeSlotRuleRepository;
import az.fitnest.order.grpc.SubscriptionPackageInfo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * R1/R14/R15/R17/R18 catalogue rules: package hierarchy, master/package eligibility, the
 * check-in resolution (window, tier, price snapshot) and the displayed available hours.
 */
class HomeGymRuleServiceTest {

    private static final Long GYM_ID = 70L;
    private static final Long BRONZE = 1201L;
    private static final Long SILVER = 1202L;
    private static final Long GOLD = 1203L;
    private static final Long PLATINUM = 1204L;
    private static final LocalDate TODAY = LocalDate.of(2026, 10, 19);
    private static final LocalDateTime NOW = TODAY.atTime(12, 0);

    private GymPackagePriceRepository packagePriceRepository;
    private GymTimeSlotRuleRepository timeSlotRuleRepository;
    private OrderServiceGrpcClient orderServiceGrpcClient;
    private HomeGymRuleService service;
    private az.fitnest.catalog.repository.GymMembershipPolicyV4Repository membershipPolicies;

    @BeforeEach
    void setUp() throws Exception {
        packagePriceRepository = mock(GymPackagePriceRepository.class);
        timeSlotRuleRepository = mock(GymTimeSlotRuleRepository.class);
        orderServiceGrpcClient = mock(OrderServiceGrpcClient.class);
        membershipPolicies =
                mock(az.fitnest.catalog.repository.GymMembershipPolicyV4Repository.class);
        service = new HomeGymRuleService(packagePriceRepository, timeSlotRuleRepository,
                new az.fitnest.catalog.service.PackageDirectory(orderServiceGrpcClient), membershipPolicies);
        when(orderServiceGrpcClient.getGymPlans()).thenReturn(List.of(
                plan(BRONZE, "Bronze"), plan(SILVER, "Silver"),
                plan(GOLD, "Gold"), plan(PLATINUM, "Platinum")));
        when(membershipPolicies.findAllById(any())).thenReturn(List.of());
    }

    // ------------------------------------------------------------------
    // Package hierarchy (R1)
    // ------------------------------------------------------------------

    @Test
    void packageContextResolvesNameAndLowerOrEqualRanks() {
        HomeGymRuleService.PackageContext context = service.packageContext(GOLD);

        assertEquals(GOLD, context.packageId());
        assertEquals("Gold", context.name());
        assertEquals(3, context.rank());
        assertEquals(Set.of(BRONZE, SILVER, GOLD), Set.copyOf(context.eligiblePackageIds()));
        assertFalse(context.eligiblePackageIds().contains(PLATINUM));
    }

    @Test
    void packageContextFallsBackToTheNameEndpointWhenThePlansMissThePackage() {
        when(orderServiceGrpcClient.getGymPlans()).thenReturn(List.of(plan(BRONZE, "Bronze")));
        when(orderServiceGrpcClient.getPackageNamesByIds(List.of(SILVER)))
                .thenReturn(List.of(name(SILVER, "Silver")));

        HomeGymRuleService.PackageContext context = service.packageContext(SILVER);

        assertEquals("Silver", context.name());
        assertEquals(2, context.rank());
        assertTrue(context.eligiblePackageIds().contains(SILVER));
        assertTrue(context.eligiblePackageIds().contains(BRONZE));
        assertFalse(context.eligiblePackageIds().contains(GOLD));
    }

    @Test
    void packageContextTreatsAGrpcFailureAsUnknownAndDoesNotCacheIt() {
        when(orderServiceGrpcClient.getGymPlans()).thenThrow(new IllegalStateException("down"));

        HomeGymRuleService.PackageContext first = service.packageContext(GOLD);
        HomeGymRuleService.PackageContext second = service.packageContext(GOLD);

        assertEquals(0, first.rank());
        assertNull(first.name());
        assertEquals(List.of(GOLD), first.eligiblePackageIds());
        assertEquals(first, second);
        // A transient failure must be retried instead of being cached for 10 minutes.
        verify(orderServiceGrpcClient, times(2)).getGymPlans();
    }

    @Test
    void packageContextOfNullIsEmpty() {
        HomeGymRuleService.PackageContext context = service.packageContext(null);

        assertNull(context.packageId());
        assertNull(context.name());
        assertEquals(0, context.rank());
        assertTrue(context.eligiblePackageIds().isEmpty());
        verify(orderServiceGrpcClient, never()).getGymPlans();
    }

    @Test
    void eligiblePackageIdsNeverReturnsAnEmptyList() {
        when(orderServiceGrpcClient.getGymPlans()).thenThrow(new IllegalStateException("down"));

        assertEquals(List.of(GOLD), service.eligiblePackageIds(GOLD));
        assertEquals(List.of(-1L), service.eligiblePackageIds(null));
    }

    // ------------------------------------------------------------------
    // R18 master switch and package override
    // ------------------------------------------------------------------

    @Test
    void masteredSwitchOffBeatsThePackagePrice() {
        Gym gym = gym(GYM_ID, false, GOLD);

        assertFalse(service.isHomeEligible(gym, GOLD));
        verify(packagePriceRepository, never())
                .findFirstByGymIdAndPackageIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        anyLong(), anyLong(), any(LocalDate.class));
    }

    @Test
    void aGymWithoutAPriceRowIsEligible() {
        when(packagePriceRepository
                .findFirstByGymIdAndPackageIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        GYM_ID, GOLD, LocalDate.now(HomeGymRuleService.BAKU)))
                .thenReturn(Optional.empty());

        assertTrue(service.isHomeEligible(gym(GYM_ID, true, GOLD), GOLD));
    }

    @Test
    void packageSwitchOffDisablesEligibility() {
        // isHomeEligible batches via findLatestByGymIdIn (not the single-row finder).
        when(packagePriceRepository.findLatestByGymIdIn(
                        eq(List.of(GYM_ID)), eq(LocalDate.now(HomeGymRuleService.BAKU))))
                .thenReturn(List.of(price(GYM_ID, GOLD, 10.0, 100.0, false)));

        assertFalse(service.isHomeEligible(gym(GYM_ID, true, GOLD), GOLD));
    }

    @Test
    void packageSwitchOnKeepsEligibility() {
        when(packagePriceRepository.findLatestByGymIdIn(
                        eq(List.of(GYM_ID)), eq(LocalDate.now(HomeGymRuleService.BAKU))))
                .thenReturn(List.of(price(GYM_ID, GOLD, 10.0, 100.0, true)));

        assertTrue(service.isHomeEligible(gym(GYM_ID, true, GOLD), GOLD));
    }

    // ------------------------------------------------------------------
    // Check-in resolution (R14/R15)
    // ------------------------------------------------------------------

    @Test
    void withoutRulesTheEntryIsAllowedAtTheSubscriberPackagePrice() {
        when(timeSlotRuleRepository.findEffectiveRules(GYM_ID, TODAY)).thenReturn(List.of());
        when(packagePriceRepository
                .findFirstByGymIdAndPackageIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        eq(GYM_ID), eq(GOLD), any(LocalDate.class))).thenReturn(Optional.of(price(GYM_ID, GOLD, 10.0, 100.0, true)));

        HomeGymRuleService.CheckInResolution resolution =
                service.resolveForCheckIn(gym(GYM_ID, true, GOLD), service.packageContext(GOLD), NOW);

        assertTrue(resolution.allowed());
        assertNull(resolution.reason());
        assertNull(resolution.ruleId());
        assertEquals("Gold", resolution.pricePackageName());
        assertEquals(10.0, resolution.singlePrice());
        assertEquals(100.0, resolution.unlimitedPrice());
        assertNull(resolution.availableHours());
    }

    @Test
    void aScanOutsideTheWindowIsRejected() {
        GymTimeSlotRule rule = rule(1L, "MONDAY", LocalTime.of(9, 0), LocalTime.of(11, 0), Set.of(GOLD), GOLD);
        when(timeSlotRuleRepository.findEffectiveRules(GYM_ID, TODAY)).thenReturn(List.of(rule));

        HomeGymRuleService.CheckInResolution resolution =
                service.resolveForCheckIn(gym(GYM_ID, true, GOLD), service.packageContext(GOLD), NOW);

        assertFalse(resolution.allowed());
        assertEquals("OUTSIDE_HOURS", resolution.reason());
        assertEquals("09:00-11:00", resolution.availableHours());
    }

    @Test
    void aWindowThatExcludesThePackageIsRejectedAsTier() {
        GymTimeSlotRule rule = rule(1L, "MONDAY", LocalTime.of(9, 0), LocalTime.of(18, 0),
                Set.of(PLATINUM), PLATINUM);
        when(timeSlotRuleRepository.findEffectiveRules(GYM_ID, TODAY)).thenReturn(List.of(rule));

        HomeGymRuleService.CheckInResolution resolution =
                service.resolveForCheckIn(gym(GYM_ID, true, GOLD), service.packageContext(GOLD), NOW);

        assertFalse(resolution.allowed());
        assertEquals("TIER", resolution.reason());
        assertNull(resolution.availableHours());
    }

    @Test
    void aMatchingRuleUsesItsOwnPricePackage() {
        GymTimeSlotRule rule = rule(1L, "MONDAY", LocalTime.of(9, 0), LocalTime.of(18, 0),
                Set.of(GOLD), SILVER);
        when(timeSlotRuleRepository.findEffectiveRules(GYM_ID, TODAY)).thenReturn(List.of(rule));
        when(packagePriceRepository
                .findFirstByGymIdAndPackageIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        eq(GYM_ID), eq(SILVER), any(LocalDate.class))).thenReturn(Optional.of(price(GYM_ID, SILVER, 8.0, 80.0, true)));

        HomeGymRuleService.CheckInResolution resolution =
                service.resolveForCheckIn(gym(GYM_ID, true, GOLD), service.packageContext(GOLD), NOW);

        assertTrue(resolution.allowed());
        assertEquals(1L, resolution.ruleId());
        assertEquals("Silver", resolution.pricePackageName());
        assertEquals(8.0, resolution.singlePrice());
        assertEquals(80.0, resolution.unlimitedPrice());
    }

    @Test
    void theNewestMatchingRuleWins() {
        GymTimeSlotRule older = rule(1L, "MONDAY", LocalTime.of(9, 0), LocalTime.of(18, 0),
                Set.of(GOLD), GOLD);
        older.setEffectiveFrom(TODAY.minusMonths(1));
        GymTimeSlotRule newer = rule(2L, "MONDAY", LocalTime.of(10, 0), LocalTime.of(18, 0),
                Set.of(GOLD), GOLD);
        newer.setEffectiveFrom(TODAY);
        when(timeSlotRuleRepository.findEffectiveRules(GYM_ID, TODAY))
                .thenReturn(List.of(newer, older));
        when(packagePriceRepository
                .findFirstByGymIdAndPackageIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        eq(GYM_ID), eq(GOLD), any(LocalDate.class))).thenReturn(Optional.of(price(GYM_ID, GOLD, 10.0, 100.0, true)));

        HomeGymRuleService.CheckInResolution resolution =
                service.resolveForCheckIn(gym(GYM_ID, true, GOLD), service.packageContext(GOLD), NOW);

        assertEquals(2L, resolution.ruleId());
    }

    @Test
    void anExplicitPackageRuleWinsOverAGenericRule() {
        GymTimeSlotRule generic = rule(1L, "MONDAY", LocalTime.of(9, 0), LocalTime.of(18, 0),
                Set.of(), GOLD);
        generic.setEffectiveFrom(TODAY);
        GymTimeSlotRule explicit = rule(2L, "MONDAY", LocalTime.of(9, 0), LocalTime.of(18, 0),
                Set.of(GOLD), GOLD);
        explicit.setEffectiveFrom(TODAY.minusMonths(2));
        when(timeSlotRuleRepository.findEffectiveRules(GYM_ID, TODAY))
                .thenReturn(List.of(generic, explicit));
        when(packagePriceRepository
                .findFirstByGymIdAndPackageIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        eq(GYM_ID), eq(GOLD), any(LocalDate.class))).thenReturn(Optional.of(price(GYM_ID, GOLD, 10.0, 100.0, true)));

        HomeGymRuleService.CheckInResolution resolution =
                service.resolveForCheckIn(gym(GYM_ID, true, GOLD), service.packageContext(GOLD), NOW);

        assertEquals(2L, resolution.ruleId());
    }

    @Test
    void aRuleWithoutAPricePackageFallsBackToTheSubscriberPackage() {
        GymTimeSlotRule rule = rule(1L, "MONDAY", LocalTime.of(9, 0), LocalTime.of(18, 0),
                Set.of(GOLD), null);
        when(timeSlotRuleRepository.findEffectiveRules(GYM_ID, TODAY)).thenReturn(List.of(rule));
        when(packagePriceRepository
                .findFirstByGymIdAndPackageIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        eq(GYM_ID), eq(GOLD), any(LocalDate.class))).thenReturn(Optional.of(price(GYM_ID, GOLD, 10.0, 100.0, true)));

        HomeGymRuleService.CheckInResolution resolution =
                service.resolveForCheckIn(gym(GYM_ID, true, GOLD), service.packageContext(GOLD), NOW);

        assertEquals("Gold", resolution.pricePackageName());
        assertEquals(10.0, resolution.singlePrice());
    }

    @Test
    void missingPriceRowFallsBackToTheGymDailyPrice() {
        when(timeSlotRuleRepository.findEffectiveRules(GYM_ID, TODAY)).thenReturn(List.of());
        when(packagePriceRepository
                .findFirstByGymIdAndPackageIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        eq(GYM_ID), eq(GOLD), any(LocalDate.class))).thenReturn(Optional.empty());
        Gym gym = gym(GYM_ID, true, GOLD);
        gym.getSubscriptions().iterator().next().setDailyPrice(15.0);

        HomeGymRuleService.CheckInResolution resolution =
                service.resolveForCheckIn(gym, service.packageContext(GOLD), NOW);

        assertEquals(15.0, resolution.singlePrice());
        assertEquals(15.0, resolution.unlimitedPrice());
        assertEquals("Gold", resolution.pricePackageName());
    }

    @Test
    void bronzeOnlyGymPricesSilverSubscriberFromBronzeEntryTariff() {
        // Shark GYM shape: Silver user may enter (upward home eligibility) but the gym only
        // offers Bronze; V4 left a stub Silver row at single_price=0 / included=false.
        when(timeSlotRuleRepository.findEffectiveRules(GYM_ID, TODAY)).thenReturn(List.of());
        when(packagePriceRepository
                .findFirstByGymIdAndPackageIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        eq(GYM_ID), eq(SILVER), any(LocalDate.class)))
                .thenReturn(Optional.of(stubPrice(GYM_ID, SILVER, 0.0)));
        when(packagePriceRepository
                .findFirstByGymIdAndPackageIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        eq(GYM_ID), eq(BRONZE), any(LocalDate.class)))
                .thenReturn(Optional.of(price(GYM_ID, BRONZE, 3.5, 75.0, true)));
        Gym gym = gym(GYM_ID, true, BRONZE);
        gym.getSubscriptions().iterator().next().setDailyPrice(3.5);

        HomeGymRuleService.CheckInResolution resolution =
                service.resolveForCheckIn(gym, service.packageContext(SILVER), NOW);

        assertTrue(resolution.allowed());
        assertEquals(3.5, resolution.singlePrice());
        assertEquals(75.0, resolution.unlimitedPrice());
        assertEquals("Bronze", resolution.pricePackageName());
    }

    @Test
    void silverOnlyGymPricesPlatinumSubscriberFromSilverNotStubZero() {
        // Go Premium Fitness: only Silver is included @ 5 ₼; Bronze/Gold/Platinum are stubs @ 0
        // with leftover gym_subscriptions daily_price=5 on every tier. Platinum member must
        // pay Silver 5 ₼ — not Platinum stub 0 ₼.
        when(timeSlotRuleRepository.findEffectiveRules(GYM_ID, TODAY)).thenReturn(List.of());
        when(packagePriceRepository
                .findFirstByGymIdAndPackageIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        eq(GYM_ID), eq(PLATINUM), any(LocalDate.class)))
                .thenReturn(Optional.of(stubPrice(GYM_ID, PLATINUM, 0.0)));
        when(packagePriceRepository
                .findFirstByGymIdAndPackageIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        eq(GYM_ID), eq(GOLD), any(LocalDate.class)))
                .thenReturn(Optional.of(stubPrice(GYM_ID, GOLD, 0.0)));
        when(packagePriceRepository
                .findFirstByGymIdAndPackageIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        eq(GYM_ID), eq(SILVER), any(LocalDate.class)))
                .thenReturn(Optional.of(price(GYM_ID, SILVER, 5.0, 50.0, true)));
        when(packagePriceRepository
                .findFirstByGymIdAndPackageIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        eq(GYM_ID), eq(BRONZE), any(LocalDate.class)))
                .thenReturn(Optional.of(stubPrice(GYM_ID, BRONZE, 0.0)));

        Gym gym = new Gym();
        gym.setId(GYM_ID);
        gym.setHomeEligible(true);
        Set<GymSubscription> subs = new java.util.HashSet<>();
        for (Long pkg : List.of(BRONZE, SILVER, GOLD, PLATINUM)) {
            GymSubscription sub = new GymSubscription();
            sub.setPackageId(pkg);
            sub.setDailyPrice(5.0);
            subs.add(sub);
        }
        gym.setSubscriptions(subs);

        HomeGymRuleService.CheckInResolution resolution =
                service.resolveForCheckIn(gym, service.packageContext(PLATINUM), NOW);

        assertTrue(resolution.allowed());
        assertEquals(5.0, resolution.singlePrice());
        assertEquals(50.0, resolution.unlimitedPrice());
        assertEquals("Silver", resolution.pricePackageName());
    }

    @Test
    void gymWithRealSilverPriceStillUsesSilverForSilverSubscriber() {
        when(timeSlotRuleRepository.findEffectiveRules(GYM_ID, TODAY)).thenReturn(List.of());
        when(packagePriceRepository
                .findFirstByGymIdAndPackageIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        eq(GYM_ID), eq(SILVER), any(LocalDate.class)))
                .thenReturn(Optional.of(price(GYM_ID, SILVER, 8.0, 80.0, true)));
        Gym gym = gym(GYM_ID, true, SILVER);
        gym.getSubscriptions().iterator().next().setDailyPrice(8.0);

        HomeGymRuleService.CheckInResolution resolution =
                service.resolveForCheckIn(gym, service.packageContext(SILVER), NOW);

        assertEquals(8.0, resolution.singlePrice());
        assertEquals(80.0, resolution.unlimitedPrice());
        assertEquals("Silver", resolution.pricePackageName());
    }

    /** Bronze 4/50 (switched off unless asked), Silver 6/60, Gold 10/100. */
    private Gym gymWithSeveralPackages(boolean bronzeOn) {
        when(timeSlotRuleRepository.findEffectiveRules(GYM_ID, TODAY)).thenReturn(List.of());
        Map<Long, GymPackagePrice> rows = Map.of(
                BRONZE, bronzeOn ? price(GYM_ID, BRONZE, 4.0, 50.0, true) : stubPrice(GYM_ID, BRONZE, 4.0),
                SILVER, price(GYM_ID, SILVER, 6.0, 60.0, true),
                GOLD, price(GYM_ID, GOLD, 10.0, 100.0, true));
        when(packagePriceRepository.findByGymIdOrderByEffectiveFromDescPackageIdAsc(GYM_ID))
                .thenReturn(List.copyOf(rows.values()));
        rows.forEach((id, row) -> when(packagePriceRepository
                .findFirstByGymIdAndPackageIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        eq(GYM_ID), eq(id), any(LocalDate.class))).thenReturn(Optional.of(row)));
        return gym(GYM_ID, true, GOLD);
    }

    @Test
    void singleEntryCostsTheLowestActivePackageWhileTheMonthlyPriceStaysTheSubscribers() {
        var gold = service.resolveForCheckIn(gymWithSeveralPackages(false), service.packageContext(GOLD), NOW);
        assertEquals(6.0, gold.singlePrice());
        assertEquals(100.0, gold.unlimitedPrice());
        assertEquals("Gold", gold.pricePackageName());

        var withBronze = service.resolveForCheckIn(gymWithSeveralPackages(true), service.packageContext(GOLD), NOW);
        assertEquals(4.0, withBronze.singlePrice());
    }

    @Test
    void aPackageThatGetsTheHomeGymThroughALowerOnePaysThatOnesMonthlyPrice() {
        when(timeSlotRuleRepository.findEffectiveRules(GYM_ID, TODAY)).thenReturn(List.of());
        Map<Long, GymPackagePrice> rows = Map.of(
                BRONZE, price(GYM_ID, BRONZE, 4.0, 50.0, true),
                GOLD, price(GYM_ID, GOLD, 10.0, null, false));
        when(packagePriceRepository.findByGymIdOrderByEffectiveFromDescPackageIdAsc(GYM_ID))
                .thenReturn(List.copyOf(rows.values()));
        rows.forEach((id, row) -> when(packagePriceRepository
                .findFirstByGymIdAndPackageIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        eq(GYM_ID), eq(id), any(LocalDate.class))).thenReturn(Optional.of(row)));

        var gold = service.resolveForCheckIn(gym(GYM_ID, true, GOLD), service.packageContext(GOLD), NOW);

        assertEquals(50.0, gold.unlimitedPrice());
        assertEquals("Bronze", gold.pricePackageName());
        assertEquals(4.0, gold.singlePrice());
    }

    @Test
    void gymWithSubcategoriesKeepsTheSubscribersOwnPrice() {
        Gym gym = gymWithSeveralPackages(true);
        gym.setHasSubcategories(true);

        assertEquals(10.0, service.resolveForCheckIn(gym, service.packageContext(GOLD), NOW).singlePrice());
    }

    @Test
    void qalaKeepsTheSubscribersOwnPrice() {
        Gym gym = gymWithSeveralPackages(true);
        when(packagePriceRepository
                .findFirstByGymIdAndPackageIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        any(), eq(BRONZE), any(LocalDate.class)))
                .thenReturn(Optional.of(price(200L, BRONZE, 4.0, 0.0, true)));
        when(packagePriceRepository
                .findFirstByGymIdAndPackageIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        any(), eq(GOLD), any(LocalDate.class)))
                .thenReturn(Optional.of(price(200L, GOLD, 10.0, 80.0, true)));
        when(packagePriceRepository.findByGymIdOrderByEffectiveFromDescPackageIdAsc(any())).thenReturn(List.of(
                price(200L, BRONZE, 4.0, 0.0, true), price(200L, GOLD, 10.0, 80.0, true)));
        gym.setId(202L);
        assertEquals(4.0, service.resolveForCheckIn(gym, service.packageContext(GOLD), NOW).singlePrice());
        gym.setId(200L);
        assertEquals(10.0, service.resolveForCheckIn(gym, service.packageContext(GOLD), NOW).singlePrice());
        assertEquals(4.0, service.resolveForCheckIn(gym, service.packageContext(BRONZE), NOW).singlePrice());
    }

    @Test
    void timeSlotWithItsOwnPricePackageKeepsThatPrice() {
        Gym gym = gymWithSeveralPackages(true);
        when(timeSlotRuleRepository.findEffectiveRules(GYM_ID, TODAY)).thenReturn(List.of(
                rule(1L, "MONDAY", LocalTime.of(9, 0), LocalTime.of(18, 0), Set.of(GOLD), GOLD)));

        assertEquals(10.0, service.resolveForCheckIn(gym, service.packageContext(GOLD), NOW).singlePrice());
    }

    @Test
    void lowestPackageWithoutAPriceIsSkippedSoTheEntryIsNeverFree() {
        Gym gym = gymWithSeveralPackages(true);
        when(packagePriceRepository
                .findFirstByGymIdAndPackageIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        eq(GYM_ID), eq(BRONZE), any(LocalDate.class)))
                .thenReturn(Optional.of(price(GYM_ID, BRONZE, 0.0, 0.0, true)));

        assertEquals(6.0, service.resolveForCheckIn(gym, service.packageContext(GOLD), NOW).singlePrice());
    }

    @Test
    void explicitTimeSlotPricePackageIdWinsOverSubscriberFallback() {
        GymTimeSlotRule rule = rule(1L, "MONDAY", LocalTime.of(9, 0), LocalTime.of(18, 0),
                Set.of(BRONZE, SILVER), GOLD);
        when(timeSlotRuleRepository.findEffectiveRules(GYM_ID, TODAY)).thenReturn(List.of(rule));
        when(packagePriceRepository
                .findFirstByGymIdAndPackageIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        eq(GYM_ID), eq(GOLD), any(LocalDate.class)))
                .thenReturn(Optional.of(price(GYM_ID, GOLD, 10.0, 100.0, true)));
        // Bronze-only offer would otherwise win for a Silver subscriber without the slot override.
        Gym gym = gym(GYM_ID, true, BRONZE);
        gym.getSubscriptions().iterator().next().setDailyPrice(3.5);

        HomeGymRuleService.CheckInResolution resolution =
                service.resolveForCheckIn(gym, service.packageContext(SILVER), NOW);

        assertTrue(resolution.allowed());
        assertEquals(10.0, resolution.singlePrice());
        assertEquals("Gold", resolution.pricePackageName());
        assertEquals(1L, resolution.ruleId());
    }

    @Test
    void withoutAnyPriceTheSnapshotIsZeroInsteadOfNull() {
        when(timeSlotRuleRepository.findEffectiveRules(GYM_ID, TODAY)).thenReturn(List.of());
        when(packagePriceRepository
                .findFirstByGymIdAndPackageIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        eq(GYM_ID), eq(GOLD), any(LocalDate.class))).thenReturn(Optional.empty());

        HomeGymRuleService.CheckInResolution resolution =
                service.resolveForCheckIn(gym(GYM_ID, true, GOLD), service.packageContext(GOLD), NOW);

        assertEquals(0.0, resolution.singlePrice());
        assertEquals(0.0, resolution.unlimitedPrice());
    }

    @Test
    void unknownWeekdayNamesNeverMatch() {
        GymTimeSlotRule rule = rule(1L, "HOLIDAY", LocalTime.of(9, 0), LocalTime.of(18, 0),
                Set.of(GOLD), GOLD);
        when(timeSlotRuleRepository.findEffectiveRules(GYM_ID, TODAY)).thenReturn(List.of(rule));

        HomeGymRuleService.CheckInResolution resolution =
                service.resolveForCheckIn(gym(GYM_ID, true, GOLD), service.packageContext(GOLD), NOW);

        assertFalse(resolution.allowed());
        assertEquals("OUTSIDE_HOURS", resolution.reason());
    }

    @Test
    void weekdayNamesAreCaseInsensitiveAndTolerateSpaces() {
        GymTimeSlotRule rule = rule(1L, " monday , TUESDAY ", LocalTime.of(9, 0),
                LocalTime.of(18, 0), Set.of(GOLD), GOLD);
        when(timeSlotRuleRepository.findEffectiveRules(GYM_ID, TODAY)).thenReturn(List.of(rule));
        when(packagePriceRepository
                .findFirstByGymIdAndPackageIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        eq(GYM_ID), eq(GOLD), any(LocalDate.class))).thenReturn(Optional.of(price(GYM_ID, GOLD, 10.0, 100.0, true)));

        HomeGymRuleService.CheckInResolution resolution =
                service.resolveForCheckIn(gym(GYM_ID, true, GOLD), service.packageContext(GOLD), NOW);

        assertTrue(resolution.allowed());
        assertEquals(1L, resolution.ruleId());
    }

    // ------------------------------------------------------------------
    // Available hours shown in the list (screen 1.3)
    // ------------------------------------------------------------------

    @Test
    void availableHoursIsNullWithoutRules() {
        when(timeSlotRuleRepository.findEffectiveRules(anyLong(), any(LocalDate.class)))
                .thenReturn(List.of());

        assertNull(service.availableHours(gym(GYM_ID, true, GOLD), service.packageContext(GOLD)));
    }

    @Test
    void availableHoursJoinsDistinctAllowedWindows() {
        GymTimeSlotRule morning = rule(1L, "MONDAY", LocalTime.of(9, 0), LocalTime.of(12, 0),
                Set.of(GOLD), GOLD);
        GymTimeSlotRule morningDuplicate = rule(2L, "TUESDAY", LocalTime.of(9, 0), LocalTime.of(12, 0),
                Set.of(GOLD), GOLD);
        GymTimeSlotRule evening = rule(3L, "MONDAY", LocalTime.of(18, 0), LocalTime.of(20, 0),
                Set.of(GOLD), GOLD);
        when(timeSlotRuleRepository.findEffectiveRules(anyLong(), any(LocalDate.class)))
                .thenReturn(List.of(morning, morningDuplicate, evening));

        assertEquals("09:00-12:00, 18:00-20:00",
                service.availableHours(gym(GYM_ID, true, GOLD), service.packageContext(GOLD)));
    }

    @Test
    void availableHoursIsNullWhenAnAllowedRuleCoversEveryDayAllDay() {
        GymTimeSlotRule allDay = rule(1L, null, null, null, Set.of(GOLD), GOLD);
        when(timeSlotRuleRepository.findEffectiveRules(anyLong(), any(LocalDate.class)))
                .thenReturn(List.of(allDay));

        assertNull(service.availableHours(gym(GYM_ID, true, GOLD), service.packageContext(GOLD)));
    }

    @Test
    void availableHoursIsNullWhenNoRuleAllowsThePackage() {
        GymTimeSlotRule platinumOnly = rule(1L, "MONDAY", LocalTime.of(9, 0), LocalTime.of(18, 0),
                Set.of(PLATINUM), PLATINUM);
        when(timeSlotRuleRepository.findEffectiveRules(anyLong(), any(LocalDate.class)))
                .thenReturn(List.of(platinumOnly));

        assertNull(service.availableHours(gym(GYM_ID, true, GOLD), service.packageContext(GOLD)));
    }

    @Test
    void aHigherRankPackageInheritsAccessToAnAllowedLowerRankWindow() {
        GymTimeSlotRule bronzeOnly = rule(1L, "MONDAY", LocalTime.of(9, 0), LocalTime.of(18, 0),
                Set.of(BRONZE), BRONZE);
        when(timeSlotRuleRepository.findEffectiveRules(anyLong(), any(LocalDate.class)))
                .thenReturn(List.of(bronzeOnly));
        when(packagePriceRepository
                .findFirstByGymIdAndPackageIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        eq(GYM_ID), eq(BRONZE), any(LocalDate.class))).thenReturn(Optional.of(price(GYM_ID, BRONZE, 5.0, 50.0, true)));

        HomeGymRuleService.CheckInResolution resolution =
                service.resolveForCheckIn(gym(GYM_ID, true, GOLD), service.packageContext(GOLD), NOW);

        assertTrue(resolution.allowed());
        assertEquals("Bronze", resolution.pricePackageName());
        assertEquals(5.0, resolution.singlePrice());
    }

    @Test
    void supportsPackageUsesTheEligibleHierarchy() {
        HomeGymRuleService.PackageContext goldContext = service.packageContext(GOLD);

        assertTrue(service.supportsPackage(gym(GYM_ID, true, SILVER), goldContext));
        assertFalse(service.supportsPackage(gym(GYM_ID, true, PLATINUM), goldContext));
        assertFalse(service.supportsPackage(null, goldContext));
        assertFalse(service.supportsPackage(gym(GYM_ID, true, GOLD), null));
    }

    @Test
    void supportsPackageIsFalseForAGymWithoutSubscriptions() {
        Gym gym = gymReference(GYM_ID);
        gym.setName("FitZone");

        assertFalse(service.supportsPackage(gym, service.packageContext(GOLD)));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static SubscriptionPackageInfo plan(long id, String name) {
        return SubscriptionPackageInfo.newBuilder().setPackageId(id).setName(name).build();
    }

    private static az.fitnest.order.grpc.PackageNameInfo name(long id, String name) {
        return az.fitnest.order.grpc.PackageNameInfo.newBuilder().setPackageId(id).setName(name).build();
    }

    private static Gym gym(Long id, boolean homeEligible, Long packageId) {
        GymSubscription subscription = new GymSubscription();
        subscription.setPackageId(packageId);
        Gym gym = Gym.builder()
                .name("FitZone")
                .homeEligible(homeEligible)
                .subscriptions(new java.util.HashSet<>(Set.of(subscription)))
                .build();
        gym.setId(id);
        return gym;
    }

    private static Gym gymReference(Long id) {
        Gym gym = new Gym();
        gym.setId(id);
        return gym;
    }

    private static GymPackagePrice price(Long gymId, Long packageId, Double single,
                                         Double unlimited, Boolean homeEligible) {
        return GymPackagePrice.builder()
                .gym(gymReference(gymId))
                .packageId(packageId)
                .singlePrice(single)
                .unlimitedPrice(unlimited)
                .homeEligible(homeEligible)
                .included(true)
                .effectiveFrom(TODAY.minusMonths(1))
                .build();
    }

    /** V4 disabled-tier stub: present in DB but not a real gym offer. */
    private static GymPackagePrice stubPrice(Long gymId, Long packageId, Double single) {
        return GymPackagePrice.builder()
                .gym(gymReference(gymId))
                .packageId(packageId)
                .singlePrice(single)
                .unlimitedPrice(null)
                .homeEligible(false)
                .included(false)
                .effectiveFrom(TODAY.minusMonths(1))
                .build();
    }

    private static GymTimeSlotRule rule(Long id, String weekdays, LocalTime start, LocalTime end,
                                        Set<Long> allowedPackages, Long pricePackageId) {
        GymTimeSlotRule rule = new GymTimeSlotRule();
        rule.setId(id);
        rule.setGym(gymReference(GYM_ID));
        rule.setWeekdays(weekdays);
        rule.setStartTime(start);
        rule.setEndTime(end);
        rule.setAllowedPackageIds(new java.util.LinkedHashSet<>(allowedPackages));
        rule.setPricePackageId(pricePackageId);
        rule.setEffectiveFrom(TODAY.minusMonths(1));
        return rule;
    }

    @Test
    void timeLimitSetInTheAdminPolicyIsEnforcedAtCheckIn() throws Exception {
        var days = java.util.Set.of(java.time.DayOfWeek.values());
        var tiers = az.fitnest.catalog.dto.v4.GymMembershipPolicyV4.Tier.values();
        var ids = new long[] {BRONZE, SILVER, GOLD, PLATINUM};
        var packages = java.util.stream.IntStream.range(0, 4)
                .mapToObj(i -> new az.fitnest.catalog.dto.v4.GymMembershipPolicyV4.PackageRule(
                        ids[i], tiers[i], true, false, java.math.BigDecimal.TEN, null, List.of(), null))
                .toList();
        var policy = new az.fitnest.catalog.dto.v4.GymMembershipPolicyV4(1, true, packages, List.of(
                new az.fitnest.catalog.dto.v4.GymMembershipPolicyV4.TimeRule(days,
                        java.time.LocalTime.of(17, 0), java.time.LocalTime.MIDNIGHT,
                        java.util.Set.of(tiers[1]), tiers[1])));
        var row = new az.fitnest.catalog.model.entity.GymMembershipPolicyV4Entity();
        row.setGymId(147L);
        row.setPayload(new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules()
                .writeValueAsString(policy));
        when(membershipPolicies.findById(147L)).thenReturn(java.util.Optional.of(row));
        var gym = new az.fitnest.catalog.model.entity.Gym();
        gym.setId(147L);
        var evening = java.time.LocalDateTime.of(2026, 12, 10, 18, 0);

        var bronze = service.resolveForCheckIn(gym, service.packageContext(BRONZE), evening);
        var gold = service.resolveForCheckIn(gym, service.packageContext(GOLD), evening);
        var morning = service.resolveForCheckIn(gym, service.packageContext(GOLD), evening.withHour(9));

        org.junit.jupiter.api.Assertions.assertEquals("TIER", bronze.reason());
        org.junit.jupiter.api.Assertions.assertTrue(gold.allowed());
        org.junit.jupiter.api.Assertions.assertEquals("Silver", gold.pricePackageName());
        org.junit.jupiter.api.Assertions.assertEquals("OUTSIDE_HOURS", morning.reason());
    }
}
