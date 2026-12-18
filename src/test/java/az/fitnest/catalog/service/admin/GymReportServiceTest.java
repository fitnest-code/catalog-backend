package az.fitnest.catalog.service.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import az.fitnest.catalog.client.OrderServiceGrpcClient;
import az.fitnest.catalog.dto.response.GymPaymentReportItem;
import az.fitnest.catalog.dto.response.QrScansReportResponse;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.model.entity.GymSubscription;
import az.fitnest.catalog.repository.GymEntranceHistoryRepository;
import az.fitnest.catalog.repository.GymPackagePriceRepository;
import az.fitnest.catalog.repository.GymRepository;
import az.fitnest.catalog.service.PackageDirectory;
import az.fitnest.order.grpc.PackageNameInfo;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.junit.jupiter.api.Test;

class GymReportServiceTest {

    private final GymEntranceHistoryRepository history = mock(GymEntranceHistoryRepository.class);
    private final GymRepository gyms = mock(GymRepository.class);
    private final OrderServiceGrpcClient order = mock(OrderServiceGrpcClient.class);
    private final GymReportService service = new GymReportService(
            history, gyms, mock(GymPackagePriceRepository.class), new PackageDirectory(order));

    private final LocalDateTime start = LocalDateTime.of(2026, 12, 1, 0, 0);
    private final LocalDateTime end = LocalDateTime.of(2026, 12, 11, 0, 0);

    @Test
    void qrScansCountsOnlyTheSharedSuccessDefinitionAndComparesWithThePreviousWindow() {
        when(history.countSuccessfulBetween(start, end)).thenReturn(150L);
        when(history.countSuccessfulBetween(start.minusDays(10), start)).thenReturn(100L);

        QrScansReportResponse r = service.qrScans(start, end);

        assertEquals(150L, r.count());
        assertEquals(50.0, r.percentageChange(), 0.001);
        assertTrue(r.isPositiveTrend());
    }

    @Test
    void qrScansWithNoPreviousDataIsHundredPercent() {
        when(history.countSuccessfulBetween(start, end)).thenReturn(3L);
        assertEquals(100.0, service.qrScans(start, end).percentageChange(), 0.001);
    }

    @Test
    void gymPaymentsSkipsUnpaidRowsAndNamesTheChargedTier() {
        Gym gym = new Gym();
        gym.setId(1L);
        gym.setName("Volan");
        GymSubscription gold = new GymSubscription();
        gold.setPackageId(30L);
        gold.setDailyPrice(12.0);
        gym.getSubscriptions().add(gold);
        when(gyms.findWithListDetailsByIdIn(anyList())).thenReturn(List.of(gym));
        when(history.getGymPaymentsReport(any(), any())).thenReturn(List.of(
                new Object[] {1L, 5L, 4L, 48.0},
                new Object[] {1L, 5L, 2L, 0.0}));
        when(order.getPackageNamesByIds(anyList())).thenAnswer(inv -> ((Collection<Long>) inv.getArgument(0)).stream()
                .map(id -> PackageNameInfo.newBuilder().setPackageId(id).setName(id == 30L ? "Gold" : "Silver").build())
                .toList());

        List<GymPaymentReportItem> rows = service.gymPayments(start, end);

        assertEquals(1, rows.size());
        assertEquals("Volan", rows.get(0).gymName());
        assertEquals(4L, rows.get(0).qrCount());
        assertEquals("Gold", rows.get(0).subscription());
        assertEquals(48.0, rows.get(0).amount(), 0.001);
    }
}
