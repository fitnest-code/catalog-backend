package az.fitnest.catalog.dto.v5;

import java.util.List;

public record GymEntranceEligibilityResponseV5(
        boolean eligible,
        String reason,
        /** Stable code for {@code reason}: NO_ACTIVE_SUBSCRIPTION, SUBSCRIPTION_FROZEN, VISIT_LIMIT_EXCEEDED. */
        String reasonCode,
        String gymName,
        boolean categorySelectionRequired,
        List<CategoryChip> categories) {

    /**
     * @param included       the user's package covers the category; null when there is no usable subscription
     * @param minPackageName lowest package that covers it, for "available from Gold"
     * @param lastSelected   the category of the user's previous entry to this gym
     */
    public record CategoryChip(Long categoryId, String name, String role, String coverImageUrl, String iconUrl,
                               Boolean included, String minPackageName, boolean lastSelected) {}
}
