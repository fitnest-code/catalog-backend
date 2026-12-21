package az.fitnest.catalog.service.admin;

import az.fitnest.catalog.dto.response.PartnerGymResponse;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.model.entity.GymAdmin;
import az.fitnest.catalog.repository.GymAdminRepository;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PartnerGymsServiceTest {

    private static GymAdmin admin(long id, Long gymId, String gymName, String role) {
        GymAdmin a = new GymAdmin();
        a.setId(id);
        a.setRole(role);
        if (gymId != null) {
            Gym g = new Gym();
            g.setId(gymId);
            g.setName(gymName);
            a.setGym(g);
        }
        return a;
    }

    @Test
    void superAdminGymsComeFirstThenByName() {
        GymAdminRepository repo = mock(GymAdminRepository.class);
        when(repo.findAllByUserIdIn(List.of(7L))).thenReturn(List.of(
                admin(1, 10L, "Zirvə", "Admin"),
                admin(2, 11L, "Atlas", "Admin"),
                admin(3, 12L, "Mars", "Super admin"),
                admin(4, null, null, "Admin")));

        List<PartnerGymResponse> gyms = new PartnerGymsService(repo).gymsOf(7L);

        assertThat(gyms).extracting(PartnerGymResponse::gymName).containsExactly("Mars", "Atlas", "Zirvə");
        assertThat(gyms.get(0)).isEqualTo(new PartnerGymResponse(3L, 12L, "Mars", "Super admin"));
    }

    @Test
    void noAdminRowsMeansNoGyms() {
        GymAdminRepository repo = mock(GymAdminRepository.class);
        when(repo.findAllByUserIdIn(List.of(8L))).thenReturn(List.of());
        assertThat(new PartnerGymsService(repo).gymsOf(8L)).isEmpty();
    }
}
