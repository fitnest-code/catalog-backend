package az.fitnest.catalog.landing.dto;

public record LandingStats(
        long gymCount,
        long storeCount,
        long trainerCount,
        long platinumGymCount,
        int packageCount,
        int monthlyVisitLimit
) {
}
