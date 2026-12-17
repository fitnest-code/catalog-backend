package az.fitnest.catalog.landing.dto;

import java.util.List;

/** {@code page} is the page that was really sent: a number past the end gets the last page, for old links. */
public record LandingPage<T>(List<T> items, int total, int page, int pageSize) {

    public static <T> LandingPage<T> of(List<T> all, int page, int pageSize, int maxPageSize) {
        int size = Math.clamp(pageSize, 1, maxPageSize);
        int lastPage = Math.max(1, Math.ceilDiv(all.size(), size));
        int number = Math.clamp(page, 1, lastPage);
        int from = (number - 1) * size;
        return new LandingPage<>(all.subList(from, Math.min(from + size, all.size())), all.size(), number, size);
    }
}
