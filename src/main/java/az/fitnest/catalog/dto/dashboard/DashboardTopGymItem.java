package az.fitnest.catalog.dto.dashboard;

import java.util.Set;

public record DashboardTopGymItem(
        Long gymId,
        String gymName,
        String category,
        /** Plans that open this gym; order-backend owns their names. */
        Set<Long> packageIds,
        long qrCount,
        long uniqueCustomers,
        double amount,
        Double trendPct
) {}
