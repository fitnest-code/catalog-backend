package az.fitnest.catalog.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import az.fitnest.catalog.client.CachedUser;
import az.fitnest.catalog.client.UserServiceGrpcClient;
import az.fitnest.catalog.model.entity.GymEntranceHistory;
import az.fitnest.catalog.repository.GymEntranceHistoryRepository;
import az.fitnest.catalog.repository.GymRepository;
import az.fitnest.catalog.service.impl.GymEntranceServiceImpl;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class GymEntranceHistoryBatchUsersTest {

    @Mock GymRepository gymRepository;
    @Mock GymEntranceHistoryRepository history;
    @Mock UserServiceGrpcClient users;
    @Mock TranslationService translationService;
    @InjectMocks GymEntranceServiceImpl service;

    private GymEntranceHistory row(long id, long userId) {
        return GymEntranceHistory.builder().userId(userId).gymId(3L).status("ELIGIBLE")
                .scanDate(LocalDateTime.of(2026, 12, 1, 10, 0)).build();
    }

    @Test
    void namesOfAWholeEntranceListComeFromOneBatchedCall() {
        when(gymRepository.existsById(3L)).thenReturn(true);
        when(history.findByGymIdOrderByScanDateDesc(3L)).thenReturn(List.of(row(1, 10), row(2, 10), row(3, 11)));
        when(users.getUsersByIds(List.of(10L, 11L))).thenReturn(Map.of(
                10L, CachedUser.builder().userId(10L).firstName("Aysel").lastName("M").build()));

        var rows = service.getGymEntranceHistory(3L);

        assertEquals("Aysel", rows.get(0).firstName());
        assertEquals("Aysel", rows.get(1).firstName());
        // user 11 could not be resolved: same fallback as a failed single lookup
        assertEquals("User", rows.get(2).firstName());
        assertEquals("11", rows.get(2).lastName());
        verify(users, times(1)).getUsersByIds(List.of(10L, 11L));
    }
}
