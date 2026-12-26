package az.fitnest.catalog.controller;

import az.fitnest.catalog.dto.PaginatedResponse;
import az.fitnest.catalog.dto.request.GymModeRequests;
import az.fitnest.catalog.dto.response.GymModeResponses.*;
import az.fitnest.catalog.exception.BadRequestException;
import az.fitnest.catalog.model.enums.ReservationStatus;
import az.fitnest.catalog.service.ReservationCommandService;
import az.fitnest.catalog.service.admin.GymModeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/** Gym admin mode of the mobile apps. Every call checks that the caller is staff of that gym (AdminGymAccess). */
@RestController
@RequestMapping("/admin/v1/gym-mode")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('ADMIN', 'GYM_SUPER_ADMIN', 'GYM_ADMIN')")
@Tag(name = "Gym admin mode", description = "Mobile apps: the gym admin's own gyms, analytics, reservations and lessons")
@SecurityRequirement(name = "bearerAuth")
public class GymModeController {

    private static final int MAX_PAGE_SIZE = 100;

    private final GymModeService service;
    private final ReservationCommandService reservations;

    @Operation(summary = "Gyms the caller is an admin of")
    @GetMapping("/gyms")
    public List<GymCard> gyms() {
        return service.myGyms();
    }

    @Operation(summary = "Successful entries, unique customers, home gym members and amount for a period")
    @GetMapping("/gyms/{gymId}/analytics")
    public Analytics analytics(@PathVariable long gymId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long packageId) {
        checkRange(from, to);
        return service.analytics(gymId, from, to, packageId);
    }

    @Operation(summary = "Successful entries of a period, newest first (0-based page)")
    @GetMapping("/gyms/{gymId}/entries")
    public PaginatedResponse<Entry> entries(@PathVariable long gymId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long packageId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        checkRange(from, to);
        return service.entries(gymId, from, to, packageId, page(page), size(size));
    }

    @Operation(summary = "Reservations: waiting ones first, then the latest lessons (0-based page)")
    @GetMapping("/gyms/{gymId}/reservations")
    public PaginatedResponse<ReservationRow> reservations(@PathVariable long gymId,
            @RequestParam(required = false) ReservationStatus status, @RequestParam(required = false) Long categoryId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return service.reservations(gymId, status, categoryId, page(page), size(size));
    }

    @Operation(summary = "Counts of reservations for lessons in the current month")
    @GetMapping("/gyms/{gymId}/reservations/stats")
    public ReservationStatsView stats(@PathVariable long gymId) {
        var s = service.monthStats(gymId);
        return new ReservationStatsView(s.total(), s.pending(), s.confirmed(), s.cancelled());
    }

    public record ReservationStatsView(long total, long pending, long approved, long cancelled) {
    }

    @GetMapping("/reservations/{id}")
    public ReservationDetail reservation(@PathVariable long id) {
        return service.reservation(id);
    }

    @PostMapping("/reservations/{id}/approve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void approve(@PathVariable long id) {
        reservations.approveReservation(id);
    }

    @PostMapping("/reservations/{id}/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reject(@PathVariable long id, @Valid @RequestBody GymModeRequests.Reason body) {
        reservations.rejectReservation(id, body.reason().strip());
    }

    @Operation(summary = "Cancel an approved reservation: the visit is given back and the customer is told why")
    @PostMapping("/reservations/{id}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(@PathVariable long id, @Valid @RequestBody GymModeRequests.Reason body) {
        reservations.cancelApprovedByGym(id, body.reason().strip());
    }

    @Operation(summary = "Lesson hours: today and later, or the archive (0-based page)")
    @GetMapping("/gyms/{gymId}/lessons")
    public PaginatedResponse<Lesson> lessons(@PathVariable long gymId,
            @RequestParam(defaultValue = "false") boolean archive,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return service.lessons(gymId, archive, from, to, page(page), size(size));
    }

    @Operation(summary = "Lesson types and trainers to choose from")
    @GetMapping("/gyms/{gymId}/lesson-form")
    public LessonForm lessonForm(@PathVariable long gymId) {
        return service.lessonForm(gymId);
    }

    @PostMapping("/gyms/{gymId}/lessons")
    @ResponseStatus(HttpStatus.CREATED)
    public void createLessons(@PathVariable long gymId, @Valid @RequestBody GymModeRequests.NewLessons body) {
        service.createLessons(gymId, body);
    }

    @Operation(summary = "Edit a lesson; customers with an active reservation are told")
    @PutMapping("/lessons/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void editLesson(@PathVariable long id, @Valid @RequestBody GymModeRequests.EditLesson body) {
        service.editLesson(id, body);
    }

    @DeleteMapping("/lessons/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteLesson(@PathVariable long id) {
        service.deleteLesson(id);
    }

    @GetMapping("/gyms/{gymId}/rules")
    public Rules rules(@PathVariable long gymId) {
        return service.rules(gymId);
    }

    @PutMapping("/gyms/{gymId}/rules")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void saveRules(@PathVariable long gymId, @Valid @RequestBody GymModeRequests.Rules body) {
        service.saveRules(gymId, body);
    }

    private static void checkRange(LocalDate from, LocalDate to) {
        if (from.isAfter(to)) throw new BadRequestException("from must not be after to");
    }

    private static int page(int page) {
        return Math.max(0, page);
    }

    private static int size(int size) {
        return Math.clamp(size, 1, MAX_PAGE_SIZE);
    }
}
