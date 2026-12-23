package az.fitnest.catalog.service;

import az.fitnest.catalog.dto.*;
import az.fitnest.catalog.dto.request.*;
import az.fitnest.catalog.dto.response.*;
import java.util.List;
import java.util.Map;

public interface GymReadService {
    List<SupportedServiceResponse> getAllSupportedServices(Long gymId);
    PaginatedResponse<SupportedServiceResponse> getSupportedServicesPage(int page, int size, String search);
    List<SupportedServiceResponse> getSupportedServicesByNames(List<String> names);
    String getUserLanguage(Long userId);
    GymDetailResponse getGymDetail(Long userId, Long gymId);
    GymImageResponse getGymImages(Long gymId);
    PaginatedResponse<GymMainPageResponse> getGyms(Long userId, String q, String type, Long categoryId, Long subscriptionId, int page, int pageSize, Double userLat, Double userLng, String sortDir);
    PaginatedResponse<AdminGymResponse> getAllGymsAdmin(String query, String sort, int page, int pageSize);
    LocationResponse getGymLocation(Long gymId);
    GymCountResponse getGymCount(String type, Long subscriptionId, Long categoryId);
    GymTypeCountResponse getGymCountByType(String type);
    List<GymCategoryCountResponse> getGymCountByCategory();
    List<GymSubscriptionCountResponse> getGymCountBySubscription();
    az.fitnest.catalog.dto.response.GymInfoAdminResponse getGymDetailsAdmin(Long gymId);
    az.fitnest.catalog.dto.response.GymSubscriptionsAdminResponse getGymSubscriptions(Long gymId);
    GymTypeCountResponse getGymCountByGender(String gender);
    List<az.fitnest.catalog.dto.response.GymAdminResponse> getGymAdmins(Long gymId);
    PaginatedResponse<az.fitnest.catalog.dto.response.ReservationAdminResponse> getGymReservationsAdmin(Long gymId, az.fitnest.catalog.model.enums.ReservationStatus status, int page, int pageSize);

    az.fitnest.catalog.dto.response.ReservationDetailAdminResponse getReservationDetailAdmin(Long reservationId);

    az.fitnest.catalog.dto.response.ReservationStatsResponse getGymReservationStats(Long gymId);
    PaginatedResponse<az.fitnest.catalog.dto.response.LessonHourResponse> getGymLessonHoursAdmin(Long gymId, java.time.LocalDate startDate, java.time.LocalDate endDate, int page, int pageSize);
    az.fitnest.catalog.dto.response.LessonHourReservationCountsResponse getLessonHourReservationCounts(Long lessonHourId);
    az.fitnest.catalog.dto.response.GymWorkHoursAdminResponse getGymWorkHours(Long gymId);

    PaginatedResponse<az.fitnest.catalog.dto.response.ReservationAdminResponse> getAllReservationsAdmin(az.fitnest.catalog.model.enums.ReservationStatus status, int page, int pageSize);

    // V2 APIs
    GymDetailResponseV2 getGymDetailV2(Long userId, Long gymId);
    GymDetailResponseV3 getGymDetailV3(Long userId, Long gymId, Double lat, Double lng);
    PaginatedResponse<GymMainPageResponseV2> getGymsV2(Long userId, String q, String type, Long categoryId, Long subscriptionId, int page, int pageSize, Double userLat, Double userLng, String sortDir);
    GymInfoAdminResponseV2 getGymDetailsAdminV2(Long gymId);
    GymSubscriptionsAdminResponseV2 getGymSubscriptionsV2(Long gymId);

    // Pre-purchase home-gym read-only APIs
    GymListResponseV3 getGymsV3(Long userId, String q, String type, Long categoryId, Long subscriptionId,
                                int page, int pageSize, Double userLat, Double userLng, String sortDir,
                                Boolean homeEligible, Long packageId, String tier);
    GymDetailResponseV4 getGymDetailV4(Long userId, Long gymId);

    /** For callers that already loaded the gym with its details. */
    GymDetailResponseV4 getGymDetailV4(Long userId, az.fitnest.catalog.model.entity.Gym gym);
    SearchCategoriesResponse getSearchCategoriesV2();

    PaginatedResponse<LessonHourResponse> getGymLessonHoursArchiveAdmin(Long gymId, int page, int pageSize);
}
