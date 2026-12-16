package az.fitnest.catalog.controller;

import az.fitnest.catalog.dto.dashboard.DashboardGymEntryRecord;
import az.fitnest.catalog.dto.dashboard.DashboardGymObligationsResponse;
import az.fitnest.catalog.dto.dashboard.DashboardQrSparklineResponse;
import az.fitnest.catalog.dto.dashboard.DashboardTopGymsResponse;
import az.fitnest.catalog.service.dashboard.DashboardGymService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * Parallel dashboard gym APIs. Leaves {@link GymReportController} unchanged.
 */
@RestController
@RequestMapping("/api/v1/admin/dashboard")
@RequiredArgsConstructor
@Tag(name = "Dashboard Gyms", description = "Admin dashboard gym obligations / top gyms")
@SecurityRequirement(name = "bearerAuth")
@PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'OWNER')")
public class DashboardGymController {

    private final DashboardGymService dashboardGymService;

    @Operation(summary = "Gym obligations for dashboard")
    @GetMapping("/gym-obligations")
    public ResponseEntity<DashboardGymObligationsResponse> getObligations(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(defaultValue = "") Set<Long> excludedUserIds) {
        return ResponseEntity.ok(dashboardGymService.getObligations(dateFrom, dateTo, excludedUserIds));
    }

    @Operation(summary = "Top gyms by obligation amount")
    @GetMapping("/top-gyms")
    public ResponseEntity<DashboardTopGymsResponse> getTopGyms(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(defaultValue = "10") int limit,
            @RequestParam(defaultValue = "") Set<Long> excludedUserIds) {
        return ResponseEntity.ok(dashboardGymService.getTopGyms(dateFrom, dateTo, limit, excludedUserIds));
    }

    @Operation(summary = "QR entrance sparkline for dashboard cards")
    @GetMapping("/qr-sparkline")
    public ResponseEntity<DashboardQrSparklineResponse> getQrSparkline(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(defaultValue = "") Set<Long> excludedUserIds) {
        return ResponseEntity.ok(dashboardGymService.getQrSparkline(dateFrom, dateTo, excludedUserIds));
    }

    @Operation(summary = "All entries of the given customers; POST because the list of ids can be long")
    @PostMapping("/gym-entries/of-users")
    public List<DashboardGymEntryRecord> getEntriesOf(@RequestBody List<Long> userIds) {
        return dashboardGymService.entriesOf(userIds);
    }
}
