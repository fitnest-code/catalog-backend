package az.fitnest.catalog.dto.response.admin;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.Map;

@Schema(description = "A category for the admin edit window: names in every language and its lesson types")
public record AdminCategoryDetail(
        long id,
        @Schema(description = "Language code (AZ is the base name) to name") Map<String, String> names,
        String photoUrl,
        String iconUrl,
        List<AdminCategoryLessonType> lessonTypes) {
}
