package az.fitnest.catalog.dto.response.admin;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "One row of the admin panel gyms table")
public record AdminGymRow(
        long id,
        String name,
        @Schema(description = "City, district, address; null when the gym has no address") String fullAddress,
        @Schema(description = "First gym admin (Super admin / Admin); null when there is none") String ownerName,
        @Schema(allowableValues = {"ACTIVE", "INACTIVE"}) String status) {
}
