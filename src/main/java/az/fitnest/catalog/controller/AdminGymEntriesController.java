package az.fitnest.catalog.controller;

import az.fitnest.catalog.dto.PaginatedResponse;
import az.fitnest.catalog.dto.response.admin.GymEntryRow;
import az.fitnest.catalog.dto.response.admin.GymEntrySummary;
import az.fitnest.catalog.exception.BadRequestException;
import az.fitnest.catalog.service.admin.AdminGymEntryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/** Admin panel: a gym's entrance analytics (totals/trends, paged table, export). */
@RestController
@RequestMapping("/admin/v1/gyms/{gymId}/entries")
@RequiredArgsConstructor
@Tag(name = "Admin gym entries", description = "Admin panel: gym entrance analytics")
public class AdminGymEntriesController {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_SEARCH_LENGTH = 100;

    private final AdminGymEntryService service;

    @Operation(summary = "Totals (success/failed/profit) and per-day trends for a gym")
    @PreAuthorize("hasAnyRole('ADMIN', 'GYM_SUPER_ADMIN', 'GYM_ADMIN')")
    @GetMapping("/summary")
    public ResponseEntity<GymEntrySummary> summary(@PathVariable long gymId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        checkRange(from, to);
        return ResponseEntity.ok(service.summary(gymId, from, to));
    }

    @Operation(summary = "Gym entries table: search (name/phone/email/id), status, sort, date range")
    @PreAuthorize("hasAnyRole('ADMIN', 'GYM_SUPER_ADMIN', 'GYM_ADMIN')")
    @GetMapping
    public ResponseEntity<PaginatedResponse<GymEntryRow>> list(@PathVariable long gymId,
            @Parameter(description = "0-based page") @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String search,
            @Parameter(schema = @Schema(allowableValues = {"SUCCESSFUL", "UNSUCCESSFUL"})) @RequestParam(required = false) String status,
            @Parameter(schema = @Schema(allowableValues = {"date_desc", "date_asc", "amount_desc", "amount_asc"}))
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        checkRange(from, to);
        return ResponseEntity.ok(service.list(gymId, Math.max(0, page), Math.clamp(size, 1, MAX_PAGE_SIZE), term(search),
                AdminGymEntryService.normalizeStatus(status), sort, from, to));
    }

    @Operation(summary = "Gym entries export (same filters as the table, up to 5000 rows)")
    @PreAuthorize("hasAnyRole('ADMIN', 'GYM_SUPER_ADMIN', 'GYM_ADMIN')")
    @GetMapping("/export")
    public ResponseEntity<List<GymEntryRow>> export(@PathVariable long gymId,
            @RequestParam(required = false) String search,
            @Parameter(schema = @Schema(allowableValues = {"SUCCESSFUL", "UNSUCCESSFUL"})) @RequestParam(required = false) String status,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        checkRange(from, to);
        AdminGymEntryService.Export export = service.export(gymId, term(search),
                AdminGymEntryService.normalizeStatus(status), sort, from, to);
        return ResponseEntity.ok().header("X-Truncated", String.valueOf(export.truncated())).body(export.rows());
    }

    private static void checkRange(LocalDate from, LocalDate to) {
        if ((from == null) != (to == null)) throw new BadRequestException("from and to must be given together");
        if (from != null && from.isAfter(to)) throw new BadRequestException("from must not be after to");
    }

    private static String term(String search) {
        String s = search == null ? null : search.strip();
        return s != null && s.length() > MAX_SEARCH_LENGTH ? s.substring(0, MAX_SEARCH_LENGTH) : s;
    }
}
