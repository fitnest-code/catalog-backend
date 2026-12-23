package az.fitnest.catalog.service;

import az.fitnest.catalog.client.OrderServiceGrpcClient;
import az.fitnest.catalog.client.UserServiceGrpcClient;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.model.entity.GymEntranceHistory;
import az.fitnest.catalog.repository.GymEntranceHistoryRepository;
import az.fitnest.catalog.repository.GymRepository;
import az.fitnest.catalog.repository.ReservationRepository;
import az.fitnest.catalog.service.category.CategoryEntryPriceResolver;
import az.fitnest.catalog.service.homegym.HomeGymRuleService;
import az.fitnest.catalog.service.impl.GymEntranceServiceImpl;
import az.fitnest.catalog.service.visithistory.VisitAttemptEventPublisher;
import az.fitnest.order.grpc.ActiveSubscriptionResponse;
import az.fitnest.order.grpc.CheckInResponse;
import az.fitnest.order.grpc.GetHomeGymContextResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class GymEntranceScanPayloadTest {

    @Mock GymRepository gymRepository;
    @Mock GymEntranceHistoryRepository gymEntranceHistoryRepository;
    @Mock ReservationRepository reservationRepository;
    @Mock OrderServiceGrpcClient orderServiceGrpcClient;
    @Mock UserServiceGrpcClient userServiceGrpcClient;
    @Mock HomeGymRuleService homeGymRuleService;
    @Mock VisitAttemptEventPublisher visitAttemptEventPublisher;
    @Mock CategoryEntryPriceResolver categoryEntryPriceResolver;

    @InjectMocks GymEntranceServiceImpl service;

    @BeforeEach
    void activeSubscriber() {
        Gym gym = new Gym();
        gym.setId(253L);
        gym.setName("Silver Fitness");
        when(gymRepository.findById(253L)).thenReturn(Optional.of(gym));
        when(orderServiceGrpcClient.getActiveSubscription(7L)).thenReturn(ActiveSubscriptionResponse.newBuilder()
                .setSubscriptionStatus("ACTIVE").setPackageId(3L).setSubscriptionId(286L)
                .setTotalLimit(144).setRemainingLimit(140).build());
        when(homeGymRuleService.packageContext(3L))
                .thenReturn(new HomeGymRuleService.PackageContext(3L, "Gold", 3, List.of(3L)));
        when(homeGymRuleService.supportsPackage(any(), any())).thenReturn(true);
        when(homeGymRuleService.resolveForCheckIn(any(), any(), any())).thenReturn(
                new HomeGymRuleService.CheckInResolution(true, null, null, "Gold", 5.0, 50.0, null));
        when(reservationRepository.findActiveReservationsForCheckIn(any(), any(), any(), any(), any()))
                .thenReturn(List.of());
    }

    @Test
    void firstScanOfferCarriesTheScannedGymId() {
        when(orderServiceGrpcClient.checkIn(any(), any(), org.mockito.ArgumentMatchers.anyBoolean(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(),
                org.mockito.ArgumentMatchers.anyBoolean()))
                .thenReturn(CheckInResponse.newBuilder().setDecision("ENTERED_OFFER_HOME_GYM").build());

        var response = service.scanGymQrEntrance(7L, "253", 40.4, 49.8, "iOS", null, null, null);

        assertEquals(253L, response.targetGymId());
    }

    @Test
    void unconfirmedHomeGymSubcategoryLeavesNoHistory() {
        when(categoryEntryPriceResolver.resolve(any(), eq(3L), eq(42L)))
                .thenReturn(new CategoryEntryPriceResolver.Prices(7.0, 0.0, 42L, true));
        when(orderServiceGrpcClient.checkIn(any(), any(), org.mockito.ArgumentMatchers.anyBoolean(), any(), any(),
                any(), any(), eq(7.0), any(), any(), any(), any(), eq(42L), eq(true)))
                .thenReturn(CheckInResponse.newBuilder().setDecision("HOME_GYM_CONFIRMATION_REQUIRED")
                        .setConfirmationType("SWITCH_TO_STANDARD").setConfirmationToken("c-1").build());

        var response = service.scanGymQrEntrance(7L, "253", 40.4, 49.8, "iOS", null, null, null, 42L).response();

        assertEquals("HOME_GYM_CONFIRMATION_REQUIRED", response.decision());
        assertEquals("c-1", response.confirmationToken());
        org.mockito.Mockito.verify(gymEntranceHistoryRepository, org.mockito.Mockito.never()).save(any());
    }

    @Test
    void repeatedScanReturnsTheFirstEntry() {
        when(gymEntranceHistoryRepository.existsByUserIdAndGymIdAndStatusInAndScanDateBetween(
                eq(7L), eq(253L), any(), any(), any())).thenReturn(true);
        when(gymEntranceHistoryRepository.findFirstByUserIdAndGymIdAndStatusInAndScanDateBetweenOrderByScanDateDesc(
                eq(7L), eq(253L), any(), any(), any())).thenReturn(Optional.of(GymEntranceHistory.builder()
                .scanDate(LocalDateTime.of(2026, 12, 10, 9, 5, 30)).build()));
        when(orderServiceGrpcClient.getHomeGymContext(7L, 286L)).thenReturn(GetHomeGymContextResponse.newBuilder()
                .setFound(true).setHomeGymId(253L).setHomeVisitsThisPeriod(4).setStandardVisitsThisPeriod(2).build());

        var response = service.scanGymQrEntrance(7L, "253", 40.4, 49.8, "iOS", null, null, null);

        assertEquals("ALREADY_SCANNED_TODAY", response.reason());
        assertEquals("2026-12-10", response.enterDate());
        assertEquals("09:05", response.enterHour());
        assertEquals("HOME_UNLIMITED", response.entryType());
        assertEquals(4L, response.homeVisitsThisPeriod());
        assertEquals(2L, response.standardVisitsUsed());
        assertEquals(12, response.standardVisitsLimit());
    }

    private GymEntranceHistory homeScan(long homeVisits, List<GymEntranceHistory> earlier) {
        when(orderServiceGrpcClient.checkIn(any(), any(), org.mockito.ArgumentMatchers.anyBoolean(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(),
                org.mockito.ArgumentMatchers.anyBoolean()))
                .thenReturn(CheckInResponse.newBuilder().setDecision("ENTERED_HOME_UNLIMITED")
                        .setEntryType("HOME_UNLIMITED").setHomeVisitsThisPeriod(homeVisits).build());
        when(gymEntranceHistoryRepository.findByUserIdAndGymIdAndPaymentTypeInOrderByScanDateDesc(
                eq(7L), eq(253L), any(), eq(org.springframework.data.domain.Limit.of((int) homeVisits - 1))))
                .thenReturn(earlier);
        service.scanGymQrEntrance(7L, "253", 40.4, 49.8, "iOS", null, null, null);
        var saved = org.mockito.ArgumentCaptor.forClass(GymEntranceHistory.class);
        org.mockito.Mockito.verify(gymEntranceHistoryRepository).save(saved.capture());
        return saved.getValue();
    }

    private static List<GymEntranceHistory> entries(int n, String type) {
        return java.util.stream.IntStream.range(0, n).mapToObj(i -> GymEntranceHistory.builder()
                .paymentType(type).amount(5.0).build()).toList();
    }

    @Test
    void twelfthHomeEntryIsStillPaidPerEntry() {
        var earlier = entries(11, "HOME");
        var saved = homeScan(12, earlier);
        assertEquals("HOME", saved.getPaymentType());
        assertEquals(5.0, saved.getAmount());
        assertEquals(5.0, earlier.get(0).getAmount());
    }

    @Test
    void thirteenthHomeEntryTurnsTheMonthIntoOneMonthlyPrice() {
        var earlier = entries(12, "HOME");
        var saved = homeScan(13, earlier);
        assertEquals("MONTHLY", saved.getPaymentType());
        assertEquals(50.0, saved.getAmount() + earlier.stream().mapToDouble(GymEntranceHistory::getAmount).sum());
    }

    @Test
    void laterHomeEntriesAddNothing() {
        var saved = homeScan(14, entries(13, "MONTHLY"));
        assertEquals("MONTHLY", saved.getPaymentType());
        assertEquals(0.0, saved.getAmount());
    }
}
