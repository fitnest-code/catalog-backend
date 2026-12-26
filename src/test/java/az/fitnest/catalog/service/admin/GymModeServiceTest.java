package az.fitnest.catalog.service.admin;

import az.fitnest.catalog.dto.request.GymModeRequests;
import az.fitnest.catalog.exception.BadRequestException;
import az.fitnest.catalog.exception.ResourceNotFoundException;
import az.fitnest.catalog.model.entity.*;
import az.fitnest.catalog.model.enums.ReservationStatus;
import az.fitnest.catalog.repository.*;
import az.fitnest.catalog.service.CatalogNotifications;
import az.fitnest.catalog.service.GymWriteService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class GymModeServiceTest {

    @Mock private AdminGymAccess access;
    @Mock private GymRepository gymRepository;
    @Mock private ReservationRepository reservationRepository;
    @Mock private TrainerReservationDateRepository lessonRepository;
    @Mock private LessonTypeRepository lessonTypeRepository;
    @Mock private TrainerRepository trainerRepository;
    @Mock private GymWriteService gymWriteService;
    @Mock private CatalogNotifications notifications;
    @InjectMocks private GymModeService service;

    private final LocalDate day = LocalDate.now().plusDays(5);
    private final LessonType mat = type(1, "Mat");
    private final LessonType reformer = type(2, "Reformer");
    private TrainerReservationDate lesson;
    private Reservation approved;

    private static LessonType type(long id, String name) {
        LessonType t = LessonType.builder().name(name).build();
        t.setId(id);
        return t;
    }

    @BeforeEach
    void setUp() {
        Category pilates = Category.builder().name("Pilates").lessonTypes(Set.of(mat, reformer)).build();
        pilates.setId(9L);
        Gym gym = new Gym();
        gym.setId(7L);
        gym.setCategory(pilates);
        lesson = TrainerReservationDate.builder().gymId(7L).classType(mat).date(day).startTime(LocalTime.of(10, 0))
                .endTime(LocalTime.of(10, 55)).emptySpaces(8).build();
        lesson.setId(3L);
        approved = Reservation.builder().userId(5L).gym(gym).category(pilates).classType(mat).lessonType("Mat")
                .reservationDate(lesson).status(ReservationStatus.APPROVED).build();
        Reservation waiting = Reservation.builder().userId(6L).gym(gym).category(pilates).status(ReservationStatus.PENDING).build();
        Reservation gone = Reservation.builder().userId(8L).gym(gym).category(pilates).status(ReservationStatus.CANCELLED).build();
        when(gymRepository.findById(7L)).thenReturn(Optional.of(gym));
        when(lessonRepository.findById(3L)).thenReturn(Optional.of(lesson));
        when(lessonTypeRepository.findById(1L)).thenReturn(Optional.of(mat));
        when(lessonTypeRepository.findById(2L)).thenReturn(Optional.of(reformer));
        when(reservationRepository.findByReservationDateId(3L)).thenReturn(List.of(approved, waiting, gone));
    }

    private GymModeRequests.EditLesson edit(long type, LocalDate date, int slots) {
        return new GymModeRequests.EditLesson(type, null, date, LocalTime.of(10, 0), LocalTime.of(10, 55), slots);
    }

    @Test
    void editTellsOnlyCustomersWithAnActiveReservationAndUpdatesTheirCopy() {
        service.editLesson(3, edit(2, day.plusDays(1), 2));
        assertEquals("Reformer", approved.getLessonType());
        assertEquals(day.plusDays(1), lesson.getDate());
        verify(notifications, times(2)).lessonHourChanged(any(), eq(lesson));
    }

    @Test
    void changingOnlyThePlacesTellsNobody() {
        service.editLesson(3, edit(1, day, 12));
        assertEquals(12, lesson.getEmptySpaces());
        verifyNoInteractions(notifications);
    }

    @Test
    void placesCannotGoBelowActiveReservations() {
        assertThrows(BadRequestException.class, () -> service.editLesson(3, edit(1, day, 1)));
        assertEquals(8, lesson.getEmptySpaces());
    }

    @Test
    void startedLessonsCannotBeEditedOrDeleted() {
        lesson.setDate(LocalDate.now().minusDays(1));
        assertThrows(BadRequestException.class, () -> service.editLesson(3, edit(1, day, 8)));
        assertThrows(BadRequestException.class, () -> service.deleteLesson(3));
        verifyNoInteractions(gymWriteService);
    }

    @Test
    void createMakesOneLessonPerDayAndChecksTheGymsOwnTypesAndTrainers() {
        var body = new GymModeRequests.NewLessons(1L, null, List.of(day, day.plusDays(2), day), LocalTime.of(10, 0), LocalTime.of(11, 0), 8);
        service.createLessons(7, body);
        verify(gymWriteService, times(2)).addLessonHourAdmin(anyLong(), any());

        Trainer other = new Trainer();
        other.setGymId(99L);
        when(trainerRepository.findById(4L)).thenReturn(Optional.of(other));
        assertThrows(ResourceNotFoundException.class, () -> service.createLessons(7,
                new GymModeRequests.NewLessons(1L, 4L, List.of(day), LocalTime.of(10, 0), LocalTime.of(11, 0), 8)));
        assertThrows(ResourceNotFoundException.class, () -> service.createLessons(7,
                new GymModeRequests.NewLessons(55L, null, List.of(day), LocalTime.of(10, 0), LocalTime.of(11, 0), 8)));
    }

    @Test
    void onlyPilatesAndYogaHaveLessons() {
        assertTrue(GymModeService.hasLessons("Pilates"));
        assertTrue(GymModeService.hasLessons("YOGA studio"));
        assertFalse(GymModeService.hasLessons("Fitness"));
        assertFalse(GymModeService.hasLessons(null));
    }

    @Test
    void rulesSurviveTheTripBetweenHtmlAndText() {
        String text = "Dərsə 10 dəqiqə tez gəl\n\nCorab & dəsmal <məcburi>";
        assertEquals(text, GymModeService.toText(GymModeService.toHtml(text)));
        assertEquals("Bir\n• iki\n• üç", GymModeService.toText("<p>Bir</p><ul><li>iki</li><li>üç</li></ul>"));
    }

    @Test
    void packageFilterIsAParameter() {
        var f = GymModeService.entryFilter(7, day, day, 11L);
        assertTrue(f.where().contains("h.package_id = :packageId"));
        assertEquals(11L, f.params().get("packageId"));
        assertFalse(GymModeService.entryFilter(7, day, day, null).params().containsKey("packageId"));
    }
}
