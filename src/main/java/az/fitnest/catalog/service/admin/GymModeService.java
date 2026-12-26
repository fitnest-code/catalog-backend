package az.fitnest.catalog.service.admin;

import az.fitnest.catalog.client.CachedUser;
import az.fitnest.catalog.client.UserServiceGrpcClient;
import az.fitnest.catalog.dto.PaginatedResponse;
import az.fitnest.catalog.dto.request.CreateTranslationRequest;
import az.fitnest.catalog.dto.request.GymModeRequests;
import az.fitnest.catalog.dto.request.LessonHourRequest;
import az.fitnest.catalog.dto.request.ReservationRuleUpdateRequest;
import az.fitnest.catalog.dto.response.GymModeResponses.*;
import az.fitnest.catalog.dto.response.ReservationStatsResponse;
import az.fitnest.catalog.exception.BadRequestException;
import az.fitnest.catalog.exception.ResourceNotFoundException;
import az.fitnest.catalog.model.entity.*;
import az.fitnest.catalog.model.enums.GymStatus;
import az.fitnest.catalog.model.enums.ReservationStatus;
import az.fitnest.catalog.model.enums.SessionStatus;
import az.fitnest.catalog.repository.*;
import az.fitnest.catalog.service.CatalogNotifications;
import az.fitnest.catalog.service.GymWriteService;
import az.fitnest.catalog.service.PackageDirectory;
import az.fitnest.catalog.service.PrimaryGymNotificationV4Service;
import az.fitnest.catalog.service.ReservationCommandService;
import az.fitnest.catalog.service.TranslationService;
import az.fitnest.catalog.util.SqlValues;
import az.fitnest.catalog.util.UserContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.HtmlUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/** Gym admin mode of the mobile apps. Reads are shaped for the app; writes reuse the admin panel's own services. */
@Slf4j
@Service
@RequiredArgsConstructor
public class GymModeService {

    private static final List<ReservationStatus> ACTIVE = List.of(ReservationStatus.PENDING, ReservationStatus.APPROVED);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final String RULE = "RESERVATION_RULE";
    private static final String RULE_TEXT = "description";

    private final AdminGymAccess access;
    private final EntityManager entityManager;
    private final GymRepository gymRepository;
    private final GymAdminRepository gymAdminRepository;
    private final ReservationRepository reservationRepository;
    private final TrainerReservationDateRepository lessonRepository;
    private final LessonTypeRepository lessonTypeRepository;
    private final TrainerRepository trainerRepository;
    private final ReservationRuleRepository ruleRepository;
    private final GymWriteService gymWriteService;
    private final ReservationCommandService reservationCommandService;
    private final TranslationService translationService;
    private final UserServiceGrpcClient users;
    private final PackageDirectory packages;
    private final PrimaryGymNotificationV4Service homeGymDirectory;
    private final CatalogNotifications notifications;

    // ---- gyms ----

