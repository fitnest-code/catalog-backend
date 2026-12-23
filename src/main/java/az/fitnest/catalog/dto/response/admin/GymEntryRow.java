package az.fitnest.catalog.dto.response.admin;

/** One gym entrance in the admin entries table; scannedAt is an ISO-8601 local date-time, status SUCCESSFUL|UNSUCCESSFUL. */
public record GymEntryRow(long id, long userId, String fullName, String phone, String photoUrl, String scannedAt,
                          String status, String reason, double amount, String categoryName) {
}
