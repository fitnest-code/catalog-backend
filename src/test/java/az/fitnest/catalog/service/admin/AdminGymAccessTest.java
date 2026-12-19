package az.fitnest.catalog.service.admin;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import az.fitnest.catalog.exception.ForbiddenException;
import az.fitnest.catalog.exception.ResourceNotFoundException;
import az.fitnest.catalog.exception.UnauthorizedException;
import az.fitnest.catalog.repository.GymAdminRepository;
import az.fitnest.catalog.repository.GymRepository;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

class AdminGymAccessTest {

    private final GymRepository gyms = mock(GymRepository.class);
    private final GymAdminRepository admins = mock(GymAdminRepository.class);
    private final AdminGymAccess access = new AdminGymAccess(gyms, admins);

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private void login(String role) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(7L, null, List.of(new SimpleGrantedAuthority(role))));
    }

    @Test
    void platformAdminPassesWithoutGrant() {
        login("ROLE_ADMIN");
        assertDoesNotThrow(() -> access.requireStaff(1L));
    }

    @Test
    void staffOfAnotherGymGets403() {
        login("ROLE_USER");
        when(admins.existsByGymIdAndUserId(2L, 7L)).thenReturn(false);
        assertThrows(ForbiddenException.class, () -> access.requireStaff(2L));
    }

    @Test
    void noAuthenticationIs401() {
        assertThrows(UnauthorizedException.class, () -> access.requireStaff(1L));
    }

    @Test
    void requireChecksAccessBeforeExistence() {
        login("ROLE_USER");
        when(admins.existsByGymIdAndUserId(99L, 7L)).thenReturn(false);
        assertThrows(ForbiddenException.class, () -> access.require(99L));
        login("ROLE_ADMIN");
        when(gyms.existsById(99L)).thenReturn(false);
        assertThrows(ResourceNotFoundException.class, () -> access.require(99L));
    }
}
