package az.fitnest.catalog.util;

import java.util.Locale;
import java.util.Set;

/**
 * The single place that interprets the subscription status string returned by order-backend.
 * The status may be localised (az/en/ru) or special ("last_7_days", "changed"). Each predicate keeps
 * the exact rule one caller used before they were merged here; they are intentionally different:
 * <ul>
 *   <li>{@link #canEnterGym} - blacklist: anything except none/cancelled/expired/frozen (entrance scan).</li>
 *   <li>{@link #isActiveOrFinished} - ACTIVE or FINISHED only (v6 primary scan).</li>
 *   <li>{@link #isActive} - ACTIVE only (access hours, reservations).</li>
 *   <li>{@link #isFrozen} - frozen in any supported language.</li>
 * </ul>
 */
public final class SubscriptionStatusRule {

    private static final Set<String> FROZEN = Set.of(
            "frozen", "dondurulub", "donmuş", "donmus", "заморожен", "zamorjen", "■■■■■■■■■");
    private static final Set<String> NOT_ACTIVE = Set.of("none", "cancelled", "expired");

    private SubscriptionStatusRule() {
    }

    public static boolean isFrozen(String status) {
        return status != null && FROZEN.contains(norm(status));
    }

    /** Entrance scan rule: any non-empty status that is not frozen, none, cancelled or expired. */
    public static boolean canEnterGym(String status) {
        if (status == null || status.isEmpty()) return false;
        String n = norm(status);
        return !FROZEN.contains(n) && !NOT_ACTIVE.contains(n);
    }

    /** v6 primary scan rule. */
    public static boolean isActiveOrFinished(String status) {
        return status != null && ("active".equals(norm(status)) || "finished".equals(norm(status)));
    }

    /** Access hours and reservation rule. */
    public static boolean isActive(String status) {
        return status != null && "active".equals(norm(status));
    }

    private static String norm(String status) {
        return status.toLowerCase(Locale.ROOT).trim();
    }
}
