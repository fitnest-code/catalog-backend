package az.fitnest.catalog.service.admin;

import az.fitnest.catalog.dto.response.PartnerGymResponse;
import az.fitnest.catalog.repository.GymAdminRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;

/** The gyms a user is an admin of. Identity gives every gym admin ROLE_GYM_SUPER_ADMIN, so the role picked per gym lives here. */
@Service
@RequiredArgsConstructor
public class PartnerGymsService {

    private final GymAdminRepository gymAdminRepository;

    @Transactional(readOnly = true)
    public List<PartnerGymResponse> gymsOf(Long userId) {
        // One query: the gym is fetched with the admin row.
        return gymAdminRepository.findAllByUserIdIn(List.of(userId)).stream()
                .filter(a -> a.getGym() != null)
                .map(a -> new PartnerGymResponse(a.getId(), a.getGym().getId(), a.getGym().getName(), a.getRole()))
                .sorted(Comparator.comparing((PartnerGymResponse g) -> !isSuper(g.role())).thenComparing(PartnerGymResponse::gymName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)))
                .toList();
    }

    static boolean isSuper(String role) {
        return role != null && role.trim().equalsIgnoreCase("Super admin");
    }
}
