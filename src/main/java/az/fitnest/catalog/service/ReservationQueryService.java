package az.fitnest.catalog.service;

import az.fitnest.catalog.dto.*;
import az.fitnest.catalog.dto.request.*;
import az.fitnest.catalog.dto.response.*;
import az.fitnest.catalog.model.entity.Trainer;
import az.fitnest.catalog.model.entity.TrainerReservationDate;
import az.fitnest.catalog.model.enums.ReservationStatus;
import java.time.LocalDate;
import java.util.List;

public interface ReservationQueryService {
    List<ReservationLessonResponse> getLessonsForReservation(Long gymId, Long categoryId);
    List<ReservationTeacherResponse> getTrainersForLesson(Long gymId, Long categoryId, Long lessonTypeId);
    List<DayAvailabilityResponse> getAvailabilityForTeacher(Long userId, Long gymId, Long categoryId, Long lessonTypeId, Long trainerId);
    ReservationRuleResponse getRules(Long gymId, Long categoryId, Long lessonId);
    List<ReservationResponse> getMyReservations(Long userId, int page, int pageSize, ReservationStatus status);
    ReservationPreviewResponse getReservationPreview(Long sessionId);
    GymReservationStatusResponse getGymReservationStatus(Long gymId);
}
