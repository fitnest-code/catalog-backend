package az.fitnest.catalog.dto.dashboard;

import java.time.LocalDateTime;

/** {@code amount} is what the gym gets for this entry. */
public record DashboardGymEntryRecord(Long userId, LocalDateTime scannedAt, double amount) {}
