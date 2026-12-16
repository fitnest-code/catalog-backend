package az.fitnest.catalog.landing.dto;

import java.util.List;

public record LandingStoreCard(
        Long storeId,
        String name,
        String coverImageUrl,
        String city,
        String rayon,
        String addressText,
        Double latitude,
        Double longitude,
        String category,
        List<String> discounts,
        List<PackageDiscount> packageDiscounts,
        boolean isNew,
        String phone,
        String workHoursText,
        String socialUrl
) {
    public record PackageDiscount(Long packageId, Integer percent) {
    }
}
