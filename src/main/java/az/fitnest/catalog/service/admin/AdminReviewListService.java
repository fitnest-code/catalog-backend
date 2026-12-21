package az.fitnest.catalog.service.admin;

import az.fitnest.catalog.client.CachedUser;
import az.fitnest.catalog.client.UserServiceGrpcClient;
import az.fitnest.catalog.dto.PaginatedResponse;
import az.fitnest.catalog.dto.response.AdminReviewRow;
import az.fitnest.catalog.dto.response.GymReviewAuthorResponse;
import az.fitnest.catalog.model.entity.Review;
import az.fitnest.catalog.model.enums.ReviewStatus;
import az.fitnest.catalog.repository.ReviewRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Reviews of every gym for the admin "Rəylər" page: one query for reviews with their gym, one batch call for the authors. */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminReviewListService {

    static final int MAX_PAGE_SIZE = 100;

    private final ReviewRepository reviewRepository;
    private final UserServiceGrpcClient userServiceGrpcClient;

    @Transactional(readOnly = true)
    public PaginatedResponse<AdminReviewRow> list(ReviewStatus status, String search, String sort, int page, int pageSize) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        String text = search == null ? "" : search.trim();
        String like = text.isEmpty() ? "" : "%" + text.toLowerCase(Locale.ROOT) + "%";

        Page<Review> reviews = reviewRepository.findAdminList(status, like, text, PageRequest.of(safePage - 1, safeSize, sortOf(sort)));
        Map<Long, CachedUser> authors = authorsOf(reviews);

        return PaginatedResponse.<AdminReviewRow>builder()
                .items(reviews.getContent().stream().map(r -> row(r, authors.get(r.getUserId()))).toList())
                .total(reviews.getTotalElements())
                .page(safePage)
                .pageSize(safeSize)
                .build();
    }

    private Map<Long, CachedUser> authorsOf(Page<Review> reviews) {
        try {
            return userServiceGrpcClient.getUsersByIds(reviews.getContent().stream().map(Review::getUserId).filter(Objects::nonNull).toList());
        } catch (Exception e) {
            // The list still shows; authors fall back to "User <id>".
            log.warn("Review authors could not be loaded: {}", e.getMessage());
            return Map.of();
        }
    }

    private static AdminReviewRow row(Review r, CachedUser user) {
        String name = user != null ? (nz(user.getFirstName()) + " " + nz(user.getLastName())).trim() : "";
        GymReviewAuthorResponse author = GymReviewAuthorResponse.builder()
                .user_id(r.getUserId() != null ? r.getUserId().toString() : null)
                .full_name(name.isEmpty() ? "User " + r.getUserId() : name)
                .avatar_url(user != null ? user.getProfileImageUrl() : null)
                .build();
        return new AdminReviewRow(
                r.getId(),
                r.getRating(),
                r.getComment(),
                author,
                r.getStatus() != null ? r.getStatus().name() : null,
                r.getCreatedDate() != null ? r.getCreatedDate().toLocalDate() : null,
                r.getGym() != null ? r.getGym().getId() : r.getGymId(),
                r.getGym() != null ? r.getGym().getName() : null,
                // Same row as the name: the gym comes with the review (JOIN FETCH), no extra query.
                r.getGym() != null ? r.getGym().getCoverImageUrl() : null);
    }

    static Sort sortOf(String sort) {
        return switch (sort == null ? "" : sort.toLowerCase(Locale.ROOT)) {
            case "oldest" -> Sort.by(Sort.Direction.ASC, "createdDate");
            case "highest" -> Sort.by(Sort.Direction.DESC, "rating").and(Sort.by(Sort.Direction.DESC, "createdDate"));
            case "lowest" -> Sort.by(Sort.Direction.ASC, "rating").and(Sort.by(Sort.Direction.DESC, "createdDate"));
            case "gym_asc" -> Sort.by(Sort.Direction.ASC, "gym.name");
            case "gym_desc" -> Sort.by(Sort.Direction.DESC, "gym.name");
            default -> Sort.by(Sort.Direction.DESC, "createdDate");
        };
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
