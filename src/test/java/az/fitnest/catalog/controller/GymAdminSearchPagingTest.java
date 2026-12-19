package az.fitnest.catalog.controller;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import az.fitnest.catalog.dto.PaginatedResponse;
import az.fitnest.catalog.dto.SortDirection;
import az.fitnest.catalog.service.GymEntranceService;
import az.fitnest.catalog.service.GymReadService;
import az.fitnest.catalog.service.GymTrainerService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class GymAdminSearchPagingTest {
    @Mock GymReadService read;
    @Mock GymEntranceService entrance;
    @Mock GymTrainerService trainers;
    @InjectMocks GymAdminController controller;

    @Test
    void servicesWithoutPageOrNamesKeepOldList() {
        when(read.getAllSupportedServices(null)).thenReturn(List.of());
        assertSame(read.getAllSupportedServices(null), controller.getSupportedServices(null, null, 12, "x", null).getBody());
    }

    @Test
    void servicesPageAndNames() {
        PaginatedResponse<?> p = PaginatedResponse.builder().build();
        when(read.getSupportedServicesPage(2, 12, "sac")).thenAnswer(i -> p);
        assertSame(p, controller.getSupportedServices(null, 2, 12, "sac", null).getBody());
        // comma list and repeated params are flattened
        controller.getSupportedServices(null, null, 12, null, List.of("a,b", "c"));
        verify(read).getSupportedServicesByNames(List.of("a", "b", "c"));
    }

    @Test
    void qrHistoryPagedOnlyWhenPageGiven() {
        controller.getUserQrScanHistory(1L, "q", "date_desc", null, 10);
        verify(entrance).getUserQrScanHistoryAdmin(1L, "q", "date_desc");
        controller.getUserQrScanHistory(1L, "q", "date_desc", 2, 10);
        verify(entrance).getUserQrScanHistoryAdminPage(1L, "q", "date_desc", 2, 10);
        verifyNoMoreInteractions(entrance);
    }

    @Test
    void trainersPassSearchAndCapPageSize() {
        controller.getTrainersV2(5L, 1, 500, SortDirection.ASC, "İsmayıl");
        verify(trainers).getTrainersV2(5L, 1, 100, "asc", "İsmayıl");
    }
}
