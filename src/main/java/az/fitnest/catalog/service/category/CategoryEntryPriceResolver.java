package az.fitnest.catalog.service.category;

import az.fitnest.catalog.model.entity.Category;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.model.entity.GymCategoryPackagePrice;
import az.fitnest.catalog.model.entity.GymPackagePrice;
import az.fitnest.catalog.repository.GymCategoryPackagePriceRepository;
import az.fitnest.catalog.repository.GymPackagePriceRepository;
import az.fitnest.catalog.service.homegym.HomeGymRuleService;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * Resolves single/monthly entry prices for a gym category. Main-category (or null) uses
 * existing {@code gym_package_price}; subcategory uses {@code gym_category_package_price}.
 */
@Component
@RequiredArgsConstructor
public class CategoryEntryPriceResolver {

    private static final ZoneId BAKU = ZoneId.of("Asia/Baku");

    /**
     * "All services": one entry to every zone of the gym, sold at its own price. Not a row of {@code categories}, so it
     * never shows up in category lists; its prices sit in {@code gym_category_package_price} like a subcategory's.
     */
    public static final Long ALL_SERVICES_ID = 1_000_000L;

    private final GymCategoryPackagePriceRepository categoryPrices;
    private final GymPackagePriceRepository gymPrices;
    private final HomeGymRuleService homeGymRuleService;

    public record Prices(Double singlePrice, Double monthlyPrice, Long categoryId, boolean fromSubcategoryTable) {}

    /** All category ids the gym may offer at QR (main ∪ sub). */
    public static Set<Long> offeredCategoryIds(Gym gym) {
        Set<Long> ids = new HashSet<>();
        if (gym.getMainCategories() != null) {
            for (Category c : gym.getMainCategories()) {
                if (c != null && c.getCategoryId() != null) ids.add(c.getCategoryId());
            }
        }
        if (gym.getSubCategories() != null) {
            for (Category c : gym.getSubCategories()) {
                if (c != null && c.getCategoryId() != null) ids.add(c.getCategoryId());
            }
        }
        return ids;
    }

    public static Set<Long> subCategoryIds(Gym gym) {
        Set<Long> ids = new HashSet<>();
        if (gym.getSubCategories() != null) {
            for (Category c : gym.getSubCategories()) {
                if (c != null && c.getCategoryId() != null) ids.add(c.getCategoryId());
            }
        }
        return ids;
    }

    /** Only a gym with several zones can sell all of them at once. */
    public static boolean canOfferAllServices(Gym gym) {
        return offeredCategoryIds(gym).size() > 1;
    }

    /** True when the price comes from {@code gym_category_package_price}, not from the gym's own package price. */
    public static boolean hasOwnPrice(Gym gym, Long categoryId) {
        return ALL_SERVICES_ID.equals(categoryId) || subCategoryIds(gym).contains(categoryId);
    }

    public static String allServicesName(String lang) {
        return switch (lang == null ? "" : lang.toLowerCase(java.util.Locale.ROOT)) {
            case "en" -> "All services";
            case "ru" -> "Все услуги";
            default -> "Bütün xidmətlər";
        };
    }

    /**
     * Qala Fitness Gəncə (men, women): Gold also covers the pool, so its entry keeps Gold's price.
     * shortcut: fixed gym ids, make it a gym setting when more gyms need it.
     */
    private static final Set<Long> OWN_PACKAGE_PRICE_GYMS = Set.of(200L, 201L);

    /** False when a single entry costs the gym's lowest package. */
    public static boolean keepsOwnPackagePrice(Gym gym) {
        return hasSubcategories(gym) || (gym.getId() != null && OWN_PACKAGE_PRICE_GYMS.contains(gym.getId()));
    }

    public static boolean hasSubcategories(Gym gym) {
        return Boolean.TRUE.equals(gym.getHasSubcategories()) || !subCategoryIds(gym).isEmpty();
    }

    public void requireOwnedCategory(Gym gym, Long categoryId) {
        if (categoryId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "CATEGORY_ID_REQUIRED");
        }
        if (ALL_SERVICES_ID.equals(categoryId) ? !canOfferAllServices(gym)
                : !offeredCategoryIds(gym).contains(categoryId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "CATEGORY_NOT_ON_GYM");
        }
    }

    /**
     * @param categoryId required when gym has subcategories; for main-only gyms may be null → gym price
     */
    public Prices resolve(Gym gym, Long packageId, Long categoryId) {
        Objects.requireNonNull(gym, "gym");
        Objects.requireNonNull(packageId, "packageId");
        LocalDate today = LocalDate.now(BAKU);

        if (hasSubcategories(gym)) {
            requireOwnedCategory(gym, categoryId);
        } else if (categoryId != null) {
            requireOwnedCategory(gym, categoryId);
        }

        Long effectiveCategory = categoryId;
        if (effectiveCategory == null && gym.getMainCategories() != null && !gym.getMainCategories().isEmpty()) {
            Category first = gym.getMainCategories().iterator().next();
            effectiveCategory = first != null ? first.getCategoryId() : null;
        }

        if (effectiveCategory != null && hasOwnPrice(gym, effectiveCategory)) {
            Optional<GymCategoryPackagePrice> row = subcategoryPrice(
                    categoryPrices.findLatestByGymAndCategories(gym.getId(), List.of(effectiveCategory), today),
                    homeGymRuleService.packageContext(packageId));
            if (row.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "CATEGORY_PRICE_NOT_CONFIGURED");
            }
            GymCategoryPackagePrice p = row.get();
            return new Prices(nz(p.getSinglePrice()), nz(p.getUnlimitedPrice()), effectiveCategory, true);
        }

        // Main category / legacy: gym_package_price (same source as HomeGymRuleService).
        Optional<GymPackagePrice> main =
                gymPrices.findFirstByGymIdAndPackageIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        gym.getId(), packageId, today);
        if (main.isPresent() && Boolean.TRUE.equals(main.get().getIncluded())) {
            GymPackagePrice p = main.get();
            return new Prices(nz(p.getSinglePrice()), nz(p.getUnlimitedPrice()), effectiveCategory, false);
        }
        // Fallback daily_price from subscriptions (same as home-gym).
        if (gym.getSubscriptions() != null) {
            for (var sub : gym.getSubscriptions()) {
                if (sub != null && packageId.equals(sub.getPackageId()) && sub.getDailyPrice() != null) {
                    return new Prices(sub.getDailyPrice(), null, effectiveCategory, false);
                }
            }
        }
        return new Prices(0.0, 0.0, effectiveCategory, false);
    }

    /**
     * Price row that covers the subscriber: their own package, else the highest lower tier, like main-category
     * tariffs. A row without a single price is not an offer (admin left the field empty). "All services" is offered
     * only to the packages picked in the admin panel, so it never comes from a lower package.
     */
    public Optional<GymCategoryPackagePrice> subcategoryPrice(
            Collection<GymCategoryPackagePrice> latestRows, HomeGymRuleService.PackageContext context) {
        return latestRows.stream()
                .filter(p -> p.getSinglePrice() != null
                        && (ALL_SERVICES_ID.equals(p.getCategoryId())
                                ? p.getPackageId().equals(context.packageId())
                                : context.eligiblePackageIds().contains(p.getPackageId())))
                .max(Comparator
                        .comparing((GymCategoryPackagePrice p) -> p.getPackageId().equals(context.packageId()))
                        .thenComparing(p -> homeGymRuleService.packageContext(p.getPackageId()).rank()));
    }

    private static Double nz(Double v) {
        return v == null ? 0.0 : v;
    }
}
