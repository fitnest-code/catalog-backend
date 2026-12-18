package az.fitnest.catalog.dto.response.admin;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.Map;

@Schema(description = "A lesson type of a category with its name in every language")
public record AdminCategoryLessonType(
        long id,
        @Schema(description = "Language code (AZ is the base name) to name") Map<String, String> names) {
}
