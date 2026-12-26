package az.fitnest.catalog.service.impl;

import az.fitnest.catalog.dto.request.ReservationRuleUpdateRequest;
import az.fitnest.catalog.dto.*;
import az.fitnest.catalog.dto.request.*;
import az.fitnest.catalog.dto.response.*;
import az.fitnest.catalog.dto.request.ReservationStatusUpdateRequest;
import az.fitnest.catalog.model.entity.*;
import az.fitnest.catalog.model.enums.ReservationStatus;
import az.fitnest.catalog.repository.*;
import az.fitnest.catalog.exception.BadRequestException;
import az.fitnest.catalog.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import az.fitnest.catalog.service.ReservationPolicyService;
import az.fitnest.catalog.service.ReservationAvailabilityService;
import az.fitnest.catalog.service.ReservationAuditService;
import az.fitnest.catalog.service.CancellationReasonService;
import az.fitnest.catalog.service.TranslationService;
import az.fitnest.catalog.client.OrderServiceGrpcClient;
import az.fitnest.catalog.client.NotificationsServiceGrpcClient;
import az.fitnest.catalog.client.UserServiceGrpcClient;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronization;

@Service
@RequiredArgsConstructor
public class ReservationCommandServiceImpl implements az.fitnest.catalog.service.ReservationCommandService {

    private final ReservationRepository reservationRepository;
    private final GymRepository gymRepository;
    private final TrainerRepository trainerRepository;
    private final LessonTypeRepository lessonTypeRepository;
    private final CategoryRepository categoryRepository;
    private final TrainerReservationDateRepository sessionRepository;
    private final ReservationPolicyService policyService;
    private final ReservationAvailabilityService availabilityService;
    private final ReservationAuditService auditService;
    private final CancellationReasonService reasonService;
    private final ReservationRuleRepository ruleRepository;
    private final OrderServiceGrpcClient orderServiceClient;
    private final az.fitnest.catalog.service.admin.AdminGymAccess adminGymAccess;
    private final az.fitnest.catalog.service.CatalogNotifications catalogNotifications;
    private final TranslationService translationService;

    @Transactional
    public Reservation createReservation(Long userId, Long gymId, Long categoryId, Long lessonId, Long trainerId, Long sessionId) {
        Gym gym = gymRepository.findById(gymId)
                .orElseThrow(() -> new ResourceNotFoundException("GYM_NOT_FOUND", "error.gym_not_found"));

        TrainerReservationDate session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new ResourceNotFoundException("SESSION_NOT_FOUND", "error.session_not_found"));

        policyService.validateReservationAllowed(userId, gym, session);

        if (lessonId != null && session.getClassType() != null && !session.getClassType().getId().equals(lessonId)) {
            throw new BadRequestException("LESSON_SESSION_MISMATCH", "error.lesson_session_mismatch");
        }

        if (!az.fitnest.catalog.util.UserContext.isTestUser() && lessonId != null && reservationRepository.existsByUserIdAndClassTypeIdAndReservationDateDateAndStatusIn(userId, lessonId, session.getDate(),
                List.of(ReservationStatus.PENDING, ReservationStatus.APPROVED))) {
            throw new BadRequestException("DUPLICATE_DAILY_RESERVATION", "error.duplicate_daily_reservation");
        }

        if (!session.getGymId().equals(gymId)) {
            throw new BadRequestException("INVALID_SESSION_REFERENCE", "error.invalid_session_reference");
        }

        if (trainerId != null && session.getTrainer() != null && !session.getTrainer().getId().equals(trainerId)) {
            throw new BadRequestException("INVALID_SESSION_REFERENCE", "error.invalid_session_reference");
        }

        Category category = null;
        if (categoryId != null) {
            category = categoryRepository.findById(categoryId)
                    .orElseThrow(() -> new ResourceNotFoundException("CATEGORY_NOT_FOUND", "error.category_not_found"));

            final Long requestedCategoryId = category.getId();
            boolean gymHasCategory = gym.getCategories().stream()
                    .anyMatch(c -> c.getId().equals(requestedCategoryId));
            if (!gymHasCategory) {
                throw new BadRequestException("CATEGORY_NOT_ASSIGNED_TO_GYM", "error.category_not_assigned_to_gym");
            }
        }

        LessonType classType = null;
        if (lessonId != null) {
            classType = lessonTypeRepository.findById(lessonId)
                    .orElseThrow(() -> new ResourceNotFoundException("CLASS_TYPE_NOT_FOUND", "error.class_type_not_found"));
        } else if (session.getClassType() != null) {
            classType = session.getClassType();
        }

        if (category == null && classType != null) {
            category = resolveCategoryForLessonType(gym, classType);
        }

        Trainer trainer = null;
        if (trainerId != null) {
            trainer = trainerRepository.findById(trainerId).orElse(null);
        } else if (session.getTrainer() != null) {
            trainer = session.getTrainer();
        }

