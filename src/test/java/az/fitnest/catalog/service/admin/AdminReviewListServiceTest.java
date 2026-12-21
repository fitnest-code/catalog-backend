package az.fitnest.catalog.service.admin;

import az.fitnest.catalog.client.CachedUser;
import az.fitnest.catalog.client.UserServiceGrpcClient;
import az.fitnest.catalog.dto.PaginatedResponse;
import az.fitnest.catalog.dto.response.AdminReviewRow;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.model.entity.Review;
import az.fitnest.catalog.model.enums.ReviewStatus;
import az.fitnest.catalog.repository.ReviewRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminReviewListServiceTest {

    private final ReviewRepository reviews = mock(ReviewRepository.class);
    private final UserServiceGrpcClient users = mock(UserServiceGrpcClient.class);
    private final AdminReviewListService service = new AdminReviewListService(reviews, users);

    private static Review review(long id, long userId, long gymId, String gymName) {
        Gym gym = new Gym();
        gym.setId(gymId);
        gym.setName(gymName);
        gym.setCoverImageUrl("gyms/" + gymId + "/cover.jpg");
        Review r = new Review();
        r.setId(id);
        r.setUserId(userId);
        r.setGym(gym);
        r.setRating(4);
        r.setStatus(ReviewStatus.PENDING);
        return r;
    }

    @Test
    void rowsCarryGymAndAuthorsComeFromOneBatchCall() {
        when(reviews.findAdminList(any(), any(), any(), any())).thenReturn(new PageImpl<>(List.of(review(1, 7, 10, "Atlas"), review(2, 8, 11, "Mars"))));
        when(users.getUsersByIds(anyCollection())).thenReturn(Map.of(7L, CachedUser.builder().userId(7L).firstName("Aysel").lastName("Məmmədova").build()));

        PaginatedResponse<AdminReviewRow> res = service.list(null, null, null, 1, 10);

        assertThat(res.items()).extracting(AdminReviewRow::gym_name).containsExactly("Atlas", "Mars");
        assertThat(res.items()).extracting(AdminReviewRow::gym_image_url).containsExactly("gyms/10/cover.jpg", "gyms/11/cover.jpg");
        assertThat(res.items().get(0).author().full_name()).isEqualTo("Aysel Məmmədova");
        assertThat(res.items().get(1).author().full_name()).isEqualTo("User 8");
        verify(users, times(1)).getUsersByIds(anyCollection());
    }

    @Test
    void searchIsTrimmedLowerCasedAndPagingIsClamped() {
        when(reviews.findAdminList(any(), any(), any(), any())).thenReturn(new PageImpl<>(List.of()));
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);

        PaginatedResponse<AdminReviewRow> res = service.list(ReviewStatus.ACCEPTED, "  ATLAS ", "gym_asc", 0, 5000);

        verify(reviews).findAdminList(eq(ReviewStatus.ACCEPTED), eq("%atlas%"), eq("ATLAS"), pageable.capture());
        assertThat(pageable.getValue().getPageNumber()).isZero();
        assertThat(pageable.getValue().getPageSize()).isEqualTo(AdminReviewListService.MAX_PAGE_SIZE);
        assertThat(pageable.getValue().getSort()).isEqualTo(Sort.by(Sort.Direction.ASC, "gym.name"));
        assertThat(res.page()).isEqualTo(1);
    }

    @Test
    void authorLookupFailureStillReturnsTheList() {
        when(reviews.findAdminList(any(), any(), any(), any())).thenReturn(new PageImpl<>(List.of(review(1, 7, 10, "Atlas"))));
        when(users.getUsersByIds(anyCollection())).thenThrow(new RuntimeException("down"));

        assertThat(service.list(null, "", null, 1, 10).items().get(0).author().full_name()).isEqualTo("User 7");
    }
}
