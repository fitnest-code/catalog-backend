package az.fitnest.catalog.landing;

import az.fitnest.catalog.exception.ServiceUnavailableException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * Ready answers for the website, kept in memory. Visitors only read the current answer; it is built at startup and
 * rebuilt in the background when it is old or {@link #clear()} was called, one rebuild at a time. The old answer keeps
 * being served meanwhile and after a failed rebuild, so the website stays up when the database is slow or down.
 * Before the first answer exists, visitors get 503.
 * shortcut: clear() reaches this pod only, other pods follow within MAX_AGE; send a Redis message when a minute is too long.
 */
@Slf4j
@Component
public class LandingCache {

    private static final long MAX_AGE_NANOS = 60_000_000_000L;
    private static final long RETRY_NANOS = 5_000_000_000L;

    private final AtomicLong changes = new AtomicLong();
    private final Map<String, Slot> slots = new ConcurrentHashMap<>();

    private static final class Slot {
        private final Supplier<?> loader;
        private final ReentrantLock lock = new ReentrantLock();
        private volatile Entry entry;

        private Slot(Supplier<?> loader) {
            this.loader = loader;
        }
    }

    private record Entry(Object value, long change, long expiresAt) {
    }

    /** Keys must come from a fixed set (a language, a document type), never from free visitor text. */
    public void register(String key, Supplier<?> loader) {
        slots.put(key, new Slot(loader));
    }

    /** Never loads: the current answer, or 503 while the first one is still being built. */
    @SuppressWarnings("unchecked")
    public <T> T get(String key) {
        Slot slot = slots.get(key);
        Entry entry = slot == null ? null : slot.entry;
        if (entry == null) {
            throw new ServiceUnavailableException("error.service_unavailable");
        }
        return (T) entry.value();
    }

    public void clear() {
        changes.incrementAndGet();
    }

    /**
     * First build on the startup thread: Spring marks the pod ready (ACCEPTING_TRAFFIC) only after
     * ApplicationReadyEvent listeners return, so a new pod never answers 503 while healthy pods exist.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void warmUp() {
        // Blocks on lock(): the scheduled refresh may already hold it, and returning early would leave the pod ready with no snapshot.
        slots.forEach((key, slot) -> {
            slot.lock.lock();
            try {
                if (!isFresh(slot.entry)) {
                    slot.entry = load(key, slot);
                }
            } finally {
                slot.lock.unlock();
            }
        });
    }

    @Async
    @Scheduled(fixedDelay = 2000)
    public void refreshStale() {
        slots.forEach((key, slot) -> {
            if (!isFresh(slot.entry) && slot.lock.tryLock()) {
                try {
                    slot.entry = load(key, slot);
                } finally {
                    slot.lock.unlock();
                }
            }
        });
    }

    private Entry load(String key, Slot slot) {
        Entry old = slot.entry;
        // Read before loading: a save that lands while we load makes this answer old again.
        long change = changes.get();
        try {
            return new Entry(slot.loader.get(), change, System.nanoTime() + MAX_AGE_NANOS);
        } catch (RuntimeException e) {
            log.warn("Could not refresh landing data {}", key, e);
            return old == null ? null : new Entry(old.value(), change, System.nanoTime() + RETRY_NANOS);
        }
    }

    private boolean isFresh(Entry entry) {
        return entry != null && entry.change() == changes.get() && System.nanoTime() - entry.expiresAt() < 0;
    }
}
