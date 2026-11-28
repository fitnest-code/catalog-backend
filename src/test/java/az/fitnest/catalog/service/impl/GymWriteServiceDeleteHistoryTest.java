package az.fitnest.catalog.service.impl;

import az.fitnest.catalog.repository.GymEntranceHistoryRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

/**
 * Hesabatlar Sıfırla used to pass the report entry-tier packageId; history rows store
 * the member subscription id — package-scoped delete was a silent no-op (204, 0 rows).
 */
@ExtendWith(MockitoExtension.class)
class GymWriteServiceDeleteHistoryTest {

    @Mock
    private GymEntranceHistoryRepository gymEntranceHistoryRepository;

    @InjectMocks
    private GymWriteServiceImpl gymWriteService;

    @Test
    void deleteGymEntranceHistory_clearsEntireGym_ignoringPackageId() {
        gymWriteService.deleteGymEntranceHistory(252L, 1L);

        verify(gymEntranceHistoryRepository).deleteByGymId(252L);
        verifyNoMoreInteractions(gymEntranceHistoryRepository);
    }

    @Test
    void deleteGymEntranceHistory_clearsEntireGym_whenPackageIdZero() {
        gymWriteService.deleteGymEntranceHistory(252L, 0L);

        verify(gymEntranceHistoryRepository).deleteByGymId(252L);
        verifyNoMoreInteractions(gymEntranceHistoryRepository);
    }
}
