package az.fitnest.catalog.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import az.fitnest.catalog.model.entity.Address;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.repository.GymRepository;
import az.fitnest.catalog.service.category.CategoryEntryPriceResolver;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

/** The validation every primary-gym scan (v4, v5, v6) goes through. */
class PrimaryGymCheckInTest {

    private final GymRepository gyms = mock(GymRepository.class);
    private final PrimaryGymCheckIn checkIn =
            new PrimaryGymCheckIn(gyms, mock(CategoryEntryPriceResolver.class), "http://order", "key");
    private final Gym gym = new Gym();

    PrimaryGymCheckInTest() {
        gym.setId(5L);
        gym.setQrCodeValue("5");
        Address address = new Address();
        address.setLatitude(40.4);
        address.setLongitude(49.8);
        gym.setAddress(address);
        when(gyms.findWithDetailsById(5L)).thenReturn(Optional.of(gym));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private HttpStatus statusOf(Runnable call) {
        return HttpStatus.valueOf(assertThrows(ResponseStatusException.class, call::run).getStatusCode().value());
    }

    @Test
    void anonymousIs401AndMissingKeyIs503() {
        assertEquals(HttpStatus.UNAUTHORIZED, statusOf(checkIn::requireUserAndConfig));

        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(9L, null, java.util.List.of()));
        assertEquals(9L, checkIn.requireUserAndConfig());
        PrimaryGymCheckIn noKey = new PrimaryGymCheckIn(gyms, mock(CategoryEntryPriceResolver.class), "http://order", "");
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, statusOf(noKey::requireUserAndConfig));
    }

    @Test
    void wrongQrUnknownGymAndDistanceAreRefused() {
        assertEquals(HttpStatus.FORBIDDEN, statusOf(() -> checkIn.validatedGym(5L, "6", 40.4, 49.8, null, false)));
        assertEquals(HttpStatus.NOT_FOUND, statusOf(() -> checkIn.validatedGym(6L, "5", 40.4, 49.8, null, false)));
        assertEquals(HttpStatus.FORBIDDEN, statusOf(() -> checkIn.validatedGym(5L, "5", 40.5, 49.8, null, false)));
        assertEquals(HttpStatus.FORBIDDEN, statusOf(() -> checkIn.validatedGym(5L, "5", null, null, null, false)));
    }

    @Test
    void validScanReturnsTheGym() {
        assertSame(gym, checkIn.validatedGym(5L, "5", 40.4, 49.8, null, false));
    }
}
