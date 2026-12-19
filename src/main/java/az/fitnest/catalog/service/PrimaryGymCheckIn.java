package az.fitnest.catalog.service;

import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.repository.GymRepository;
import az.fitnest.catalog.service.category.CategoryEntryPriceResolver;
import az.fitnest.catalog.service.category.GymCategoryOfferingsService;
import az.fitnest.catalog.util.GeoDistance;
import az.fitnest.catalog.util.UserContext;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * What every primary-gym scan (v4, v5, v6) shares: the caller/config checks, QR + location + category validation,
 * and the call to order-backend with its error mapping. The versions only differ in pricing and the order endpoint.
 */
@Component
public class PrimaryGymCheckIn {

  private final GymRepository gyms;
  private final CategoryEntryPriceResolver categoryResolver;
  private final RestTemplate http;
  private final String orderBase;
  private final String primaryKey;

  public PrimaryGymCheckIn(
      GymRepository gyms,
      CategoryEntryPriceResolver categoryResolver,
      @Value("${order.backend.url:http://order-backend:8080}") String orderBase,
      @Value("${primary-gym.internal-key:}") String primaryKey) {
    this.gyms = gyms;
    this.categoryResolver = categoryResolver;
    this.orderBase = orderBase;
    this.primaryKey = primaryKey;
    var factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(Duration.ofSeconds(2));
    factory.setReadTimeout(Duration.ofSeconds(8));
    this.http = new RestTemplate(factory);
  }

  /** The signed-in user; 401 when anonymous, 503 when the internal key is not configured. */
  public Long requireUserAndConfig() {
    Long userId = UserContext.getCurrentUserId();
    if (userId == null) {
      throw error(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
    }
    if (primaryKey.isBlank()) {
      throw error(HttpStatus.SERVICE_UNAVAILABLE, "PRIMARY_GYM_NOT_CONFIGURED");
    }
    return userId;
  }

  /**
   * Loads the gym and checks the QR value, that the user stands within entrance distance, and the category.
   *
   * @param requireCategoryWhenNeeded gyms with subcategories / several categories must receive a categoryId
   *     (v5+); v4 passes false so its behaviour is unchanged.
   */
  public Gym validatedGym(
      Long gymId, String qrCodeValue, Double lat, Double lng, Long categoryId, boolean requireCategoryWhenNeeded) {
    Gym gym =
        gyms.findWithDetailsById(gymId).orElseThrow(() -> error(HttpStatus.NOT_FOUND, "GYM_NOT_FOUND"));
    // Match the QR value stored by the gym QR generator.
    if (!Objects.equals(qrCodeValue, gym.getQrCodeValue()) && !Objects.equals(qrCodeValue, gym.getQrCodeToken())) {
      throw error(HttpStatus.FORBIDDEN, "INVALID_QR_CODE");
    }
    var address = gym.getAddress();
    if (!GeoDistance.isValidCoordinate(lat, lng)
        || address == null
        || !GeoDistance.isValidCoordinate(address.getLatitude(), address.getLongitude())) {
      throw error(HttpStatus.FORBIDDEN, "LOCATION_REQUIRED");
    }
    double distanceMeters = GeoDistance.haversineMeters(lat, lng, address.getLatitude(), address.getLongitude());
    if (distanceMeters > GeoDistance.MAX_ENTRANCE_DISTANCE_METERS) {
      throw error(HttpStatus.FORBIDDEN, "TOO_FAR_FROM_GYM");
    }
    if (categoryId != null) {
      categoryResolver.requireOwnedCategory(gym, categoryId);
    } else if (requireCategoryWhenNeeded && GymCategoryOfferingsService.categorySelectionRequired(gym)) {
      throw error(HttpStatus.BAD_REQUEST, "CATEGORY_ID_REQUIRED");
    }
    return gym;
  }

  /** POSTs the check-in to order-backend; its refusal code is passed on, any other failure is a 503. */
  public Object post(String path, Long userId, Map<String, Object> payload) {
    var headers = new HttpHeaders();
    headers.set("X-User-Id", userId.toString());
    headers.set("X-Primary-Gym-Key", primaryKey);
    try {
      return http.exchange(orderBase + path, HttpMethod.POST, new HttpEntity<>(payload, headers), Object.class)
          .getBody();
    } catch (HttpStatusCodeException e) {
      String reason = "CHECKIN_REJECTED";
      try {
        var body = new com.fasterxml.jackson.databind.ObjectMapper().readTree(e.getResponseBodyAsString());
        reason = body.path("error").path("code").asText(reason);
      } catch (Exception ignored) {
      }
      throw new ResponseStatusException(e.getStatusCode(), reason, e);
    } catch (Exception e) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "CHECKIN_UNAVAILABLE", e);
    }
  }

  private static ResponseStatusException error(HttpStatus status, String reason) {
    return new ResponseStatusException(status, reason);
  }
}
