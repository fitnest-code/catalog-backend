package az.fitnest.catalog.controller;

import az.fitnest.catalog.dto.PaginatedResponse;
import az.fitnest.catalog.dto.response.admin.AdminCategoryDetail;
import az.fitnest.catalog.dto.response.admin.AdminCategoryRow;
import az.fitnest.catalog.exception.BadRequestException;
import az.fitnest.catalog.service.admin.AdminCategoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;
import java.util.regex.Pattern;

/** Admin panel categories page, under the /admin/v1 prefix like the gyms and customers pages. */
@RestController
@RequestMapping("/admin/v1/categories")
@RequiredArgsConstructor
@Tag(name = "Admin categories", description = "Admin panel: categories page")
public class AdminCategoriesController {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_SEARCH_LENGTH = 100;
    private static final Pattern LANGUAGE = Pattern.compile("[A-Za-z]{2,10}");

    private final AdminCategoryService categoryService;

    @Operation(summary = "Category cards: search by name, name shown in the asked language")
    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping
    public ResponseEntity<PaginatedResponse<AdminCategoryRow>> list(
            @Parameter(description = "0-based page") @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String search,
            @Parameter(description = "Language code of the shown names") @RequestParam(defaultValue = AdminCategoryService.BASE_LANGUAGE) String lang) {
        if (!LANGUAGE.matcher(lang).matches()) {
            throw new BadRequestException("LANGUAGE_INVALID", "error.invalid_request");
        }
        String term = search == null ? null : search.length() > MAX_SEARCH_LENGTH ? search.substring(0, MAX_SEARCH_LENGTH) : search;
        return ResponseEntity.ok(categoryService.list(Math.max(0, page), Math.clamp(size, 1, MAX_PAGE_SIZE), term,
                lang.toUpperCase(Locale.ROOT)));
    }

    @Operation(summary = "One category for the edit window: names in every language and its lesson types with their names")
    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/{id:[0-9]{1,18}}")
    public ResponseEntity<AdminCategoryDetail> detail(@PathVariable long id) {
        return ResponseEntity.ok(categoryService.detail(id));
    }
}
