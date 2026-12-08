package az.fitnest.catalog.service.impl;

import az.fitnest.catalog.dto.response.LandingGymLogoResponse;
import az.fitnest.catalog.dto.response.LandingGymLogosResponse;
import az.fitnest.catalog.repository.GymImageRepository;
import az.fitnest.catalog.repository.projection.GymLogoProjection;
import az.fitnest.catalog.service.LandingGymLogoService;
import az.fitnest.catalog.util.PublicLandingMedia;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class LandingGymLogoServiceImpl implements LandingGymLogoService {

    private static final int MAX_LIMIT = 48;

    private final GymImageRepository gymImageRepository;

    @Override
    @Transactional(readOnly = true)
    @Cacheable(value = "landing-gym-logos", key = "#limit")
    public LandingGymLogosResponse getLogos(int limit) {
        int clamped = Math.min(Math.max(limit, 1), MAX_LIMIT);
        return new LandingGymLogosResponse(gymImageRepository.findActiveGymLogos(clamped).stream()
                .map(this::toResponse)
                // A non-media URL maps to null so private storage addresses are never exposed.
                .filter(logo -> logo.logoUrl() != null)
                // ArrayList, because the Redis serializer cannot read back immutable JDK lists.
                .collect(Collectors.toList()));
    }

    private LandingGymLogoResponse toResponse(GymLogoProjection logo) {
        return new LandingGymLogoResponse(
                logo.getGymId(), logo.getName(), PublicLandingMedia.toPublicUrl(logo.getUrl()));
    }
}
