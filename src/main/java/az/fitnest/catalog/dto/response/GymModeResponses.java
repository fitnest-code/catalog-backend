package az.fitnest.catalog.dto.response;

import az.fitnest.catalog.model.enums.ReservationStatus;

import java.util.List;

/** What the gym admin mode of the mobile apps shows. Dates are yyyy-MM-dd and times HH:mm, Baku time. */
public final class GymModeResponses {

    private GymModeResponses() {
    }

    public record Item(Long id, String name) {
    }

    /** lessons: the gym offers Pilates or Yoga, so its Reservations and Lesson hours pages are open. */
    public record GymCard(Long id, String name, boolean superAdmin, List<Item> mainCategories, List<Item> subCategories,
                          boolean lessons) {
    }

    /** homeGymMembers: members whose home gym this is now, whatever the period; null when it cannot be read. */
    public record Analytics(long entries, long uniqueCustomers, Long homeGymMembers, double amount, List<Item> packages) {
    }

    public record Entry(Long id, String fullName, String packageName, String categoryName, String date, String time) {
    }

    public record ReservationRow(Long id, String fullName, String date, String startTime, String endTime,
                                 String lessonType, String categoryName, String trainerName, ReservationStatus status) {
    }

    /** Staff see only the customer's name and phone. */
    public record ReservationDetail(ReservationRow reservation, String phone, String reason) {
    }

    public record Lesson(Long id, Long lessonTypeId, String lessonType, Long trainerId, String trainerName, String date,
                         String startTime, String endTime, int maxSlots, int pending, int approved, boolean open) {
    }

    public record LessonCategory(Long id, String name, List<Item> lessonTypes) {
    }

    /** lessonTypeIds empty: the trainer has no lesson types set and fits any lesson. */
    public record LessonTrainer(Long id, String name, List<Long> lessonTypeIds) {
    }

    public record LessonForm(List<LessonCategory> categories, List<LessonTrainer> trainers, int maxSlots) {
    }

    public record Rules(String az, String en, String ru) {
    }
}
