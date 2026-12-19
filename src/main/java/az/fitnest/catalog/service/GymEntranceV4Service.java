package az.fitnest.catalog.service;

import jakarta.validation.constraints.*;
import java.util.LinkedHashMap;
import org.springframework.stereotype.Service;


@Service
public class GymEntranceV4Service {
  private final PrimaryGymCheckIn checkIn;

  public GymEntranceV4Service(PrimaryGymCheckIn checkIn) {
    this.checkIn = checkIn;
  }

  public record Scan(
      @NotNull @Positive Long gymId,
      @NotBlank String qrCodeValue,
      @NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
      @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng,
      @NotBlank @Size(max = 100) String requestId,
      @NotNull Boolean isFirstVisitToGym,
      /** v5 category picker; null for v4 clients (body field is optional). */
      @Positive Long categoryId) {

    /** Keeps the original v4 six-argument shape for existing callers. */
    public Scan(
        Long gymId,
        String qrCodeValue,
        Double lat,
        Double lng,
        String requestId,
        Boolean isFirstVisitToGym) {
      this(gymId, qrCodeValue, lat, lng, requestId, isFirstVisitToGym, null);
    }
  }

  public Object scan(Scan input) {
    return scan(input, false);
  }

  /**
   * @param requireCategoryWhenNeeded v5 primary-scan: gyms with subcategories / several categories must
   *     receive a categoryId. v4 passes false so its behaviour is unchanged.
   */
  public Object scan(Scan input, boolean requireCategoryWhenNeeded) {
    Long userId = checkIn.requireUserAndConfig();
    checkIn.validatedGym(
        input.gymId(), input.qrCodeValue(), input.lat(), input.lng(), input.categoryId(), requireCategoryWhenNeeded);
    // categoryId is only forwarded when present so v4 order-backend payloads stay identical.
    var payload = new LinkedHashMap<String, Object>();
    payload.put("gymId", input.gymId());
    payload.put("requestId", input.requestId());
    if (input.categoryId() != null) payload.put("categoryId", input.categoryId());
    return checkIn.post("/api/v4/internal/primary-gym/check-ins", userId, payload);
  }
}
