package az.fitnest.catalog.landing.dto;

import java.util.List;

/** A gym's hours by who they are for; a kind the gym does not have is empty. */
public record LandingWorkHours(List<String> general, List<String> women, List<String> men) {
}
