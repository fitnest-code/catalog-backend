package az.fitnest.catalog.dto.dashboard;

import java.util.List;

public record DashboardGymObligationsResponse(
        double totalObligation,
        /** Obligation of the equally long period just before this one. */
        double previousObligation,
        Double obligationDeltaPct,
        List<DashboardGymObligationItem> gyms,
        List<Double> sparkline,
        String dateFrom,
        String dateTo
) {}
