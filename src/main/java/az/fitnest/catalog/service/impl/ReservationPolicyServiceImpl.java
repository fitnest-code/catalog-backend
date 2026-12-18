package az.fitnest.catalog.service.impl;

import az.fitnest.catalog.client.OrderServiceGrpcClient;
import az.fitnest.catalog.client.UserServiceGrpcClient;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.model.entity.Reservation;
import az.fitnest.catalog.model.entity.TrainerReservationDate;
import az.fitnest.catalog.model.enums.ReservationStatus;
import az.fitnest.catalog.exception.BadRequestException;
import az.fitnest.order.grpc.ActiveSubscriptionResponse;
import az.fitnest.catalog.client.CachedUser;
import az.fitnest.catalog.configuration.ReservationBookingProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.time.Clock;

@Service
@RequiredArgsConstructor
public class ReservationPolicyServiceImpl implements az.fitnest.catalog.service.ReservationPolicyService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ReservationPolicyServiceImpl.class);

    private final OrderServiceGrpcClient orderServiceClient;
    private final az.fitnest.catalog.service.PackageDirectory packageDirectory;
    private final Clock clock;
    private final ReservationBookingProperties bookingProperties;

    public void validateReservationAllowed(Long userId, Gym gym, TrainerReservationDate session) {
        if (az.fitnest.catalog.util.UserContext.isTestUser()) {
            return;
        }
        if (!Boolean.TRUE.equals(gym.getIsReservationEnabled())) {
            throw new BadRequestException("RESERVATION_MODULE_NOT_ENABLED", "error.reservation_module_not_enabled");
        }

        ActiveSubscriptionResponse subscription = orderServiceClient.getActiveSubscription(userId);
        String subStatus = subscription.getSubscriptionStatus();
        if (az.fitnest.catalog.util.SubscriptionStatusRule.isFrozen(subStatus)) {
            throw new BadRequestException("SUBSCRIPTION_FROZEN", "error.reservation.subscription_frozen");
        }
        if (!az.fitnest.catalog.util.SubscriptionStatusRule.isActive(subStatus)) {
            throw new BadRequestException("SUBSCRIPTION_NOT_ELIGIBLE", "error.subscription_not_eligible");
        }

        long userPackageId = subscription.getPackageId();
        java.util.List<Long> gymPackageIds = gym.getSubscriptions().stream()
                .map(s -> s.getPackageId())
                .filter(java.util.Objects::nonNull)
                .toList();

        boolean isPackageSupported = packageDirectory.isPackageSufficient(userPackageId, gymPackageIds);

        if (!isPackageSupported) {
            throw new BadRequestException("SUBSCRIPTION_NOT_ELIGIBLE", "error.gym_not_supported");
        }

        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime sessionStart = LocalDateTime.of(session.getDate(), session.getStartTime());
        if (sessionStart.isBefore(now)) {
            throw new BadRequestException("SESSION_EXPIRED", "error.session_expired");
        }

        LocalDateTime cutoff = now.plusHours(bookingProperties.getMinHoursBeforeStart());
        if (sessionStart.isBefore(cutoff)) {
            throw new BadRequestException("BOOKING_RESTRICTED", "error.booking_must_be_2_hours_before");
        }
    }

    public boolean isFreeCancellationAllowed(Reservation reservation) {
        LocalDateTime sessionStart = LocalDateTime.of(
                reservation.getReservationDate().getDate(),
                reservation.getReservationDate().getStartTime()
        );

        long hoursUntilSession = ChronoUnit.HOURS.between(LocalDateTime.now(clock), sessionStart);
        return hoursUntilSession >= 12;
    }

    public void validateCancellationAllowed(Reservation reservation) {
        if (Boolean.TRUE.equals(reservation.getAttended())) {
            throw new BadRequestException("CANCELLATION_NOT_ALLOWED", "error.cancellation_not_allowed");
        }

        if (reservation.getStatus() != ReservationStatus.PENDING && reservation.getStatus() != ReservationStatus.APPROVED) {
            throw new BadRequestException("CANCELLATION_NOT_ALLOWED", "error.cancellation_not_allowed");
        }

        LocalDateTime sessionStart = LocalDateTime.of(
                reservation.getReservationDate().getDate(),
                reservation.getReservationDate().getStartTime()
        );

        long hoursUntilSession = ChronoUnit.HOURS.between(LocalDateTime.now(clock), sessionStart);
        if (hoursUntilSession < 12) {
            throw new BadRequestException("CANCELLATION_DISABLED", "error.cancellation_disabled_less_than_12_hours");
        }
    }
}
