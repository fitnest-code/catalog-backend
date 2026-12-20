package az.fitnest.catalog.landing.dto;

import java.util.List;

/** What a gym gives the holders of one plan: {@code membership} is the tier (bronze…platinum). */
public record LandingPlanServices(String membership, List<LandingCategory> services) {
}
