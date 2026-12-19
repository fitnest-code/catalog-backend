package az.fitnest.catalog.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import az.fitnest.catalog.client.OrderServiceGrpcClient;
import az.fitnest.order.grpc.PackageNameInfo;
import az.fitnest.order.grpc.SubscriptionPackageInfo;
import java.util.List;
import org.junit.jupiter.api.Test;

class PackageDirectoryTest {

    private final OrderServiceGrpcClient order = mock(OrderServiceGrpcClient.class);
    private final PackageDirectory directory = new PackageDirectory(order);

    private static PackageNameInfo info(long id, String name) {
        return PackageNameInfo.newBuilder().setPackageId(id).setName(name).build();
    }

    private static SubscriptionPackageInfo plan(long id, String name) {
        return SubscriptionPackageInfo.newBuilder().setPackageId(id).setName(name).build();
    }

    @Test
    void aFailedLookupIsNotCachedSoTheNextCallAsksAgain() {
        when(order.getPackageNamesByIds(anyList()))
                .thenThrow(new RuntimeException("order down"))
                .thenReturn(List.of(info(7, "Gold Plan")));

        assertThrows(RuntimeException.class, () -> directory.infosByIds(List.of(7L)));
        assertTrue(directory.knownInfosByIds(List.of(7L)).containsKey(7L));
        verify(order, times(2)).getPackageNamesByIds(anyList());
        // now cached
        directory.infosByIds(List.of(7L));
        verify(order, times(2)).getPackageNamesByIds(anyList());
    }

    @Test
    void knownInfosSwallowsFailureAndReturnsWhatIsCached() {
        when(order.getPackageNamesByIds(anyList())).thenThrow(new RuntimeException("down"));
        assertTrue(directory.knownInfosByIds(List.of(1L)).isEmpty());
    }

    @Test
    void plansAreCachedAndServedStaleOnFailureButNeverFailedFirst() {
        when(order.getGymPlans()).thenThrow(new RuntimeException("down"))
                .thenReturn(List.of(plan(1, "Bronze")));
        assertThrows(RuntimeException.class, directory::gymPlans);

        assertEquals(1, directory.gymPlans().size());
        directory.gymPlans();
        verify(order, times(2)).getGymPlans(); // one failed + one successful; the third call hit the cache
    }

    @Test
    void rankComesFromTheNameNotTheId() {
        when(order.getGymPlans()).thenReturn(List.of(plan(900, "Gümüş Plan"), plan(5, "ПЛАТИНА")));
        assertEquals(2, directory.rankOf(900L));
        assertEquals(4, directory.rankOf(5L));
    }

    @Test
    void packageSufficiencyUsesTierAndFallsBackToExactIdOnFailure() {
        when(order.getGymPlans()).thenReturn(List.of(plan(1, "Bronze"), plan(3, "GOLD")));
        assertTrue(directory.isPackageSufficient(3L, List.of(1L)));
        assertFalse(directory.isPackageSufficient(1L, List.of(3L)));

        PackageDirectory broken = new PackageDirectory(mock(OrderServiceGrpcClient.class));
        // mock returns null from getGymPlans -> failure path -> exact match only
        assertTrue(broken.isPackageSufficient(3L, List.of(3L)));
        assertFalse(broken.isPackageSufficient(3L, List.of(1L)));
    }
}
