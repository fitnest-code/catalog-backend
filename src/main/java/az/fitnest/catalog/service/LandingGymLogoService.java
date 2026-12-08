package az.fitnest.catalog.service;

import az.fitnest.catalog.dto.response.LandingGymLogosResponse;

public interface LandingGymLogoService {

    LandingGymLogosResponse getLogos(int limit);
}
