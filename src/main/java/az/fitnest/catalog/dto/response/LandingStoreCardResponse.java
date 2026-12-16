package az.fitnest.catalog.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.util.List;

@Builder
@Schema(description = "Public FitStore card for homepage and store listing. No email.")
public record LandingStoreCardResponse(
        Long storeId,
        String name,
        String coverImageUrl,
        String city,
        String rayon,
        String addressText,
        String category,
        String phone,
        String workHoursText,
        List<String> discounts,
        Boolean isNew,
        String socialUrl,
        @Schema(description = "Which package gives which discount")
        List<LandingStoreDiscountResponse> packageDiscounts,
        Double latitude,
        Double longitude
) {
}
