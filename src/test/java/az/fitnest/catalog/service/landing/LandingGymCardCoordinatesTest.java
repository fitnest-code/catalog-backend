package az.fitnest.catalog.service.landing;

import az.fitnest.catalog.dto.PaginatedResponse;
import az.fitnest.catalog.dto.response.GymMainPageResponse;
import az.fitnest.catalog.dto.response.LandingGymCardV2Response;
import az.fitnest.catalog.model.entity.Address;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.model.enums.GymStatus;
import az.fitnest.catalog.repository.GymRepository;
import az.fitnest.catalog.service.GymReadService;
import az.fitnest.catalog.service.LandingPublicService;
import az.fitnest.catalog.service.TranslationService;
import az.fitnest.catalog.service.impl.LandingPublicV2ServiceImpl;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LandingGymCardCoordinatesTest {

    @Test
    void cardsCarryCoordinatesAndSurviveAGymWithoutAnAddress() {
        Address address = new Address();
        address.setLatitude(40.4);
        address.setLongitude(49.8);
        GymReadService readService = mock(GymReadService.class);
        GymRepository repository = mock(GymRepository.class);
        when(readService.getGyms(any(), any(), any(), any(), any(), anyInt(), anyInt(), any(), any(), any()))
                .thenReturn(PaginatedResponse.<GymMainPageResponse>builder()
                        .items(List.of(item("1"), item("2"))).total(2).page(1).pageSize(100).build());
        when(repository.findActiveWithCategoriesByIdIn(any(), eq(GymStatus.ACTIVE)))
                .thenReturn(List.of(gym(1L, address), gym(2L, null)));

        List<LandingGymCardV2Response> cards = new LandingPublicV2ServiceImpl(
                readService, repository, mock(TranslationService.class), mock(LandingPublicService.class))
                .getGyms(1, 50, null, null, null, null, null).items();

        assertEquals(40.4, cards.get(0).latitude());
        assertEquals(49.8, cards.get(0).longitude());
        assertNull(cards.get(1).latitude());
    }

    private static GymMainPageResponse item(String id) {
        return new GymMainPageResponse(id, "Gym", null, 0, false, null, null, null, false, null, List.of(), null);
    }

    private static Gym gym(Long id, Address address) {
        Gym gym = new Gym();
        gym.setId(id);
        gym.setName("Gym");
        gym.setAddress(address);
        return gym;
    }
}
