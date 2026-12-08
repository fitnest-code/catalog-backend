package az.fitnest.catalog.service.landing;

import az.fitnest.catalog.configuration.RedisConfig;
import az.fitnest.catalog.dto.response.LandingGymLogosResponse;
import az.fitnest.catalog.repository.GymImageRepository;
import az.fitnest.catalog.repository.projection.GymLogoProjection;
import az.fitnest.catalog.service.impl.LandingGymLogoServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LandingGymLogoServiceTest {

    private final GymImageRepository repository = mock(GymImageRepository.class);
    private final LandingGymLogoServiceImpl service = new LandingGymLogoServiceImpl(repository);

    @Test
    void clampsLimitHidesNonMediaUrlsAndSurvivesTheRedisCache() {
        List<GymLogoProjection> rows = List.of(logo(1L, "A", "123"), logo(2L, "B", "https://private/x.png"));
        when(repository.findActiveGymLogos(48)).thenReturn(rows);

        LandingGymLogosResponse result = service.getLogos(1000);

        assertEquals(1, result.items().size());
        assertEquals("/api/v1/public/landing/media/123", result.items().get(0).logoUrl());

        ObjectMapper mapper = ReflectionTestUtils.invokeMethod(new RedisConfig(), "redisObjectMapper");
        var serializer = new GenericJackson2JsonRedisSerializer(mapper);
        assertEquals(result, serializer.deserialize(serializer.serialize(result)));
    }

    private static GymLogoProjection logo(Long id, String name, String url) {
        GymLogoProjection row = mock(GymLogoProjection.class);
        when(row.getGymId()).thenReturn(id);
        when(row.getName()).thenReturn(name);
        when(row.getUrl()).thenReturn(url);
        return row;
    }
}
