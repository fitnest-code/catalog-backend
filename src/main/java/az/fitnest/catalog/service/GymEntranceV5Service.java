package az.fitnest.catalog.service;

import az.fitnest.catalog.client.OrderServiceGrpcClient;
import az.fitnest.catalog.dto.response.GymEntranceEligibilityResponse;
import az.fitnest.catalog.dto.response.GymEntranceScanResponse;
import az.fitnest.catalog.dto.v5.GymEntranceEligibilityRequestV5;
import az.fitnest.catalog.dto.v5.GymEntranceEligibilityResponseV5;
import az.fitnest.catalog.dto.v5.GymEntranceScanRequestV5;
import az.fitnest.catalog.dto.v5.GymEntranceScanResponseV5;
import az.fitnest.catalog.model.entity.Category;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.model.entity.GymEntranceHistory;
import az.fitnest.catalog.repository.GymEntranceHistoryRepository;
import az.fitnest.catalog.repository.GymRepository;
import az.fitnest.catalog.service.category.CategoryEntryPriceResolver;
import az.fitnest.catalog.service.category.GymCategoryOfferingsService;
import az.fitnest.catalog.service.homegym.HomeGymRuleService;
import az.fitnest.catalog.service.impl.GymEntranceServiceImpl;
import az.fitnest.catalog.util.UserContext;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * v5 QR entrance. Delegates all rule/limit/check-in logic to the classic {@link GymEntranceService}; this
 * layer only adds category validation (picker required when the gym has subs / several categories) and the
 * category-aware response envelope. Old v1/v4 entrance contracts stay untouched.
 */
@Service
@RequiredArgsConstructor
public class GymEntranceV5Service {

    private static final int CATEGORY_CHANGE_SECONDS = 7;

    private final GymEntranceService gymEntranceService;
    private final GymRepository gymRepository;
    private final GymCategoryOfferingsService offerings;
    private final CategoryEntryPriceResolver priceResolver;
    private final OrderServiceGrpcClient orderServiceGrpcClient;
    private final GymEntranceHistoryRepository historyRepository;
    private final HomeGymRuleService homeGymRuleService;

    @Transactional(readOnly = true)
    public GymEntranceEligibilityResponseV5 checkEligibility(Object principal, GymEntranceEligibilityRequestV5 request) {
        GymEntranceEligibilityResponse base = gymEntranceService.checkGymEntranceEligibility(principal);

        Long gymId = null;
        if (request != null) {
            gymId = request.gymId() != null
                    ? request.gymId()
                    : GymEntranceServiceImpl.extractGymIdFromQr(request.qrCodeValue());
        }
        Gym gym = gymId == null ? null : gymRepository.findWithDetailsById(gymId).orElse(null);
        if (gym == null) {
            // Gym-agnostic call (same as v1): nothing to pick from yet.
            return new GymEntranceEligibilityResponseV5(
                    base.allowed(), base.reason(), base.reasonCode(), null, false, List.of());
        }
        String lang = UserContext.getUserLanguage();
        Long userId = UserContext.extractUserId(principal);
        // Null when unknown: the picker then shows no package hint, and the scan itself decides.
        var access = offerings.categoryAccess(gym, base.packageId());
        Long lastCategoryId = historyRepository
                .findFirstByUserIdAndGymIdAndStatusInAndCategoryIdIsNotNullOrderByScanDateDesc(
                        userId, gymId, List.of("ELIGIBLE", "Uğurlu"))
                .map(GymEntranceHistory::getCategoryId)
                .orElse(null);
        List<GymEntranceEligibilityResponseV5.CategoryChip> chips = GymCategoryOfferingsService.offeredCategories(gym)
                .stream()
                .map(e -> chip(e.getKey(), e.getValue(), lang, access.get(e.getKey().getId()), lastCategoryId))
                .collect(java.util.stream.Collectors.toCollection(java.util.ArrayList::new));
        // Shown only to the packages it is sold to; there is no "available from Gold" line for it.
        if (offerings.offersAllServices(gym, base.packageId())) {
            Long id = CategoryEntryPriceResolver.ALL_SERVICES_ID;
            chips.add(new GymEntranceEligibilityResponseV5.CategoryChip(id,
                    CategoryEntryPriceResolver.allServicesName(lang), GymCategoryOfferingsService.ROLE_ALL,
                    null, null, true, null, id.equals(lastCategoryId)));
        }
        return new GymEntranceEligibilityResponseV5(
                base.allowed(), base.reason(), base.reasonCode(), gym.getName(),
                GymCategoryOfferingsService.categorySelectionRequired(gym), chips);
    }

    // Not @Transactional: the delegate owns the scan transaction; validation reads use their own short reads.
    public GymEntranceScanResponseV5 scan(Object principal, GymEntranceScanRequestV5 request, String userAgent) {
        Long gymId = GymEntranceServiceImpl.extractGymIdFromQr(request.qrCodeValue());
        Gym gym = gymId == null ? null : gymRepository.findWithDetailsById(gymId).orElse(null);
        // Unknown gym / bad QR: let the classic flow produce its own error (invalid QR / GYM_NOT_FOUND).
        if (gym != null) {
            validateCategory(gym, request.categoryId());
        }

        var outcome = gymEntranceService.scanGymQrEntrance(principal, request.qrCodeValue(), request.lat(),
                request.lng(), userAgent, request.confirmation(), request.confirmationToken(),
                request.qrScanId(), request.categoryId());

        boolean entered = outcome.response() != null && outcome.response().isAllowed();
        return new GymEntranceScanResponseV5(
                outcome.response(), outcome.categoryId(), categoryName(gym, outcome.categoryId()),
                entered && canChangeCategory(gym, request, outcome.response()) ? CATEGORY_CHANGE_SECONDS : null,
                errorOf(outcome.response()));
    }

