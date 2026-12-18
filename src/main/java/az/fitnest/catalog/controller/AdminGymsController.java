package az.fitnest.catalog.controller;

import az.fitnest.catalog.dto.PaginatedResponse;
import az.fitnest.catalog.dto.response.admin.AdminGymExportRow;
import az.fitnest.catalog.dto.response.admin.AdminGymRow;
import az.fitnest.catalog.service.admin.AdminGymListService;
import az.fitnest.catalog.util.UserContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Admin panel gyms page, under the /admin/v1 prefix like the customers page. */
@RestController
@RequestMapping("/admin/v1/gyms")
@RequiredArgsConstructor
@Tag(name = "Admin gyms", description = "Admin panel: gyms table")
public class AdminGymsController {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_SEARCH_LENGTH = 100;

    private final AdminGymListService gymListService;

    @Operation(summary = "Gyms table: search (name, address, owner), status filter, sort. Drafts are not listed.")
    @PreAuthorize("hasAnyRole('ADMIN', 'GYM_SUPER_ADMIN', 'GYM_ADMIN')")
    @GetMapping
    public ResponseEntity<PaginatedResponse<AdminGymRow>> list(
            @Parameter(description = "0-based page") @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String search,
            @Parameter(schema = @Schema(allowableValues = {"ACTIVE", "INACTIVE"})) @RequestParam(required = false) String status,
            @Parameter(schema = @Schema(allowableValues = {"name_asc", "name_desc", "owner_asc", "owner_desc", "newest", "oldest"}))
            @RequestParam(required = false) String sort) {
        boolean platformAdmin = isPlatformAdmin();
        Long onlyAdminUserId = platformAdmin ? null : UserContext.getCurrentUserId();
        if (!platformAdmin && onlyAdminUserId == null) {
            return ResponseEntity.ok(PaginatedResponse.<AdminGymRow>builder().items(java.util.List.of()).build());
        }
        return ResponseEntity.ok(gymListService.list(Math.max(0, page), Math.clamp(size, 1, MAX_PAGE_SIZE), term(search), status, sort,
                onlyAdminUserId));
    }

    @Operation(summary = "Gyms export (same filters as the table, up to 5000 rows): contacts and categories included")
    @PreAuthorize("hasAnyRole('ADMIN', 'GYM_SUPER_ADMIN', 'GYM_ADMIN')")
    @GetMapping("/export")
    public ResponseEntity<List<AdminGymExportRow>> export(
            @RequestParam(required = false) String search,
            @Parameter(schema = @Schema(allowableValues = {"ACTIVE", "INACTIVE"})) @RequestParam(required = false) String status,
            @Parameter(schema = @Schema(allowableValues = {"name_asc", "name_desc", "owner_asc", "owner_desc", "newest", "oldest"}))
            @RequestParam(required = false) String sort) {
        boolean platformAdmin = isPlatformAdmin();
        Long onlyAdminUserId = platformAdmin ? null : UserContext.getCurrentUserId();
        if (!platformAdmin && onlyAdminUserId == null) {
            return ResponseEntity.ok(List.of());
        }
        AdminGymListService.Export export = gymListService.export(term(search), status, sort, onlyAdminUserId);
        return ResponseEntity.ok().header("X-Truncated", String.valueOf(export.truncated())).body(export.rows());
    }

    private static boolean isPlatformAdmin() {
        return SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }

    private static String term(String search) {
        return search == null ? null : search.length() > MAX_SEARCH_LENGTH ? search.substring(0, MAX_SEARCH_LENGTH) : search;
    }
}
