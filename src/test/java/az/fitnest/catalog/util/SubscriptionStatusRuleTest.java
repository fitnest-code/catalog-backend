package az.fitnest.catalog.util;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Each caller keeps the rule it had before the predicates were merged. */
class SubscriptionStatusRuleTest {

    @Test
    void entranceScanIsABlacklist() {
        for (String ok : new String[] {"ACTIVE", "Aktiv", "Активный", "last_7_days", "changed", "FINISHED"}) {
            assertTrue(SubscriptionStatusRule.canEnterGym(ok), ok);
        }
        for (String no : new String[] {null, "", "none", "Cancelled", "EXPIRED", "FROZEN", "Dondurulub", "заморожен"}) {
            assertFalse(SubscriptionStatusRule.canEnterGym(no), String.valueOf(no));
        }
    }

    @Test
    void v6AcceptsActiveAndFinishedOnly() {
        assertTrue(SubscriptionStatusRule.isActiveOrFinished("active"));
        assertTrue(SubscriptionStatusRule.isActiveOrFinished("FINISHED"));
        assertFalse(SubscriptionStatusRule.isActiveOrFinished("FROZEN"));
        assertFalse(SubscriptionStatusRule.isActiveOrFinished("last_7_days"));
        assertFalse(SubscriptionStatusRule.isActiveOrFinished(null));
    }

    @Test
    void accessHoursAndReservationsAcceptActiveOnly() {
        assertTrue(SubscriptionStatusRule.isActive(" Active "));
        assertFalse(SubscriptionStatusRule.isActive("FINISHED"));
        assertFalse(SubscriptionStatusRule.isActive("FROZEN"));
        assertFalse(SubscriptionStatusRule.isActive(null));
    }

    @Test
    void frozenInEveryLanguage() {
        for (String f : new String[] {"FROZEN", "dondurulub", "Donmuş", "donmus", "Заморожен", "zamorjen"}) {
            assertTrue(SubscriptionStatusRule.isFrozen(f), f);
        }
        assertFalse(SubscriptionStatusRule.isFrozen("ACTIVE"));
        assertFalse(SubscriptionStatusRule.isFrozen(null));
    }
}
