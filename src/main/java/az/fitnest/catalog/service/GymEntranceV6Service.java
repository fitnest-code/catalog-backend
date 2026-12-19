package az.fitnest.catalog.service;

import az.fitnest.catalog.client.OrderServiceGrpcClient;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.service.category.CategoryEntryPriceResolver;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * v6 primary QR entrance: resolves MAIN/SUB, single-entry price for SUB, then calls order
 * {@code /api/v6/internal/primary-gym/check-ins}. Leaves v4/v5 entrance services untouched.
 */
@Service
public class GymEntranceV6Service {

  private final PrimaryGymCheckIn checkIn;
  private final CategoryEntryPriceResolver categoryResolver;
  private final GymMembershipPolicyV4Service membershipPolicies;
  private final OrderServiceGrpcClient orderClient;

  public GymEntranceV6Service(
      PrimaryGymCheckIn checkIn,
      CategoryEntryPriceResolver categoryResolver,
      GymMembershipPolicyV4Service membershipPolicies,
      OrderServiceGrpcClient orderClient) {
    this.checkIn = checkIn;
    this.categoryResolver = categoryResolver;
    this.membershipPolicies = membershipPolicies;
    this.orderClient = orderClient;
  }

  public record Scan(
      @NotNull @Positive Long gymId,
      @NotBlank String qrCodeValue,
      @NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
      @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng,
      @NotBlank @Size(max = 100) String requestId,
      @NotNull Boolean isFirstVisitToGym,
      @Positive Long categoryId) {}

  public Object primaryScan(Scan input) {
    Long userId = checkIn.requireUserAndConfig();
    Gym gym =
        checkIn.validatedGym(input.gymId(), input.qrCodeValue(), input.lat(), input.lng(), input.categoryId(), true);

    String role = resolveRole(gym, input.categoryId());
    var active = orderClient.getActiveSubscription(userId);
    String status = active == null ? null : active.getSubscriptionStatus();
    if (active == null
        || active.getPackageId() <= 0
        || status == null
        || !az.fitnest.catalog.util.SubscriptionStatusRule.isActiveOrFinished(status)) {
      throw error(HttpStatus.CONFLICT, "NO_ACTIVE_SUBSCRIPTION");
    }
    long packageId = active.getPackageId();

    BigDecimal entryPrice;
    BigDecimal monthlyPrice = null;
    if ("SUB".equals(role)) {
      var prices = categoryResolver.resolve(gym, packageId, input.categoryId());
      if (prices.singlePrice() == null) {
        throw error(HttpStatus.CONFLICT, "CATEGORY_PRICE_NOT_CONFIGURED");
      }
      entryPrice = BigDecimal.valueOf(prices.singlePrice());
    } else {
      var quote =
          membershipPolicies.quote(
              gym.getId(), packageId, LocalDateTime.now(GymMembershipPolicyV4Service.ZONE));
      if (quote == null || !quote.allowed() || quote.entryPrice() == null) {
        throw error(HttpStatus.CONFLICT, "PRICE_NOT_CONFIGURED");
      }
      entryPrice = quote.entryPrice();
      monthlyPrice = quote.primaryMonthlyPrice();
    }

    var payload = new LinkedHashMap<String, Object>();
    payload.put("gymId", input.gymId());
    payload.put("requestId", input.requestId());
    if (input.categoryId() != null) {
      payload.put("categoryId", input.categoryId());
    }
    payload.put("categoryRole", role);
    payload.put("entryPrice", entryPrice);
    if (monthlyPrice != null) {
      payload.put("monthlyPrice", monthlyPrice);
    }
    return checkIn.post("/api/v6/internal/primary-gym/check-ins", userId, payload);
  }

  static String resolveRole(Gym gym, Long categoryId) {
    if (categoryId == null) {
      return "MAIN";
    }
    if (CategoryEntryPriceResolver.subCategoryIds(gym).contains(categoryId)) {
      return "SUB";
    }
    return "MAIN";
  }

  private static ResponseStatusException error(HttpStatus status, String reason) {
    return new ResponseStatusException(status, reason);
  }
}
