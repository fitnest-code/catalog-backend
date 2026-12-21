package az.fitnest.catalog.controller;

import az.fitnest.catalog.dto.response.AppQrReportResponse;
import az.fitnest.catalog.dto.response.QrScansReportResponse;
import az.fitnest.catalog.service.AppQrCodeService;
import az.fitnest.catalog.service.admin.GymReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;

@RestController
@RequestMapping("/api/v1/admin/reports")
@RequiredArgsConstructor
@Tag(name = "Gym Reports Admin", description = "Zallar üzrə hesabat ucluqları")
@SecurityRequirement(name = "bearerAuth")
public class GymReportController {

    private final GymReportService reportService;
    private final AppQrCodeService appQrCodeService;

    @Operation(summary = "Tətbiq yükləmə QR kodlarının skan hesabatını gətir (Light & Dark)")
    @GetMapping("/app-qr-scans")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<AppQrReportResponse> getAppQrScansReport() {
        return ResponseEntity.ok(appQrCodeService.getAppQrReport());
    }

    @Operation(summary = "Ümumi QR giriş sayını gətir")
    @GetMapping("/qr-scans")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<QrScansReportResponse> getQrScansCount(
            @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME) LocalDateTime startDate,
            @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME) LocalDateTime endDate) {
        return ResponseEntity.ok(reportService.qrScans(startDate, endDate));
    }

    @Operation(summary = "Zallar üzrə ödəniş hesabatını gətir")
    @GetMapping("/gym-payments")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> getGymPaymentsReport(
            @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME) LocalDateTime startDate,
            @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME) LocalDateTime endDate,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String subscription,
            @RequestParam(required = false) Integer page,
            @RequestParam(defaultValue = "20") int size) {
        // Without page: the whole list, as before, for callers that do not page.
        if (page == null) {
            return ResponseEntity.ok(reportService.gymPayments(startDate, endDate));
        }
        return ResponseEntity.ok(reportService.gymPaymentsPage(startDate, endDate, q, subscription, page, size));
    }
}
