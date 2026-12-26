package az.fitnest.catalog.service.impl;

import az.fitnest.catalog.client.OrderServiceGrpcClient;
import az.fitnest.catalog.exception.BadRequestException;
import az.fitnest.catalog.model.entity.*;
import az.fitnest.catalog.model.enums.ReservationStatus;
import az.fitnest.catalog.repository.*;
import az.fitnest.catalog.service.CatalogNotifications;
import az.fitnest.catalog.service.ReservationAuditService;
import az.fitnest.catalog.service.admin.AdminGymAccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** A customer must get the held visit back when the gym cancels: by cancelling the reservation or deleting the lesson. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ReservationCancelByGymTest {

    @Mock private ReservationRepository reservationRepository;
    @Mock private TrainerReservationDateRepository lessonRepository;
    @Mock private GymRepository gymRepository;
    @Mock private OrderServiceGrpcClient order;
    @Mock private AdminGymAccess access;
    @Mock private ReservationAuditService audit;
    @Mock private CatalogNotifications notifications;
    @InjectMocks private ReservationCommandServiceImpl reservations;
    @InjectMocks private GymWriteServiceImpl gyms;

    private TrainerReservationDate lesson;
    private Reservation reservation;

    @BeforeEach
    void setUp() {
        Gym gym = new Gym();
        gym.setId(7L);
        lesson = TrainerReservationDate.builder().gymId(7L).date(LocalDate.now().plusDays(2))
                .startTime(LocalTime.of(10, 0)).endTime(LocalTime.of(11, 0)).emptySpaces(8).build();
        reservation = Reservation.builder().userId(5L).gym(gym).reservationDate(lesson).status(ReservationStatus.APPROVED).build();
        when(reservationRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(reservation));
        when(reservationRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(lessonRepository.findById(3L)).thenReturn(Optional.of(lesson));
        when(reservationRepository.findByReservationDateId(3L)).thenReturn(List.of(reservation));
    }

    @Test
    void cancellingGivesTheVisitBackOnceAndSaysWhy() {
        reservations.cancelApprovedByGym(1L, "Məşqçi xəstədir");
        assertEquals(ReservationStatus.CANCELLED, reservation.getStatus());
        assertEquals("Məşqçi xəstədir", reservation.getCancelReasonText());
        assertThrows(BadRequestException.class, () -> reservations.cancelApprovedByGym(1L, "again"));
        verify(order, times(1)).restoreSession(5L);
        verify(notifications).reservationCancelledByGym(reservation, "Məşqçi xəstədir");
    }

    @Test
    void usedOrFinishedReservationsCannotBeCancelled() {
        reservation.setAttended(true);
        assertThrows(BadRequestException.class, () -> reservations.cancelApprovedByGym(1L, "x"));
        reservation.setAttended(false);
        lesson.setDate(LocalDate.now().minusDays(1));
        assertThrows(BadRequestException.class, () -> reservations.cancelApprovedByGym(1L, "x"));
        verifyNoInteractions(order);
    }

    @Test
    void deletingALessonGivesUnusedVisitsBack() {
        gyms.deleteLessonHourAdmin(3L);
        assertEquals(ReservationStatus.CANCELLED, reservation.getStatus());
        verify(order).restoreSession(5L);
    }

    @Test
    void deletingALessonKeepsVisitsThatWereUsed() {
        reservation.setAttended(true);
        gyms.deleteLessonHourAdmin(3L);
        verify(order, never()).restoreSession(any());
    }

    @Test
    void deletingAFinishedLessonLeavesItsReservationsToTheScheduler() {
        lesson.setDate(LocalDate.now().minusDays(1));
        gyms.deleteLessonHourAdmin(3L);
        assertEquals(ReservationStatus.APPROVED, reservation.getStatus());
        verify(order, never()).restoreSession(any());
    }
}
