package az.fitnest.catalog.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "One partner gym logo for the public landing page")
public record LandingGymLogoResponse(
        Long gymId,
        String name,
        @Schema(description = "Public media path of the logo")
        String logoUrl
) {
}
