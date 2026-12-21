package az.fitnest.catalog.dto.response;

/** One gym a partner (gym admin user) runs, with the role chosen for them there ("Super admin" / "Admin"). */
public record PartnerGymResponse(Long adminId, Long gymId, String gymName, String role) {}
