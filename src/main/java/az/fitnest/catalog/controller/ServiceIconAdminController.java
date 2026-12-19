package az.fitnest.catalog.controller;

import az.fitnest.catalog.service.FileStorageService;
import az.fitnest.catalog.util.ServiceIconValidator;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/** Stores an admin's own icon for a subscription plan service; the plan keeps the returned address. */
@RestController
@RequestMapping("/api/v1/admin/media/service-icons")
@RequiredArgsConstructor
@Tag(name = "Service icons (admin)")
@SecurityRequirement(name = "bearerAuth")
public class ServiceIconAdminController {

    private final FileStorageService fileStorageService;

    @Operation(summary = "Upload a plan service icon", description = "PNG or WEBP, at most 200 KB, 24–1024 px.")
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, String>> upload(@RequestParam("file") MultipartFile file) {
        MultipartFile icon = ServiceIconValidator.validate(file);
        return ResponseEntity.ok(Map.of("url", fileStorageService.saveFile(icon, "/plan-service-icons")));
    }
}
