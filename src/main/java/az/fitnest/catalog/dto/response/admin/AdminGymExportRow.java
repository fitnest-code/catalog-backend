package az.fitnest.catalog.dto.response.admin;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "One row of the admin gyms export")
public record AdminGymExportRow(
        long id,
        String name,
        String fullAddress,
        String ownerName,
        @Schema(allowableValues = {"ACTIVE", "INACTIVE"}) String status,
        String phone,
        String email,
        List<String> mainCategories,
        List<String> subCategories) {
}
