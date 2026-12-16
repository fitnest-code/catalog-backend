package az.fitnest.catalog.service.dashboard;

import az.fitnest.catalog.dto.dashboard.DashboardGymObligationsResponse;
import az.fitnest.catalog.dto.dashboard.DashboardQrSparklineResponse;
import az.fitnest.catalog.dto.dashboard.DashboardQrSparklineResponse.AppQrScans;
import az.fitnest.catalog.dto.dashboard.DashboardTopGymsResponse;
import az.fitnest.catalog.model.entity.AppQrCode;
import az.fitnest.catalog.repository.AppQrCodeRepository;
import az.fitnest.catalog.repository.AppQrDailyScanRepository;
import az.fitnest.catalog.repository.GymEntranceHistoryRepository;
import az.fitnest.catalog.repository.GymRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DashboardGymServiceTest {

    private static final LocalDate FROM = LocalDate.of(2026, 11, 1);
    private static final LocalDate TO = LocalDate.of(2026, 11, 30);

    @Mock
    private GymEntranceHistoryRepository gymEntranceHistoryRepository;
    @Mock
    private GymRepository gymRepository;
    @Mock
    private AppQrCodeRepository appQrCodeRepository;
    @Mock
    private AppQrDailyScanRepository appQrDailyScanRepository;

    @InjectMocks
    private DashboardGymService service;

    @Test
    void obligations_sumResolveNamesAndCompareWithPreviousPeriod() {
        when(gymEntranceHistoryRepository.aggregateObligationsByGym(any(), any(), eq(List.of(99L))))
                .thenReturn(List.of(
                        new Object[]{1L, 5L, 100.0},
                        new Object[]{2L, 2L, 50.0}
                ));
        when(gymEntranceHistoryRepository.sumObligationByDay(
                eq(LocalDate.of(2026, 10, 2).atStartOfDay()), any(), eq(List.of(99L))))
                .thenReturn(List.<Object[]>of(
                        new Object[]{LocalDate.of(2026, 10, 2), 60.0},
                        new Object[]{LocalDate.of(2026, 10, 31), 40.0},
                        new Object[]{LocalDate.of(2026, 11, 1), 150.0}));
        when(gymRepository.findNamesByIdIn(List.of(1L, 2L)))
                .thenReturn(List.<Object[]>of(new Object[]{1L, "Alpha"}));

        DashboardGymObligationsResponse res = service.getObligations(FROM, TO, Set.of(99L));

        assertEquals(150.0, res.totalObligation());
        assertEquals(100.0, res.previousObligation());
        assertEquals(50.0, res.obligationDeltaPct());
        assertEquals("Alpha", res.gyms().get(0).gymName());
        assertEquals("Unknown Gym", res.gyms().get(1).gymName());
        assertEquals(30, res.sparkline().size());
        assertEquals(150.0, res.sparkline().get(0));
    }

    @Test
    void appQrGraphStartsAtTheFirstRecordedDay() {
        when(appQrCodeRepository.findAll()).thenReturn(List.of(
                AppQrCode.builder().mode("LIGHT").scanCount(812L).build()));
        when(appQrDailyScanRepository.findFirstDay()).thenReturn(LocalDate.of(2026, 11, 28));
        when(appQrDailyScanRepository.findByDay(eq("LIGHT"), any(), any())).thenReturn(List.<Object[]>of(
                new Object[]{LocalDate.of(2026, 11, 28), 3L}, new Object[]{LocalDate.of(2026, 11, 30), 2L}));

        DashboardQrSparklineResponse res = service.getQrSparkline(FROM, TO, Set.of());

        assertEquals(new AppQrScans(812, 5, null, List.of(3.0, 0.0, 2.0)), res.light());
        assertEquals(new AppQrScans(0, 0, null, List.of(0.0, 0.0, 0.0)), res.dark());
    }

    @Test
    void scansAreComparedOnlyWhenThePreviousPeriodWasRecorded() {
        when(gymEntranceHistoryRepository.countScansByDay(any(), any(), any())).thenReturn(List.<Object[]>of(
                new Object[]{LocalDate.of(2026, 10, 31), 10L}, new Object[]{LocalDate.of(2026, 11, 30), 12L}));
        when(appQrDailyScanRepository.findFirstDay()).thenReturn(LocalDate.of(2026, 10, 2));
        when(appQrDailyScanRepository.findByDay(any(), any(), any())).thenReturn(List.<Object[]>of(
                new Object[]{LocalDate.of(2026, 10, 2), 4L}, new Object[]{LocalDate.of(2026, 11, 1), 2L}));

        DashboardQrSparklineResponse res = service.getQrSparkline(FROM, TO, Set.of());

        assertEquals(12, res.totalScans());
        assertEquals(20.0, res.percentageChange());
        assertEquals(-50.0, res.light().deltaPct());
        assertEquals(30, res.light().sparkline().size());
    }

    @Test
    void topGyms_respectsLimit() {
        when(gymEntranceHistoryRepository.aggregateTopGymsByScans(any(), any(), any()))
                .thenReturn(List.of(
                        new Object[]{1L, 50L, 20L, 100.0},
                        new Object[]{2L, 40L, 15L, 50.0},
                        new Object[]{3L, 10L, 5L, 10.0}
                ));
        when(gymRepository.findWithListDetailsByIdIn(anyList())).thenReturn(List.of());

        DashboardTopGymsResponse res = service.getTopGyms(
                LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), 2, Set.of());

        assertEquals(2, res.gyms().size());
    }
}
