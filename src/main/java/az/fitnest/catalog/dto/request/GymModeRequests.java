package az.fitnest.catalog.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/** Bodies sent by the gym admin mode of the mobile apps. */
public final class GymModeRequests {

    public static final int MAX_SLOTS = 12;

    private GymModeRequests() {
    }

    public record Reason(@NotBlank @Size(max = 100) String reason) {
    }

    /** One lesson is created for every date. */
    public record NewLessons(@NotNull Long lessonTypeId, Long trainerId,
                             @NotEmpty @Size(max = 31) List<@NotNull LocalDate> dates,
                             @NotNull LocalTime startTime, @NotNull LocalTime endTime,
                             @NotNull @Min(1) @Max(MAX_SLOTS) Integer maxSlots) {
    }

    public record EditLesson(@NotNull Long lessonTypeId, Long trainerId, @NotNull LocalDate date,
                             @NotNull LocalTime startTime, @NotNull LocalTime endTime,
                             @NotNull @Min(1) @Max(MAX_SLOTS) Integer maxSlots) {
    }

    /** Plain text per language; an empty EN or RU shows customers the AZ text. */
    public record Rules(@NotBlank @Size(max = 5000) String az, @Size(max = 5000) String en, @Size(max = 5000) String ru) {
    }
}
