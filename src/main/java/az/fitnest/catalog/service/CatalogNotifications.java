package az.fitnest.catalog.service;

import az.fitnest.catalog.client.CachedUser;
import az.fitnest.catalog.client.NotificationsServiceGrpcClient;
import az.fitnest.catalog.client.UserServiceGrpcClient;
import az.fitnest.catalog.model.entity.GymAdmin;
import az.fitnest.catalog.model.entity.Reservation;
import az.fitnest.catalog.model.entity.Review;
import az.fitnest.catalog.model.entity.TrainerReservationDate;
import az.fitnest.catalog.model.enums.ReservationStatus;
import az.fitnest.catalog.repository.GymAdminRepository;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Every push text catalog sends lives here (AZ/EN/RU in one place) together with the user-language lookup and the
 * "after commit, off the request thread, never break the caller" delivery. Moving the texts to notifications-backend is a later step.
 */
@Component
@RequiredArgsConstructor
public class CatalogNotifications {

    private final NotificationsServiceGrpcClient notifications;
    private final UserServiceGrpcClient users;
    private final GymAdminRepository gymAdminRepository;

    /** Push to the member when an admin approves or rejects their reservation; other statuses send nothing. */
    public void reservationDecided(Reservation reservation, ReservationStatus newStatus, String reason) {
        if (reservation == null || reservation.getUserId() == null) {
            return;
        }
        String gymName = reservation.getGym() != null ? reservation.getGym().getName() : "";
        String lessonName = reservation.getLessonType() != null ? reservation.getLessonType()
                : (reservation.getCategory() != null ? reservation.getCategory().getName() : "Məşq");
        String title;
        String body;
        if (newStatus == ReservationStatus.REJECTED) {
            boolean hasReason = reason != null && !reason.trim().isEmpty();
            switch (languageOf(reservation.getUserId())) {
                case "EN" -> {
                    title = "Reservation Not Approved";
                    body = hasReason
                            ? String.format("%s - %s reservation was not approved. Reason: %s", gymName, lessonName, reason)
                            : String.format("%s - %s reservation was not approved.", gymName, lessonName);
                }
                case "RU" -> {
                    title = "Бронирование отклонено";
                    body = hasReason
                            ? String.format("%s - %s ваше бронирование не одобрено. Причина: %s", gymName, lessonName, reason)
                            : String.format("%s - %s ваше бронирование не одобрено.", gymName, lessonName);
                }
                default -> {
                    title = "Rezervasiya təsdiq edilmədi";
                    body = hasReason
                            ? String.format("%s - %s rezervasiyanız təsdiq edilmədi. Səbəb: %s", gymName, lessonName, reason)
                            : String.format("%s - %s rezervasiyanız təsdiq edilmədi.", gymName, lessonName);
                }
            }
        } else if (newStatus == ReservationStatus.APPROVED) {
            switch (languageOf(reservation.getUserId())) {
                case "EN" -> {
                    title = "Reservation Confirmed";
                    body = String.format("Your reservation for %s - %s has been successfully confirmed!", gymName, lessonName);
                }
                case "RU" -> {
                    title = "Бронирование подтверждено";
                    body = String.format("Ваше бронирование %s - %s успешно подтверждено!", gymName, lessonName);
                }
                default -> {
                    title = "Rezervasiya təsdiqləndi";
                    body = String.format("%s - %s rezervasiyanız uğurla təsdiqləndi!", gymName, lessonName);
                }
            }
        } else {
            return;
        }
        pushToUser(reservation.getUserId(), title, body);
    }

    /** Push to the member when the lesson hour they booked is cancelled. */
    public void lessonHourCancelled(Reservation r, TrainerReservationDate session) {
        if (r == null || r.getUserId() == null) {
            return;
        }
        String gymName = r.getGym() != null ? r.getGym().getName() : "";
        DateTimeFormatter dateFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy");
        DateTimeFormatter timeFormatter = DateTimeFormatter.ofPattern("HH:mm");
        String dateStr = session.getDate() != null ? session.getDate().format(dateFormatter) : "";
        String start = session.getStartTime() != null ? session.getStartTime().format(timeFormatter) : "";
        String end = session.getEndTime() != null ? session.getEndTime().format(timeFormatter) : "";
        String title;
        String body;
        switch (languageOf(r.getUserId())) {
            case "EN" -> {
                title = "Lesson hour cancelled";
                body = String.format("The lesson hour at %s on %s between %s-%s has been cancelled, please sign up for another hour", gymName, dateStr, start, end);
            }
            case "RU" -> {
                title = "Занятие отменено";
                body = String.format("Занятие в %s %s с %s по %s отменено, пожалуйста, запишитесь на другое время", gymName, dateStr, start, end);
            }
            default -> {
                title = "Dərs saatı ləğv edildi";
                body = String.format("%s -da %s tarixində %s-%s arası dərs saatı ləğv edilmişdir,xahiş edirik digər saatlardan biri üçün məşqə yazılasınız", gymName, dateStr, start, end);
            }
        }
        pushToUser(r.getUserId(), title, body);
    }

