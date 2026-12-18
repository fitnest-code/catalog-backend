package az.fitnest.catalog.landing;

import az.fitnest.catalog.exception.ServiceUnavailableException;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LandingCacheTest {

    private final LandingCache cache = new LandingCache();

    @Test
    void answersWith503UntilTheFirstBuildAndNeverLoadsOnARequest() {
        AtomicInteger loads = new AtomicInteger();
        cache.register("a", loads::incrementAndGet);
        assertThrows(ServiceUnavailableException.class, () -> cache.get("a"));
        assertEquals(0, loads.get());
        cache.refreshStale();
        assertEquals(1, cache.<Integer>get("a"));
    }

    @Test
    void aFailedFirstBuildStaysUnavailableAndIsTriedAgain() {
        AtomicReference<RuntimeException> failure = new AtomicReference<>(new IllegalStateException("database down"));
        cache.register("a", () -> {
            if (failure.get() != null) throw failure.get();
            return "ok";
        });
        cache.refreshStale();
        assertThrows(ServiceUnavailableException.class, () -> cache.get("a"));
        failure.set(null);
        cache.refreshStale();
        assertEquals("ok", cache.get("a"));
    }

    @Test
    void rebuildsOnlyAfterAChangeAndServesTheOldAnswerUntilThen() {
        AtomicInteger loads = new AtomicInteger();
        cache.register("a", loads::incrementAndGet);
        cache.refreshStale();
        cache.refreshStale();
        assertEquals(1, cache.<Integer>get("a"));
        cache.clear();
        assertEquals(1, cache.<Integer>get("a"), "old answer until the background rebuild");
        cache.refreshStale();
        assertEquals(2, cache.<Integer>get("a"));
    }

    @Test
    void aSaveDuringTheLoadIsNotMissed() {
        AtomicInteger loads = new AtomicInteger();
        cache.register("a", () -> {
            if (loads.incrementAndGet() == 1) cache.clear();
            return loads.get();
        });
        cache.refreshStale();
        cache.refreshStale();
        assertEquals(2, cache.<Integer>get("a"));
    }

    @Test
    void aFailedRebuildKeepsTheOldAnswer() {
        AtomicInteger loads = new AtomicInteger();
        cache.register("a", () -> {
            if (loads.incrementAndGet() > 1) throw new IllegalStateException("database down");
            return "old";
        });
        cache.refreshStale();
        cache.clear();
        cache.refreshStale();
        assertEquals("old", cache.get("a"));
        cache.refreshStale();
        assertEquals(2, loads.get(), "not retried at once");
    }
}
