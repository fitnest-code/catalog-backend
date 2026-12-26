package az.fitnest.catalog.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import java.util.List;

@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public record GymMainPageResponseV2(
        String gymId,
        String name,
        String coverImageUrl,
        double stars,
        boolean isNew,
        String location,
        String city,
        Double distanceKm,
        boolean isSaved,
        List<CategoryResponse> categories,
        List<GymPlanItemResponseV2> supportedSubscriptions,
        String workHoursText,
        GenderWorkHoursResponse workHoursByGender,
        // File ids of interior photos (at most one): iOS shows it instead of asking /gyms/{id}/images per card.
        List<String> imageIds
) {}
