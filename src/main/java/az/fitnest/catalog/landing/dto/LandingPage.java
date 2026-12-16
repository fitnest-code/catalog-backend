package az.fitnest.catalog.landing.dto;

import java.util.List;

public record LandingPage<T>(List<T> items, int total, int page, int pageSize) {

    public static <T> LandingPage<T> of(List<T> all, int page, int pageSize, int maxPageSize) {
        int size = Math.clamp(pageSize, 1, maxPageSize);
        int number = Math.max(page, 1);
        int from = (int) Math.min((number - 1L) * size, all.size());
        return new LandingPage<>(all.subList(from, Math.min(from + size, all.size())), all.size(), number, size);
    }
}
