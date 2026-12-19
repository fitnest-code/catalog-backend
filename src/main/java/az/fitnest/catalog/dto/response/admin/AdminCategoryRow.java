package az.fitnest.catalog.dto.response.admin;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "One category card of the admin panel categories page")
public record AdminCategoryRow(
        long id,
        @Schema(description = "Name in the requested language, the base name when it is not translated") String name,
        String photoUrl,
        String iconUrl) {
}
