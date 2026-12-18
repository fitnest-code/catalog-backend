package az.fitnest.catalog.util;

import java.util.Locale;
import java.util.Optional;

/**
 * The single place that recognises a subscription tier from a plan NAME (az/en/ru, any letter case).
 * Never match tiers by package id; ids differ per database.
 */
public enum MembershipTier {
    BRONZE(1, "bronz", "burunc", "бронз"),
    SILVER(2, "silver", "gumus", "серебр"),
    GOLD(3, "gold", "qizil", "золот"),
    PLATINUM(4, "platin", "платин");

    // Most specific first, so the order of detection is the reverse of the ranks.
    private static final MembershipTier[] DETECTION_ORDER = {PLATINUM, GOLD, SILVER, BRONZE};

    private final int rank;
    private final String[] keywords;

    MembershipTier(int rank, String... keywords) {
        this.rank = rank;
        this.keywords = keywords;
    }

    public int rank() {
        return rank;
    }

    /** API code such as "gold". */
    public String code() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Optional<MembershipTier> fromName(String name) {
        if (name == null) {
            return Optional.empty();
        }
        String n = normalize(name);
        for (MembershipTier tier : DETECTION_ORDER) {
            for (String keyword : tier.keywords) {
                if (n.contains(keyword)) {
                    return Optional.of(tier);
                }
            }
        }
        return Optional.empty();
    }

    /** Rank of the tier named by {@code name}; 0 when the name is not a known tier. */
    public static int rankOf(String name) {
        return fromName(name).map(MembershipTier::rank).orElse(0);
    }

    private static String normalize(String name) {
        return name.replace('İ', 'i').replace('I', 'i').toLowerCase(Locale.ROOT)
                .replace('ı', 'i').replace('ü', 'u').replace('ş', 's').replace('ç', 'c')
                .replace('ö', 'o').replace('ğ', 'g').replace('ə', 'e').replace('ё', 'е')
                .trim();
    }
}
