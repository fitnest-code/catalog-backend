package az.fitnest.catalog.mapper;

import static org.junit.jupiter.api.Assertions.assertEquals;

import az.fitnest.catalog.model.entity.Category;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.model.entity.GymWorkHour;
import az.fitnest.catalog.model.enums.GymWorkHourPeriod;
import java.time.LocalTime;
import java.util.LinkedHashSet;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The page must not depend on the order in which the database rows were loaded. */
class GymStableOrderTest {

    @Test
    void twoShiftsADayStayGroupedByShiftInAnyLoadingOrder() {
        List<GymWorkHour> hours = new java.util.ArrayList<>();
        for (int day = 0; day < 5; day++) {
            hours.add(new GymWorkHour(GymWorkHourPeriod.values()[day], LocalTime.of(20, 0), LocalTime.of(22, 0)));
            hours.add(new GymWorkHour(GymWorkHourPeriod.values()[day], LocalTime.of(7, 0), LocalTime.of(9, 0)));
        }
        var expected = GymMapper.toGroupedWorkHourDtos(hours, "AZ");
        java.util.Collections.reverse(hours);

        assertEquals(expected, GymMapper.toGroupedWorkHourDtos(hours, "AZ"));
        assertEquals(List.of(LocalTime.of(7, 0), LocalTime.of(20, 0)),
                expected.stream().map(row -> row.from()).toList());
    }

    @Test
    void mainCategoryIsTheSameForAnyLoadingOrder() {
        Category fitness = category(1L);
        Category pool = category(7L);

        assertEquals(7L, gym(fitness, pool).getCategory().getId());
        assertEquals(7L, gym(pool, fitness).getCategory().getId());
    }

    private static Category category(Long id) {
        Category category = new Category();
        category.setId(id);
        return category;
    }

    private static Gym gym(Category... categories) {
        return Gym.builder().mainCategories(new LinkedHashSet<>(List.of(categories))).build();
    }
}