    @Transactional(readOnly = true)
    public List<GymCard> myGyms() {
        Long userId = UserContext.getCurrentUserId();
        if (userId == null) return List.of();
        Map<Long, GymCard> byGym = new LinkedHashMap<>();
        for (GymAdmin a : gymAdminRepository.findAllByUserIdIn(List.of(userId))) {
            Gym gym = a.getGym();
            if (gym == null || gym.getStatus() == GymStatus.DRAFT) continue;
            byGym.merge(gym.getId(), card(gym, PartnerGymsService.isSuper(a.getRole())), (x, y) -> x.superAdmin() ? x : y);
        }
        return byGym.values().stream()
                .sorted(Comparator.comparing(GymCard::name, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))).toList();
    }

    private static GymCard card(Gym gym, boolean superAdmin) {
        return new GymCard(gym.getId(), gym.getName(), superAdmin, items(gym.getMainCategories()), items(gym.getSubCategories()),
                gym.getCategories().stream().anyMatch(c -> hasLessons(c.getName())));
    }

    private static List<Item> items(Collection<Category> categories) {
        return categories == null ? List.of() : categories.stream().map(c -> new Item(c.getId(), c.getName()))
                .sorted(Comparator.comparing(Item::name)).toList();
    }

    /** Lessons are booked only in Pilates and Yoga (main or sub category). */
    static boolean hasLessons(String category) {
        String name = category == null ? "" : category.toLowerCase(Locale.ROOT);
        return name.contains("pilates") || name.contains("yoga") || name.contains("yoqa");
    }

    // ---- analytics ----

    static AdminGymEntryService.Filter entryFilter(long gymId, LocalDate from, LocalDate to, Long packageId) {
        AdminGymEntryService.Filter f = AdminGymEntryService.filter(gymId, "SUCCESSFUL", from, to, null, null);
        if (packageId != null) {
            f.where().add("h.package_id = :packageId");
            f.params().put("packageId", packageId);
        }
        return f;
    }

    private Query entryQuery(String select, AdminGymEntryService.Filter f, String tail) {
        Query q = entityManager.createNativeQuery(select + " FROM gym_entrance_history h LEFT JOIN categories c ON c.id = h.category_id WHERE "
                + String.join(" AND ", f.where()) + tail);
        f.params().forEach(q::setParameter);
        return q;
    }

    @Transactional(readOnly = true)
    public Analytics analytics(long gymId, LocalDate from, LocalDate to, Long packageId) {
        access.require(gymId);
        Object[] r = (Object[]) entryQuery("SELECT COUNT(*), COUNT(DISTINCT h.user_id), COALESCE(SUM(h.amount), 0)",
                entryFilter(gymId, from, to, packageId), "").getSingleResult();
        // The filter offers every package seen in the period, also while one of them is chosen.
        List<Long> packageIds = numbers(entryQuery("SELECT DISTINCT h.package_id", entryFilter(gymId, from, to, null),
                " AND h.package_id IS NOT NULL ORDER BY h.package_id"));
        Map<Long, String> names = packageNames(packageIds);
        return new Analytics(((Number) r[0]).longValue(), ((Number) r[1]).longValue(), homeGymMembers(gymId, packageId),
                ((Number) r[2]).doubleValue(),
                packageIds.stream().filter(names::containsKey).map(id -> new Item(id, names.get(id))).toList());
    }

    private static List<Long> numbers(Query q) {
        List<Long> out = new ArrayList<>();
        for (Object o : q.getResultList()) out.add(((Number) o).longValue());
        return out;
    }

    /** null when the member directory cannot be read: the page still opens, the app shows a dash. */
    private Long homeGymMembers(long gymId, Long packageId) {
        try {
            return homeGymDirectory.affected(gymId).stream()
                    .filter(m -> packageId == null || packageId.equals(m.packageId())).count();
        } catch (RuntimeException e) {
            log.warn("Home gym members of gym {} could not be read: {}", gymId, e.toString());
            return null;
        }
    }

    private Map<Long, String> packageNames(Collection<Long> ids) {
        Map<Long, String> names = new HashMap<>();
        packages.knownInfosByIds(ids).forEach((id, info) -> names.put(id, info.getName()));
        return names;
    }

    @Transactional(readOnly = true)
    public PaginatedResponse<Entry> entries(long gymId, LocalDate from, LocalDate to, Long packageId, int page, int size) {
        access.require(gymId);
        AdminGymEntryService.Filter f = entryFilter(gymId, from, to, packageId);
        long total = ((Number) entryQuery("SELECT COUNT(*)", f, "").getSingleResult()).longValue();
        Query q = entryQuery("SELECT h.id, h.user_id, h.scan_date, h.package_id, c.name", f,
                " ORDER BY h.scan_date DESC, h.id DESC LIMIT :limit OFFSET :offset");
        q.setParameter("limit", size);
        q.setParameter("offset", (long) page * size);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = q.getResultList();
        Map<Long, CachedUser> people = usersOf(rows.stream().map(r -> ((Number) r[1]).longValue()).toList());
        Map<Long, String> names = packageNames(rows.stream().map(r -> r[3]).filter(Objects::nonNull)
                .map(v -> ((Number) v).longValue()).distinct().toList());
        List<Entry> items = rows.stream().map(r -> {
            LocalDateTime at = SqlValues.dateTime(r[2]);
            long userId = ((Number) r[1]).longValue();
            return new Entry(((Number) r[0]).longValue(), fullName(people.get(userId), userId),
                    r[3] == null ? null : names.get(((Number) r[3]).longValue()), (String) r[4],
                    at.toLocalDate().toString(), at.format(TIME));
        }).toList();
        return pageOf(items, total, page, size);
    }

    // ---- reservations ----

    @Transactional(readOnly = true)
    public PaginatedResponse<ReservationRow> reservations(long gymId, ReservationStatus status, Long categoryId, int page, int size) {
        access.require(gymId);
        Page<Reservation> found = reservationRepository.findForGymMode(gymId, status, categoryId, PageRequest.of(page, size));
        Map<Long, CachedUser> people = usersOf(found.getContent().stream().map(Reservation::getUserId).toList());
        return pageOf(found.getContent().stream().map(r -> row(r, people.get(r.getUserId()))).toList(),
                found.getTotalElements(), page, size);
    }

    @Transactional(readOnly = true)
    public ReservationStatsResponse monthStats(long gymId) {
        access.require(gymId);
        LocalDate first = LocalDate.now(AdminGymEntryService.BAKU).withDayOfMonth(1);
        Map<ReservationStatus, Long> counts = new EnumMap<>(ReservationStatus.class);
        for (Object[] r : reservationRepository.countByStatusForLessonsBetween(gymId, first, first.plusMonths(1).minusDays(1))) {
            counts.put((ReservationStatus) r[0], ((Number) r[1]).longValue());
        }
        return new ReservationStatsResponse(counts.values().stream().mapToLong(Long::longValue).sum(),
                counts.getOrDefault(ReservationStatus.PENDING, 0L), counts.getOrDefault(ReservationStatus.APPROVED, 0L),
                counts.getOrDefault(ReservationStatus.CANCELLED, 0L));
    }

    @Transactional(readOnly = true)
    public ReservationDetail reservation(long id) {
        Reservation r = reservationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("RESERVATION_NOT_FOUND", "error.reservation_not_found"));
        access.requireStaff(r.getGym().getId());
        CachedUser user = usersOf(List.of(r.getUserId())).get(r.getUserId());
        return new ReservationDetail(row(r, user), user == null ? null : user.getMobile(), r.getCancelReasonText());
    }

    private static ReservationRow row(Reservation r, CachedUser user) {
        TrainerReservationDate lesson = r.getReservationDate();
        return new ReservationRow(r.getId(), fullName(user, r.getUserId()), lesson.getDate().toString(),
                lesson.getStartTime().format(TIME), lesson.getEndTime().format(TIME), r.getLessonType(),
                r.getCategory() == null ? null : r.getCategory().getName(), trainerName(r.getTrainer()), r.getStatus());
    }

    // ---- lessons ----

    @Transactional(readOnly = true)
    public PaginatedResponse<Lesson> lessons(long gymId, boolean archive, LocalDate from, LocalDate to, int page, int size) {
        access.require(gymId);
        LocalDate today = LocalDate.now(AdminGymEntryService.BAKU);
        LocalDate start = archive ? (from == null ? LocalDate.of(2000, 1, 1) : from) : from == null || from.isBefore(today) ? today : from;
        LocalDate end = to == null ? LocalDate.of(9999, 12, 31) : to;
        if (archive && !end.isBefore(today)) end = today.minusDays(1);
        PageRequest request = PageRequest.of(page, size);
        Page<TrainerReservationDate> found = archive ? lessonRepository.findArchived(gymId, start, end, request)
                : lessonRepository.findPlanned(gymId, start, end, request);
        List<Long> ids = found.getContent().stream().map(TrainerReservationDate::getId).toList();
        Map<Long, Integer> pending = counts(ids, ReservationStatus.PENDING);
        Map<Long, Integer> approved = counts(ids, ReservationStatus.APPROVED);
        // In the archive a visit that was used or ran out is EXPIRED or still APPROVED: both took a place.
        Map<Long, Integer> expired = archive ? counts(ids, ReservationStatus.EXPIRED) : Map.of();
        return pageOf(found.getContent().stream().map(l -> new Lesson(l.getId(),
                l.getClassType() == null ? null : l.getClassType().getId(), l.getClassType() == null ? null : l.getClassType().getName(),
                l.getTrainer() == null ? null : l.getTrainer().getId(), trainerName(l.getTrainer()), l.getDate().toString(),
                l.getStartTime().format(TIME), l.getEndTime().format(TIME), l.getEmptySpaces(),
                pending.getOrDefault(l.getId(), 0), approved.getOrDefault(l.getId(), 0) + expired.getOrDefault(l.getId(), 0),
                !archive && l.getStatus() != SessionStatus.CLOSED && !started(l))).toList(), found.getTotalElements(), page, size);
    }

    private Map<Long, Integer> counts(List<Long> lessonIds, ReservationStatus status) {
        Map<Long, Integer> counts = new HashMap<>();
        if (lessonIds.isEmpty()) return counts;
        for (Object[] r : reservationRepository.countActiveReservationsForSessions(lessonIds, List.of(status))) {
            counts.put((Long) r[0], ((Number) r[1]).intValue());
        }
        return counts;
    }

    @Transactional(readOnly = true)
    public LessonForm lessonForm(long gymId) {
        access.require(gymId);
        Gym gym = gymRepository.findById(gymId).orElseThrow();
        List<LessonCategory> categories = gym.getCategories().stream().filter(c -> hasLessons(c.getName()))
                .sorted(Comparator.comparing(Category::getName))
                .map(c -> new LessonCategory(c.getId(), c.getName(), c.getLessonTypes().stream()
                        .map(t -> new Item(t.getId(), t.getName())).sorted(Comparator.comparing(Item::name)).toList()))
                .toList();
        List<Trainer> trainers = trainerRepository.findByGymId(gymId, PageRequest.of(0, 200)).getContent();
        Map<Long, Set<Long>> types = new HashMap<>();
        if (!trainers.isEmpty()) {
            for (Object[] r : trainerRepository.findLessonAndCategoryLinks(trainers.stream().map(Trainer::getId).toList())) {
                types.computeIfAbsent(((Number) r[0]).longValue(), k -> new TreeSet<>()).add(((Number) r[1]).longValue());
            }
        }
        return new LessonForm(categories, trainers.stream().map(t -> new LessonTrainer(t.getId(), trainerName(t),
                List.copyOf(types.getOrDefault(t.getId(), Set.of())))).toList(), GymModeRequests.MAX_SLOTS);
    }

    @Transactional
    public void createLessons(long gymId, GymModeRequests.NewLessons body) {
        access.require(gymId);
        lessonType(gymId, body.lessonTypeId());
        trainer(gymId, body.trainerId());
        for (LocalDate date : new TreeSet<>(body.dates())) {
            checkTime(date, body.startTime(), body.endTime());
            gymWriteService.addLessonHourAdmin(gymId, new LessonHourRequest(body.trainerId(), body.lessonTypeId(), date,
                    body.startTime(), body.endTime(), body.maxSlots()));
        }
    }

    @Transactional
    public void editLesson(long id, GymModeRequests.EditLesson body) {
        TrainerReservationDate lesson = lesson(id);
        if (lesson.getStatus() == SessionStatus.CANCELLED || started(lesson)) throw expired();
        LessonType type = lessonType(lesson.getGymId(), body.lessonTypeId());
        Trainer trainer = trainer(lesson.getGymId(), body.trainerId());
        checkTime(body.date(), body.startTime(), body.endTime());
        List<Reservation> booked = reservationRepository.findByReservationDateId(id).stream()
                .filter(r -> ACTIVE.contains(r.getStatus())).toList();
        if (body.maxSlots() < booked.size()) throw new BadRequestException("SLOTS_BELOW_RESERVATIONS", "error.slots_below_reservations");

        boolean customersCare = !Objects.equals(lesson.getClassType(), type) || !Objects.equals(lesson.getTrainer(), trainer)
                || !lesson.getDate().equals(body.date()) || !lesson.getStartTime().equals(body.startTime())
                || !lesson.getEndTime().equals(body.endTime());
        lesson.setClassType(type);
        lesson.setTrainer(trainer);
        lesson.setDate(body.date());
        lesson.setStartTime(body.startTime());
        lesson.setEndTime(body.endTime());
        lesson.setEmptySpaces(body.maxSlots());
        lessonRepository.save(lesson);
        if (!customersCare) return;
        Category category = gymRepository.findById(lesson.getGymId()).orElseThrow().getCategories().stream()
                .filter(c -> c.getLessonTypes().contains(type)).min(Comparator.comparing(Category::getId)).orElse(null);
        for (Reservation r : booked) {
            // A reservation keeps its own copy of what was booked.
            r.setClassType(type);
            r.setLessonType(type.getName());
            r.setTrainer(trainer);
            if (r.getCategory() == null || !r.getCategory().getLessonTypes().contains(type)) r.setCategory(category);
            reservationRepository.save(r);
            notifications.lessonHourChanged(r, lesson);
        }
    }

    @Transactional
    public void deleteLesson(long id) {
        if (started(lesson(id))) throw expired();
        gymWriteService.deleteLessonHourAdmin(id);
    }

    private TrainerReservationDate lesson(long id) {
        TrainerReservationDate lesson = lessonRepository.findById(id).filter(l -> l.getGymId() != null)
                .orElseThrow(() -> new ResourceNotFoundException("SESSION_NOT_FOUND", "error.session_not_found"));
        access.requireStaff(lesson.getGymId());
        return lesson;
    }

    private LessonType lessonType(long gymId, long id) {
        return lessonTypeRepository.findById(id)
                .filter(t -> gymRepository.findById(gymId).orElseThrow().getCategories().stream()
                        .anyMatch(c -> hasLessons(c.getName()) && c.getLessonTypes().contains(t)))
                .orElseThrow(() -> new ResourceNotFoundException("LESSON_TYPE_NOT_FOUND", "error.lesson_type_not_found"));
    }

    private Trainer trainer(long gymId, Long id) {
        if (id == null) return null;
        return trainerRepository.findById(id).filter(t -> Objects.equals(t.getGymId(), gymId))
                .orElseThrow(() -> new ResourceNotFoundException("TRAINER_NOT_FOUND", "error.trainer_not_found"));
    }

    private static boolean started(TrainerReservationDate l) {
        return !LocalDateTime.of(l.getDate(), l.getStartTime()).isAfter(LocalDateTime.now(AdminGymEntryService.BAKU));
    }

    private static void checkTime(LocalDate date, LocalTime start, LocalTime end) {
        if (!end.isAfter(start)) throw new BadRequestException("INVALID_LESSON_TIME", "error.lesson_end_before_start");
        if (!LocalDateTime.of(date, start).isAfter(LocalDateTime.now(AdminGymEntryService.BAKU))) throw expired();
    }

    private static BadRequestException expired() {
        return new BadRequestException("SESSION_EXPIRED", "error.session_expired");
    }

    // ---- rules (stored as HTML by the admin panel, edited as plain text in the app) ----

    @Transactional(readOnly = true)
    public Rules rules(long gymId) {
        access.require(gymId);
        ReservationRule rule = rule(gymId);
        if (rule == null) return new Rules("", "", "");
        return new Rules(toText(rule.getDescription()), toText(translation(rule, "EN")), toText(translation(rule, "RU")));
    }

    @Transactional
    public void saveRules(long gymId, GymModeRequests.Rules body) {
        Rules old = rules(gymId);
        // Unchanged text is not written back, so formatting made in the admin panel survives.
        if (!same(old.az(), body.az())) {
            reservationCommandService.saveOrUpdateRules(gymId, null, null,
                    ReservationRuleUpdateRequest.builder().htmlContent(toHtml(body.az())).build());
        }
        ReservationRule rule = rule(gymId);
        saveTranslation(rule, "EN", old.en(), body.en());
        saveTranslation(rule, "RU", old.ru(), body.ru());
    }

    private void saveTranslation(ReservationRule rule, String language, String old, String text) {
        String id = String.valueOf(rule.getId());
        if (text == null || text.isBlank()) {
            translationService.getTranslations(RULE, id, RULE_TEXT, language).forEach(t -> translationService.deleteTranslation(t.getId()));
        } else if (!same(old, text)) {
            translationService.saveOrUpdateTranslation(new CreateTranslationRequest(RULE, id, language, RULE_TEXT, toHtml(text)));
        }
    }

    private ReservationRule rule(long gymId) {
        return ruleRepository.findByGymIdAndCategoryIdIsNullAndLessonTypeIsNullAndStatus(gymId, "ACTIVE").stream().findFirst().orElse(null);
    }

    private String translation(ReservationRule rule, String language) {
        return translationService.getTranslations(RULE, String.valueOf(rule.getId()), RULE_TEXT, language).stream()
                .findFirst().map(Translation::getFieldValue).orElse("");
    }

    private static boolean same(String a, String b) {
        return a.strip().equals(b.strip().replace("\r\n", "\n"));
    }

    static String toText(String html) {
        if (html == null) return "";
        String text = html.replaceAll("(?i)<li[^>]*>", "• ").replaceAll("(?i)<br\\s*/?>|</(p|div|li|h[1-6])>", "\n").replaceAll("<[^>]+>", "");
        return HtmlUtils.htmlUnescape(text).replace('\u00a0', ' ').replaceAll("\n{3,}", "\n\n").strip();
    }

    static String toHtml(String text) {
        return text.strip().lines().map(l -> "<p>" + (l.isBlank() ? "<br>" : HtmlUtils.htmlEscape(l, "UTF-8")) + "</p>")
                .collect(Collectors.joining());
    }

    // ---- shared ----

    private Map<Long, CachedUser> usersOf(List<Long> ids) {
        return ids.isEmpty() ? Map.of() : users.getUsersByIds(ids.stream().distinct().toList());
    }

    static String fullName(CachedUser user, long userId) {
        String name = user == null ? "" : (Objects.toString(user.getFirstName(), "") + " " + Objects.toString(user.getLastName(), "")).strip();
        return name.isEmpty() ? "İstifadəçi #" + userId : name;
    }

    private static String trainerName(Trainer t) {
        return t == null ? null : (Objects.toString(t.getName(), "") + " " + Objects.toString(t.getSurname(), "")).strip();
    }

    private static <T> PaginatedResponse<T> pageOf(List<T> items, long total, int page, int size) {
        return PaginatedResponse.<T>builder().items(items).total(total).page(page).pageSize(size).build();
    }
}
