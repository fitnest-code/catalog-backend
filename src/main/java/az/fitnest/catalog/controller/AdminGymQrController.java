package az.fitnest.catalog.controller;

import az.fitnest.catalog.service.admin.AdminGymAccess;
import az.fitnest.catalog.util.GymQrPng;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/**
 * Admin panel: the gym's entrance QR as a PNG. The code only encodes the gym id (the value the app scans),
 * so it is drawn here on each request: no storage round trip, nothing written, same image as the stored one.
 */
@RestController
@RequiredArgsConstructor
@Tag(name = "Admin gym QR", description = "Admin panel: gym entrance QR code")
public class AdminGymQrController {

    private final AdminGymAccess access;

    @Operation(summary = "Gym entrance QR code (PNG)")
    @PreAuthorize("hasAnyRole('ADMIN', 'GYM_SUPER_ADMIN', 'GYM_ADMIN')")
    @GetMapping(value = "/admin/v1/gyms/{gymId}/qr.png", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> qr(@PathVariable long gymId) {
        access.require(gymId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePrivate())
                .contentType(MediaType.IMAGE_PNG)
                .body(GymQrPng.of(gymId));
    }

}