        Reservation reservation = Reservation.builder()
                .userId(userId)
                .gym(gym)
                .trainer(trainer)
                .category(category)
                .classType(classType)
                .lessonType(classType != null ? classType.getName() : null)
                .reservationDate(session)
                .status(ReservationStatus.PENDING)
                .build();

        orderServiceClient.freezeSession(userId);

        reservation = reservationRepository.save(reservation);

        auditService.log(reservation.getId(), userId, "CREATE", null, "PENDING", null);

        catalogNotifications.newReservationForGymAdmins(reservation);

        return reservation;
    }

    @Transactional
    public void cancelReservation(Long sessionId, Long userId, String reasonCode, String additionalNote) {
        Reservation reservation = reservationRepository.findFirstByUserIdAndReservationDateIdAndStatusIn(
                        userId, sessionId, List.of(ReservationStatus.PENDING, ReservationStatus.APPROVED))
                .orElseThrow(() -> new ResourceNotFoundException("RESERVATION_NOT_FOUND", "error.reservation_not_found"));

        policyService.validateCancellationAllowed(reservation);

        var reason = reasonService.getByCode(reasonCode);

        String finalNote = additionalNote;
        if (!"OTHER".equalsIgnoreCase(reasonCode)) {
            finalNote = null;
        }

        if (Boolean.TRUE.equals(reason.getRequiresComment()) && (finalNote == null || finalNote.trim().isEmpty())) {
            throw new BadRequestException("CANCEL_COMMENT_REQUIRED", "error.cancel_comment_required");
        }

        String oldStatus = reservation.getStatus().name();
        reservation.setStatus(ReservationStatus.CANCELLED);
        reservation.setCancelledAt(LocalDateTime.now());
        reservation.setCancelReasonCode(reasonCode);
        reservation.setCancelAdditionalNote(finalNote);

        reservationRepository.save(reservation);

        if (!Boolean.TRUE.equals(reservation.getAttended()) &&
            (oldStatus.equals(ReservationStatus.APPROVED.name()) || oldStatus.equals(ReservationStatus.PENDING.name()))) {
            orderServiceClient.restoreSession(userId);
        }

        auditService.log(reservation.getId(), userId, "CANCEL", oldStatus, "CANCELLED", reasonCode);
    }

    @Transactional
    public void updateReservationStatus(Long reservationId, ReservationStatusUpdateRequest request) {
        updateReservationStatus(reservationId, request.getStatus(), null);
    }

    @Override
    @Transactional
    public void updateReservationStatus(Long reservationId, ReservationStatus status, String reason) {
        Reservation reservation = reservationRepository.findByIdForUpdate(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("RESERVATION_NOT_FOUND", "error.reservation_not_found"));

        adminGymAccess.requireStaff(reservation.getGym().getId());

        String oldStatus = reservation.getStatus().name();
        reservation.setStatus(status);
        if (status == ReservationStatus.CANCELLED || status == ReservationStatus.REJECTED) {
            reservation.setCancelReasonText(reason);
            reservation.setCancelledAt(LocalDateTime.now());
        } else if (status == ReservationStatus.APPROVED) {
            reservation.setApprovedAt(LocalDateTime.now());
        }
        reservation = reservationRepository.save(reservation);

        if (!Boolean.TRUE.equals(reservation.getAttended()) &&
            (oldStatus.equals(ReservationStatus.APPROVED.name()) || oldStatus.equals(ReservationStatus.PENDING.name())) &&
            (status == ReservationStatus.CANCELLED || status == ReservationStatus.REJECTED)) {
            orderServiceClient.restoreSession(reservation.getUserId());
        }

        auditService.log(reservationId, null, "UPDATE_STATUS", oldStatus, status.name(), "Admin update");

        if (status == ReservationStatus.REJECTED || status == ReservationStatus.APPROVED) {
            catalogNotifications.reservationDecided(reservation, status, reason);
        }
    }

    @Transactional
    public void approveReservation(Long reservationId) {
        Reservation reservation = reservationRepository.findByIdForUpdate(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("RESERVATION_NOT_FOUND", "error.reservation_not_found"));

        adminGymAccess.requireStaff(reservation.getGym().getId());

        if (reservation.getStatus() != ReservationStatus.PENDING) {
            throw new BadRequestException("INVALID_STATUS", "error.reservation_not_pending");
        }

        String oldStatus = reservation.getStatus().name();
        reservation.setStatus(ReservationStatus.APPROVED);
        reservation.setApprovedAt(LocalDateTime.now());
        reservation = reservationRepository.save(reservation);

        auditService.log(reservationId, null, "APPROVE", oldStatus, "APPROVED", "Admin approval");

        catalogNotifications.reservationDecided(reservation, ReservationStatus.APPROVED, null);
    }

    @Transactional
    public void rejectReservation(Long reservationId, String reason) {
        Reservation reservation = reservationRepository.findByIdForUpdate(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("RESERVATION_NOT_FOUND", "error.reservation_not_found"));

        adminGymAccess.requireStaff(reservation.getGym().getId());

        if (reservation.getStatus() != ReservationStatus.PENDING) {
            throw new BadRequestException("INVALID_STATUS", "error.reservation_not_pending");
        }

        String oldStatus = reservation.getStatus().name();
        reservation.setStatus(ReservationStatus.REJECTED);
        reservation.setCancelledAt(LocalDateTime.now());
        reservation.setCancelReasonText(reason);
        reservation = reservationRepository.save(reservation);

        if (!Boolean.TRUE.equals(reservation.getAttended())) {
            orderServiceClient.restoreSession(reservation.getUserId());
        }

        auditService.log(reservationId, null, "REJECT", oldStatus, "REJECTED", reason);

        catalogNotifications.reservationDecided(reservation, ReservationStatus.REJECTED, reason);
    }

    @Override
    @Transactional
    public void cancelApprovedByGym(Long reservationId, String reason) {
        Reservation reservation = reservationRepository.findByIdForUpdate(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("RESERVATION_NOT_FOUND", "error.reservation_not_found"));

        adminGymAccess.requireStaff(reservation.getGym().getId());

        TrainerReservationDate lesson = reservation.getReservationDate();
        boolean over = !LocalDateTime.of(lesson.getDate(), lesson.getEndTime())
                .isAfter(LocalDateTime.now(java.time.ZoneId.of("Asia/Baku")));
        if (reservation.getStatus() != ReservationStatus.APPROVED || Boolean.TRUE.equals(reservation.getAttended()) || over) {
            throw new BadRequestException("CANCELLATION_NOT_ALLOWED", "error.cancellation_not_allowed");
        }

        reservation.setStatus(ReservationStatus.CANCELLED);
        reservation.setCancelledAt(LocalDateTime.now());
        reservation.setCancelReasonText(reason);
        reservation = reservationRepository.save(reservation);

        orderServiceClient.restoreSession(reservation.getUserId());

        auditService.log(reservationId, null, "GYM_CANCEL", "APPROVED", "CANCELLED", reason);

        catalogNotifications.reservationCancelledByGym(reservation, reason);
    }

    @Transactional
    public void saveOrUpdateRules(Long gymId, Long categoryId, Long lessonId, ReservationRuleUpdateRequest request) {
        Gym gym = gymRepository.findById(gymId)
                .orElseThrow(() -> new ResourceNotFoundException("GYM_NOT_FOUND", "error.gym_not_found"));
        
        Category category = null;
        if (categoryId != null) {
            category = categoryRepository.findById(categoryId)
                    .orElseThrow(() -> new ResourceNotFoundException("CATEGORY_NOT_FOUND", "error.category_not_found"));
        }
        
        LessonType lessonType = null;
        if (lessonId != null) {
            lessonType = lessonTypeRepository.findById(lessonId)
                    .orElseThrow(() -> new ResourceNotFoundException("LESSON_TYPE_NOT_FOUND", "error.class_type_not_found"));
        }

        List<ReservationRule> existingRules;
        if (categoryId != null && lessonId != null) {
            existingRules = ruleRepository.findByGymIdAndCategoryIdAndLessonTypeIdAndStatus(gymId, categoryId, lessonId, "ACTIVE");
        } else {
            existingRules = ruleRepository.findByGymIdAndCategoryIdIsNullAndLessonTypeIsNullAndStatus(gymId, "ACTIVE");
        }

        ReservationRule rule;
        if (!existingRules.isEmpty()) {
            rule = existingRules.get(0);
            rule.setDescription(request.getHtmlContent());
        } else {
            String title = (lessonType != null) ? "Rules for " + lessonType.getName() : "Rules for " + gym.getName();
            rule = ReservationRule.builder()
                    .gym(gym)
                    .category(category)
                    .lessonType(lessonType)
                    .title(title)
                    .description(request.getHtmlContent())
                    .status("ACTIVE")
                    .build();
        }
        rule = ruleRepository.save(rule);
        translationService.copyAzForProperNouns("RESERVATION_RULE", String.valueOf(rule.getId()), "description", request.getHtmlContent());
    }

    /**
     * A lesson type may belong to several categories; prefer the one that is
     * actually assigned to the gym.
     */
    private Category resolveCategoryForLessonType(Gym gym, LessonType lessonType) {
        if (lessonType.getCategories() == null || lessonType.getCategories().isEmpty()) {
            return null;
        }
        return gym.getCategories().stream()
                .filter(c -> lessonType.getCategories().stream().anyMatch(lc -> lc.getId().equals(c.getId())))
                .findFirst()
                .orElse(lessonType.getCategories().iterator().next());
    }

}
