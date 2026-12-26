package az.fitnest.catalog.dto.response;

import az.fitnest.catalog.dto.v4.GymMembershipPolicyV4.Tier;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

/** A gym or a store on the map of the apps, with what its card shows. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record MapPlaceResponse(
        Kind kind,
        long id,
        String name,
        @Schema(description = "Loqo") String coverImageUrl,
        @Schema(description = "Zalın içəridən şəklinin fayl ID-si") String imageId,
        String address,
        double latitude,
        double longitude,
        @Schema(description = "Yalnız zal") Double stars,
        boolean isNew,
        @Schema(description = "Yalnız zal: zala buraxan ən aşağı paket") Tier minTier,
        @Schema(description = "Yalnız zal: əsas zal seçmək üçün ən aşağı paket; əsas zal ola bilmirsə göndərilmir") Tier homeGymTier,
        @Schema(description = "Yalnız mağaza: ən böyük endirim, faizlə") Integer discountPercent,
        @Schema(description = "Yalnız mağaza: kart açanda gedilən link") String socialUrl,
        boolean isSaved,
        @Schema(description = "Yalnız zal: iş saatları, Azərbaycan dilində") String workHoursText,
        GenderWorkHoursResponse workHoursByGender
) {
    public enum Kind { GYM, STORE }

    public MapPlaceResponse saved() {
        return new MapPlaceResponse(kind, id, name, coverImageUrl, imageId, address, latitude, longitude, stars, isNew,
                minTier, homeGymTier, discountPercent, socialUrl, true, workHoursText, workHoursByGender);
    }
}
