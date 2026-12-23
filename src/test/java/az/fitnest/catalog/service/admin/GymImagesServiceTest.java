package az.fitnest.catalog.service.admin;

import az.fitnest.catalog.dto.request.GymImagesUpdate;
import az.fitnest.catalog.exception.BaseException;
import az.fitnest.catalog.model.entity.Category;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.model.entity.GymDescription;
import az.fitnest.catalog.model.entity.Room;
import az.fitnest.catalog.model.entity.RoomImage;
import az.fitnest.catalog.model.enums.GymStatus;
import az.fitnest.catalog.repository.GymRepository;
import az.fitnest.catalog.service.FileStorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class GymImagesServiceTest {

    @Mock
    private GymRepository gymRepository;
    @Mock
    private FileStorageService files;
    @Mock
    private PlatformTransactionManager transactionManager;

    private GymImagesService service;
    private Gym gym;
    private final Category pilates = category(1L);
    private final Category cycling = category(2L);
    private final AtomicInteger stored = new AtomicInteger();

    @BeforeEach
    void setUp() {
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(files.validateAndWrapImage(any())).thenAnswer(call -> call.getArgument(0));
        when(files.saveFile(any(), anyString())).thenAnswer(call -> call.getArgument(1) + "/new-" + stored.incrementAndGet());
        service = new GymImagesService(gymRepository, files, Runnable::run, transactionManager);

        gym = new Gym();
        gym.setId(10L);
        gym.setStatus(GymStatus.ACTIVE);
        gym.setCreationStep(7);
        gym.setCoverImageUrl("/old-cover");
        gym.setMainCategories(Set.of(pilates));
        gym.setSubCategories(Set.of(cycling));
        gym.setDescriptions(new ArrayList<>(List.of(GymDescription.builder().gym(gym).category(pilates).coverImageUrl("/old-cover").build())));
        gym.getRooms().add(room(100L, "Hamam", pilates, "/old-room"));
        gym.getRooms().add(room(101L, "Dolab", pilates, "/kept-room"));
        when(gymRepository.findById(10L)).thenReturn(Optional.of(gym));
    }

    @Test
    void liveGymChangesEverythingInOneGoAndDropsOnlyUnusedFiles() {
        service.update(10L, GymImagesUpdate.of(List.of(image()), List.of(1L), 1L,
                List.of(" Giriş "), List.of(2L), List.of(image()), List.of(100L), List.of(101L), List.of("Soyunma")));

        assertEquals("/gyms/covers/new-1", gym.getCoverImageUrl());
        assertEquals("/gyms/covers/new-1", gym.getDescriptions().get(0).getCoverImageUrl());
        assertEquals(Set.of("Soyunma", "Giriş"), names());
        Room added = gym.getRooms().stream().filter(r -> r.getName().equals("Giriş")).findFirst().orElseThrow();
        assertEquals(cycling, added.getCategory());
        assertEquals("/gyms/rooms/new-2", added.getImages().iterator().next().getPictureUrl());
        // A live gym stays live: no wizard step involved.
        assertEquals(GymStatus.ACTIVE, gym.getStatus());
        assertEquals(7, gym.getCreationStep());
        verify(files).deleteFilesAfterCommit(List.of("/old-cover", "/old-room"));
    }

    @Test
    void newPhotosWithTheSameNameAreAllSaved() {
        service.update(10L, GymImagesUpdate.of(null, null, null, List.of("Pilates", "Pilates", "Dolab", "Pilates"),
                List.of(1L, 1L, 1L, 1L), List.of(image(), image(), image(), image()), null, null, null));
        assertEquals(6, gym.getRooms().size());
    }

    @Test
    void anOldCoverTheGymStillShowsIsKept() {
        // Only the pilates cover changes; the gym's own cover (the same old file) is not part of the change.
        service.update(10L, GymImagesUpdate.of(List.of(image()), List.of(1L), null,
                null, null, null, null, null, null));
        assertEquals("/old-cover", gym.getCoverImageUrl());
        verify(files, never()).deleteFilesAfterCommit(any());
    }

    @Test
    void aChangeOutsideTheGymStoresNothing() {
        assertCode("ROOM_NOT_FOUND", () -> service.update(10L,
                GymImagesUpdate.of(null, null, null, List.of("A"), List.of(1L), List.of(image()), List.of(999L), null, null)));
        assertCode("CATEGORY_NOT_IN_GYM", () -> service.update(10L,
                GymImagesUpdate.of(List.of(image()), List.of(77L), null, null, null, null, null, null, null)));
        assertCode("ROOM_NAME_REQUIRED", () -> service.update(10L,
                GymImagesUpdate.of(null, null, null, List.of("  "), List.of(1L), List.of(image()), null, null, null)));
        assertCode("GYM_IMAGES_INVALID", () -> service.update(10L,
                GymImagesUpdate.of(null, null, null, List.of("A"), List.of(1L), List.of(new MockMultipartFile("f", new byte[0])), null, null, null)));
        verify(files, never()).saveFile(any(), anyString());
    }

    @Test
    void aCategoryHoldsAtMostNinePhotos() {
        List<String> names = IntStream.range(0, 8).mapToObj(i -> "P" + i).toList();
        List<MultipartFile> photos = names.stream().map(n -> (MultipartFile) image()).toList();
        assertCode("GYM_IMAGES_TOO_MANY", () -> service.update(10L, GymImagesUpdate.of(null, null, null,
                names, names.stream().map(n -> 1L).toList(), photos, null, null, null)));
        // Removing one makes room for it.
        service.update(10L, GymImagesUpdate.of(null, null, null,
                names, names.stream().map(n -> 1L).toList(), photos, List.of(100L), null, null));
        assertEquals(9, gym.getRooms().size());
    }

    @Test
    void filesOfAFailedSaveAreDeletedAgain() {
        when(gymRepository.save(any())).thenThrow(new IllegalStateException("db down"));
        assertThrows(IllegalStateException.class, () -> service.update(10L, GymImagesUpdate.of(List.of(image()), List.of(1L), 1L,
                List.of("A"), List.of(1L), List.of(image()), null, null, null)));
        verify(files).deleteFilesAsync(List.of("/gyms/covers/new-1", "/gyms/rooms/new-2"));
    }

    @Test
    void filesOfAFailedUploadAreDeletedAgain() {
        org.mockito.Mockito.doAnswer(call -> {
            int n = stored.incrementAndGet();
            if (n == 2) throw new IllegalStateException("storage down");
            return "/stored-" + n;
        }).when(files).saveFile(any(), anyString());
        assertThrows(IllegalStateException.class, () -> service.update(10L, GymImagesUpdate.of(List.of(image()), List.of(1L), null,
                List.of("A"), List.of(1L), List.of(image()), null, null, null)));
        verify(files).deleteFilesAsync(List.of("/stored-1"));
        verify(gymRepository, never()).save(any());
    }

    @Test
    void listsThatDoNotLineUpAreRejected() {
        assertCode("GYM_IMAGES_INVALID", () -> GymImagesUpdate.of(List.of(image()), List.of(), null, null, null, null, null, null, null));
        assertCode("GYM_IMAGES_INVALID", () -> GymImagesUpdate.of(List.of(image(), image()), List.of(1L, 1L), null, null, null, null, null, null, null));
        assertCode("GYM_IMAGES_INVALID", () -> GymImagesUpdate.of(null, null, null, List.of("A", "B"), null, List.of(image()), null, null, null));
        assertCode("GYM_IMAGES_INVALID", () -> GymImagesUpdate.of(null, null, null, null, null, null, null, List.of(1L, 1L), List.of("A", "B")));
    }

    private Set<String> names() {
        return gym.getRooms().stream().map(Room::getName).collect(java.util.stream.Collectors.toSet());
    }

    private static void assertCode(String code, Runnable call) {
        BaseException e = assertThrows(BaseException.class, call::run);
        assertEquals(code, e.getErrorCode());
    }

    private static MockMultipartFile image() {
        return new MockMultipartFile("file", "a.jpg", "image/jpeg", new byte[]{1, 2, 3});
    }

    private static Category category(Long id) {
        Category category = new Category();
        category.setId(id);
        return category;
    }

    private Room room(Long id, String name, Category category, String url) {
        Room room = Room.builder().name(name).gym(gym).category(category).build();
        room.setId(id);
        room.getImages().add(RoomImage.builder().room(room).pictureUrl(url).build());
        return room;
    }
}
