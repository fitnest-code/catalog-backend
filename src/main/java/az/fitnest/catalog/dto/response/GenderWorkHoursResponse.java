package az.fitnest.catalog.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Hours of a gym that has only separate hours for women and men, each in the format of {@code workHoursText}. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record GenderWorkHoursResponse(String women, String men) {
}
