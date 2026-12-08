package az.fitnest.catalog.service;

import az.fitnest.catalog.client.OrderServiceGrpcClient;
import az.fitnest.catalog.service.impl.GymEntranceServiceImpl;
import az.fitnest.order.grpc.ActiveSubscriptionResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GymEntranceEligibilityHomeGymTest {

    @Mock
    OrderServiceGrpcClient orderServiceGrpcClient;

    @InjectMocks
    GymEntranceServiceImpl service;

    @Test
    void exhaustedLimitBlocksOnlyWithoutAHomeGym() {
        assertEquals(false, allowedWithNoRemainingVisits(false));
        assertEquals(true, allowedWithNoRemainingVisits(true));
    }

    private boolean allowedWithNoRemainingVisits(boolean homeGymMode) {
        when(orderServiceGrpcClient.getActiveSubscription(7L)).thenReturn(ActiveSubscriptionResponse.newBuilder()
                .setSubscriptionStatus("ACTIVE").setRemainingLimit(0).setHomeGymMode(homeGymMode).build());
        return service.checkGymEntranceEligibility(7L).allowed();
    }
}