    /** Order has the final say; this only decides whether the app shows the button. */
    private static boolean canChangeCategory(Gym gym, GymEntranceScanRequestV5 request, GymEntranceScanResponse result) {
        return gym != null && request.categoryId() != null && request.confirmation() == null
                && result.visitId() != null
                && "STANDARD".equals(result.entryType())
                && !gym.getId().equals(result.homeGymId())
                && CategoryEntryPriceResolver.offeredCategoryIds(gym).size() > 1;
    }

    private String categoryName(Gym gym, Long categoryId) {
        if (gym == null || categoryId == null) {
            return null;
        }
        String lang = UserContext.getUserLanguage();
        if (CategoryEntryPriceResolver.ALL_SERVICES_ID.equals(categoryId)) {
            return CategoryEntryPriceResolver.allServicesName(lang);
        }
        return GymCategoryOfferingsService.offeredCategories(gym).stream()
                .filter(e -> categoryId.equals(e.getKey().getId()))
                .map(e -> offerings.localizedCategoryName(e.getKey(), lang))
                .findFirst()
                .orElse(null);
    }

    /**
     * Corrects the zone right after an entry. The price is written to both the order visit (settlement) and
     * the entrance history (gym payments report); visit counters do not change.
     */
    @Transactional
    public GymEntranceScanResponseV5 changeCategory(Object principal, Long visitId, Long categoryId) {
        Long userId = UserContext.extractUserId(principal);
        if (userId == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
        }
        // Order checks the exact window and that the visit belongs to this user and gym.
        GymEntranceHistory entry = historyRepository.findFirstByUserIdAndStatusInAndScanDateAfterOrderByScanDateDesc(
                        userId, List.of("ELIGIBLE", "Uğurlu"), LocalDateTime.now(HomeGymRuleService.BAKU).minusMinutes(1))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "CORRECTION_WINDOW_EXPIRED"));
        Gym gym = gymRepository.findWithDetailsById(entry.getGymId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "GYM_NOT_FOUND"));
        priceResolver.requireOwnedCategory(gym, categoryId);

        // Same price sources as the scan: own table for a subcategory, home-gym rules for a main category.
        boolean subcategory = CategoryEntryPriceResolver.hasOwnPrice(gym, categoryId);
        Double single;
        Double monthly;
        if (subcategory) {
            var prices = priceResolver.resolve(gym, entry.getPackageId(), categoryId);
            single = prices.singlePrice();
            monthly = prices.monthlyPrice();
        } else {
            var prices = homeGymRuleService.resolveForCheckIn(
                    gym, homeGymRuleService.packageContext(entry.getPackageId()), entry.getScanDate());
            single = prices.singlePrice();
            monthly = prices.unlimitedPrice();
        }
        double amount = single != null ? single : 0.0;

        String error = orderServiceGrpcClient.changeVisitCategory(userId, gym.getId(), visitId, categoryId,
                subcategory, amount, monthly != null ? monthly : 0.0);
        if (!error.isEmpty()) {
            throw new ResponseStatusException(
                    "ENTRY_NOT_FOUND".equals(error) ? HttpStatus.NOT_FOUND : HttpStatus.CONFLICT, error);
        }
        entry.setCategoryId(categoryId);
        entry.setAmount(amount);
        historyRepository.save(entry);
        return new GymEntranceScanResponseV5(null, categoryId, categoryName(gym, categoryId), null, null);
    }

    /** Null when the user entered, must confirm, or re-scanned (the app shows the first entry for that). */
    private static GymEntranceScanResponseV5.EntryError errorOf(GymEntranceScanResponse result) {
        if (result == null) {
            return GymEntranceScanResponseV5.EntryError.rejected("CHECKIN_FAILED");
        }
        if (result.isAllowed()
                || "CONFIRMATION_REQUIRED".equals(result.decision())
                || "HOME_GYM_CONFIRMATION_REQUIRED".equals(result.decision())
                || "ALREADY_SCANNED_TODAY".equals(result.reason())) {
            return null;
        }
        return GymEntranceScanResponseV5.EntryError.rejected(result.reason());
    }

    /** Shared with the Primary Gym v4-style path: category mandatory only when the gym needs a selection. */
    public void validateCategory(Gym gym, Long categoryId) {
        if (categoryId == null) {
            if (GymCategoryOfferingsService.categorySelectionRequired(gym)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "CATEGORY_ID_REQUIRED");
            }
            return;
        }
        priceResolver.requireOwnedCategory(gym, categoryId);
    }

    private GymEntranceEligibilityResponseV5.CategoryChip chip(Category c, String role, String lang,
            GymCategoryOfferingsService.Access access, Long lastCategoryId) {
        return new GymEntranceEligibilityResponseV5.CategoryChip(
                c.getId(), offerings.localizedCategoryName(c, lang), role, c.getPhotoUrl(), c.getIconUrl(),
                access.included(), access.minPackageName(), c.getId().equals(lastCategoryId));
    }
}
