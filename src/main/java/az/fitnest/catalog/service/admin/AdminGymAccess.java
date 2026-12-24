package az.fitnest.catalog.service.admin;

import az.fitnest.catalog.exception.ForbiddenException;
import az.fitnest.catalog.exception.ResourceNotFoundException;
import az.fitnest.catalog.exception.UnauthorizedException;
import az.fitnest.catalog.repository.GymAdminRepository;
import az.fitnest.catalog.repository.GymRepository;
import az.fitnest.catalog.util.UserContext;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** Who may open a gym's admin pages: a platform admin, or staff of that gym only (same rule as GymEntranceServiceImpl). */
@Component
@RequiredArgsConstructor
public class AdminGymAccess {

    private final GymRepository gymRepository;
    private final GymAdminRepository gymAdminRepository;

    /** 403 for staff of another gym (checked first, so they cannot probe which ids exist), then 404 when the gym is gone. */
    public void require(long gymId) {
        requireStaff(gymId);
        if (!gymRepository.existsById(gymId)) throw new ResourceNotFoundException("GYM_NOT_FOUND", "error.gym_not_found");
    }

    /** Only the access rule, for callers that load the gym themselves (and report 404 on their own). */
    public void requireStaff(long gymId) {
        if (SecurityContextHolder.getContext().getAuthentication() == null) throw new UnauthorizedException("Unauthorized");
        if (!isPlatformAdmin()) {
            Long userId = UserContext.getCurrentUserId();
            if (userId == null || !gymAdminRepository.existsByGymIdAndUserId(gymId, userId)) {
                throw new ForbiddenException("You do not have access to this gym");
            }
        }
    }

    /** True for FitNest's own admins, false for staff of a gym. */
    public boolean isPlatformAdmin() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
    }
}
