package az.fitnest.catalog.dto.dashboard;

import java.util.List;

public record DashboardQrSparklineResponse(
        long totalScans,
        Double percentageChange,
        boolean isPositiveTrend,
        List<Double> sparkline,
        AppQrScans light,
        AppQrScans dark,
        String dateFrom,
        String dateTo
) {
    /**
     * Scans of the app download QR. Days are only recorded since the daily table exists, so the graph
     * starts at the first recorded day and the change needs a fully recorded period before this one.
     */
    public record AppQrScans(long total, long inPeriod, Double deltaPct, List<Double> sparkline) {}
}
