package az.fitnest.catalog.dto.response.admin;

import java.util.List;

/** Gym entrance totals plus per-day trends (oldest first) for the window dateFrom..dateTo. */
public record GymEntrySummary(double totalProfit, long successful, long failed, boolean overridden, Trends trends,
                              String dateFrom, String dateTo) {

    public record Trends(List<Double> profit, List<Double> successful, List<Double> failed) {
    }
}