    /** Push to the member when the gym cancels a reservation it had approved. */
    public void reservationCancelledByGym(Reservation r, String reason) {
        String what = r.getGym().getName() + " - " + (r.getLessonType() != null ? r.getLessonType() : "Məşq");
        String when = when(r.getReservationDate());
        switch (languageOf(r.getUserId())) {
            case "EN" -> pushToUser(r.getUserId(), "Reservation cancelled",
                    String.format("The gym cancelled your reservation %s (%s). Reason: %s", what, when, reason));
            case "RU" -> pushToUser(r.getUserId(), "Бронирование отменено",
                    String.format("Зал отменил ваше бронирование %s (%s). Причина: %s", what, when, reason));
            default -> pushToUser(r.getUserId(), "Rezervasiya ləğv edildi",
                    String.format("Zal rezervasiyanızı ləğv etdi: %s (%s). Səbəb: %s", what, when, reason));
        }
    }

    /** Push to the member when the lesson they booked gets another time, trainer or type. */
    public void lessonHourChanged(Reservation r, TrainerReservationDate session) {
        String what = r.getGym().getName() + " - " + r.getLessonType();
        String when = when(session);
        switch (languageOf(r.getUserId())) {
            case "EN" -> pushToUser(r.getUserId(), "Your lesson has changed", String.format("%s is now on %s", what, when));
            case "RU" -> pushToUser(r.getUserId(), "Занятие изменено", String.format("%s: теперь %s", what, when));
            default -> pushToUser(r.getUserId(), "Dərsinizdə dəyişiklik var", String.format("%s: yeni vaxt %s", what, when));
        }
    }

    private static String when(TrainerReservationDate s) {
        DateTimeFormatter time = DateTimeFormatter.ofPattern("HH:mm");
        return s.getDate().format(DateTimeFormatter.ofPattern("dd.MM.yyyy")) + ", " + s.getStartTime().format(time) + "-" + s.getEndTime().format(time);
    }

    /** Push to the author when a moderator approves or rejects their review. */
    public void reviewDecided(Review review, boolean approved) {
        if (review == null || review.getUserId() == null) {
            return;
        }
        String gymName = review.getGym() != null ? review.getGym().getName() : "";
        String title;
        String body;
        switch (languageOf(review.getUserId())) {
            case "EN" -> {
                title = approved ? "Review Approved" : "Review Rejected";
                body = String.format(approved ? "Your review for %s has been approved." : "Your review for %s has been rejected.", gymName);
            }
            case "RU" -> {
                title = approved ? "Отзыв одобрен" : "Отзыв отклонен";
                body = String.format(approved ? "Ваш отзыв о спортзале %s был одобрен." : "Ваш отзыв о спортзале %s был отклонен.", gymName);
            }
            default -> {
                title = approved ? "Rəyiniz təsdiqləndi" : "Rəyiniz rədd edildi";
                body = String.format(approved ? "Sizin %s idman zalına yazdığınız rəy təsdiqləndi." : "Sizin %s idman zalına yazdığınız rəy rədd edildi.", gymName);
            }
        }
        pushToUser(review.getUserId(), title, body);
    }

    /** Push to every admin of the gym when a member books a lesson (AZ only: staff app). */
    public void newReservationForGymAdmins(Reservation reservation) {
        if (reservation == null || reservation.getGym() == null) {
            return;
        }
        Long gymId = reservation.getGym().getId();
        String lessonName = reservation.getLessonType() != null ? reservation.getLessonType()
                : (reservation.getCategory() != null ? reservation.getCategory().getName() : "Dərs");
        String dateStr = reservation.getReservationDate() != null && reservation.getReservationDate().getDate() != null
                ? reservation.getReservationDate().getDate().toString() : "";
        String timeStr = reservation.getReservationDate() != null && reservation.getReservationDate().getStartTime() != null
                ? reservation.getReservationDate().getStartTime().toString() : "";
        String title = "Yeni Rezervasiya";
        String body = String.format("Yeni rezervasiya: %s - %s (%s %s)", reservation.getGym().getName(), lessonName, dateStr, timeStr);
        afterCommit(() -> CompletableFuture.runAsync(() -> {
            try {
                List<GymAdmin> admins = gymAdminRepository.findByGymId(gymId);
                if (admins != null) {
                    for (GymAdmin admin : admins) {
                        if (admin.getUserId() != null) {
                            notifications.sendPushNotification(admin.getUserId(), title, body);
                        }
                    }
                }
            } catch (Exception e) {
                // A failed push must never break the booking.
            }
        }));
    }

    /** "AZ", "EN" or "RU"; AZ when the user or their language is unknown. */
    private String languageOf(Long userId) {
        try {
            CachedUser user = users.getUserById(userId);
            if (user != null && user.getLanguage() != null && !user.getLanguage().isEmpty()) {
                return user.getLanguage().toUpperCase();
            }
        } catch (Exception e) {
            // fall through to AZ
        }
        return "AZ";
    }

    private void pushToUser(Long userId, String title, String body) {
        afterCommit(() -> CompletableFuture.runAsync(() -> {
            try {
                notifications.sendPushNotification(userId, title, body);
            } catch (Exception e) {
                // A failed push must never break the caller.
            }
        }));
    }

    private static void afterCommit(Runnable task) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }
}
