package az.fitnest.catalog.service;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import az.fitnest.catalog.client.CachedUser;
import az.fitnest.catalog.client.NotificationsServiceGrpcClient;
import az.fitnest.catalog.client.UserServiceGrpcClient;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.model.entity.Reservation;
import az.fitnest.catalog.model.enums.ReservationStatus;
import az.fitnest.catalog.repository.GymAdminRepository;
import org.junit.jupiter.api.Test;

class CatalogNotificationsTest {

    private final NotificationsServiceGrpcClient push = mock(NotificationsServiceGrpcClient.class);
    private final UserServiceGrpcClient users = mock(UserServiceGrpcClient.class);
    private final CatalogNotifications notifications =
            new CatalogNotifications(push, users, mock(GymAdminRepository.class));

    private Reservation reservation() {
        Gym gym = new Gym();
        gym.setName("Volan");
        Reservation r = new Reservation();
        r.setUserId(5L);
        r.setGym(gym);
        r.setLessonType("Yoga");
        return r;
    }

    private void language(String lang) {
        CachedUser user = mock(CachedUser.class);
        when(user.getLanguage()).thenReturn(lang);
        when(users.getUserById(5L)).thenReturn(user);
    }

    @Test
    void approvalIsSentInTheUsersLanguage() {
        language("ru");
        notifications.reservationDecided(reservation(), ReservationStatus.APPROVED, null);
        verify(push, timeout(2000)).sendPushNotification(5L, "Бронирование подтверждено",
                "Ваше бронирование Volan - Yoga успешно подтверждено!");
    }

    @Test
    void rejectionWithReasonDefaultsToAzerbaijaniWhenLanguageUnknown() {
        when(users.getUserById(5L)).thenThrow(new RuntimeException("down"));
        notifications.reservationDecided(reservation(), ReservationStatus.REJECTED, "Dolu");
        verify(push, timeout(2000)).sendPushNotification(5L, "Rezervasiya təsdiq edilmədi",
                "Volan - Yoga rezervasiyanız təsdiq edilmədi. Səbəb: Dolu");
    }

    @Test
    void otherStatusesSendNothing() {
        notifications.reservationDecided(reservation(), ReservationStatus.CANCELLED, null);
        verify(push, never()).sendPushNotification(eq(5L), anyString(), anyString());
    }
}
