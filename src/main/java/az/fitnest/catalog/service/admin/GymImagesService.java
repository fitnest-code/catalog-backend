package az.fitnest.catalog.service.admin;

import az.fitnest.catalog.dto.request.GymImagesUpdate;
import az.fitnest.catalog.exception.BadRequestException;
import az.fitnest.catalog.exception.ResourceNotFoundException;
import az.fitnest.catalog.model.entity.Category;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.model.entity.GymDescription;
import az.fitnest.catalog.model.entity.Room;
import az.fitnest.catalog.model.entity.RoomImage;
import az.fitnest.catalog.repository.GymRepository;
import az.fitnest.catalog.service.FileStorageService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Edits a gym's photos in any status (the creation wizard's step 5 is for drafts only). One request, one outcome:
 * everything is checked before a file is stored, the files are stored outside the transaction, the rows change in
 * one transaction, and the files of a request that fails are deleted again.
 */
@Service
@Slf4j
public class GymImagesService {

    /** Same limits as the admin's Şəkillər tab. */
    static final int MAX_PHOTOS_PER_CATEGORY = 9;
    static final long MAX_UPLOAD_BYTES = 48L * 1024 * 1024;
    static final int MAX_NAME_LENGTH = 255;

    private final GymRepository gymRepository;
    private final FileStorageService fileStorageService;
    private final Executor uploadExecutor;
    private final TransactionTemplate writeTx;
    private final TransactionTemplate readTx;

    public GymImagesService(GymRepository gymRepository, FileStorageService fileStorageService,
                            @Qualifier("imageUploadExecutor") Executor uploadExecutor,
                            PlatformTransactionManager transactionManager) {
        this.gymRepository = gymRepository;
        this.fileStorageService = fileStorageService;
        this.uploadExecutor = uploadExecutor;
        this.writeTx = new TransactionTemplate(transactionManager);
        this.readTx = new TransactionTemplate(transactionManager);
        this.readTx.setReadOnly(true);
    }

    @Caching(evict = {
            @CacheEvict(cacheNames = "gym-images", key = "#gymId"),
            @CacheEvict(cacheNames = "gym-detail", allEntries = true)
    })
    public void update(Long gymId, GymImagesUpdate change) {
        List<MultipartFile> files = checkedFiles(change.files());
        readTx.executeWithoutResult(status -> plan(loadGym(gymId), change));
        if (change.isEmpty()) {
            return;
        }

        List<String> urls = store(files, change.covers().size());
        try {
            writeTx.executeWithoutResult(status -> apply(loadGym(gymId), change, urls));
        } catch (RuntimeException e) {
            fileStorageService.deleteFilesAsync(urls);
            throw e;
        }
        log.info("Gym {} photos: {} covers, {} added, {} removed, {} renamed", gymId, change.covers().size(),
                change.newRooms().size(), change.removedRoomIds().size(), change.renamedRooms().size());
    }

    /** Sizes first (no bytes read), then each file's type and content. */
    private List<MultipartFile> checkedFiles(List<MultipartFile> files) {
        if (files.stream().anyMatch(file -> file == null || file.isEmpty())) {
            throw new BadRequestException("GYM_IMAGES_INVALID", "error.gym_images_invalid");
        }
        if (files.stream().mapToLong(MultipartFile::getSize).sum() > MAX_UPLOAD_BYTES) {
            throw new BadRequestException("GYM_IMAGES_TOO_LARGE", "error.gym_images_too_large");
        }
        return files.stream().map(fileStorageService::validateAndWrapImage).toList();
    }

    /** All files at once on the upload pool, covers first; if one fails, the ones already stored are deleted. */
    private List<String> store(List<MultipartFile> files, int covers) {
        List<CompletableFuture<String>> uploads = IntStream.range(0, files.size())
                .mapToObj(i -> CompletableFuture.supplyAsync(() ->
                        fileStorageService.saveFile(files.get(i), i < covers ? "/gyms/covers" : "/gyms/rooms"), uploadExecutor))
                .toList();
        try {
            CompletableFuture.allOf(uploads.toArray(CompletableFuture[]::new)).join();
        } catch (CompletionException e) {
            fileStorageService.deleteFilesAsync(uploads.stream()
                    .filter(upload -> !upload.isCompletedExceptionally())
                    .map(CompletableFuture::join)
                    .toList());
            throw e.getCause() instanceof RuntimeException cause ? cause : e;
        }
        return uploads.stream().map(CompletableFuture::join).toList();
    }

    /** What the gym allows this change to touch; throws when the change reaches outside the gym or its limits. */
    private Plan plan(Gym gym, GymImagesUpdate change) {
        Map<Long, Category> categories = Stream.concat(gym.getMainCategories().stream(), gym.getSubCategories().stream())
                .collect(Collectors.toMap(Category::getId, Function.identity(), (a, b) -> a));
        Map<Long, Room> rooms = gym.getRooms().stream().collect(Collectors.toMap(Room::getId, Function.identity()));

        Stream<Long> named = Stream.concat(Stream.concat(
                        change.covers().stream().map(GymImagesUpdate.Cover::categoryId),
                        change.newRooms().stream().map(GymImagesUpdate.NewRoom::categoryId)),
                Stream.of(change.coverCategoryId()));
        if (named.filter(Objects::nonNull).anyMatch(id -> !categories.containsKey(id))) {
            throw new BadRequestException("CATEGORY_NOT_IN_GYM", "error.category_not_in_gym");
        }
        Set<Long> touched = new HashSet<>(change.removedRoomIds());
        touched.addAll(change.renamedRooms().keySet());
        if (!rooms.keySet().containsAll(touched)) {
            throw new ResourceNotFoundException("ROOM_NOT_FOUND", "error.room_not_found");
        }
        change.newRooms().forEach(room -> checkName(room.name()));
        change.renamedRooms().values().forEach(GymImagesService::checkName);

        // A category may hold at most 9 photos after the change; one already over it may still lose or rename some.
        Map<Long, Long> after = new HashMap<>();
        rooms.values().stream().filter(room -> !change.removedRoomIds().contains(room.getId()))
                .forEach(room -> after.merge(categoryIdOf(room), 1L, Long::sum));
        Set<Long> growing = new HashSet<>();
        change.newRooms().forEach(room -> {
            after.merge(room.categoryId(), 1L, Long::sum);
            growing.add(room.categoryId());
        });
        if (growing.stream().anyMatch(id -> after.get(id) > MAX_PHOTOS_PER_CATEGORY)) {
            throw new BadRequestException("GYM_IMAGES_TOO_MANY", "error.gym_images_too_many");
        }
        return new Plan(categories, rooms);
    }

    private void apply(Gym gym, GymImagesUpdate change, List<String> urls) {
        Plan plan = plan(gym, change);
        List<String> replaced = new ArrayList<>();

        Map<Long, GymDescription> descriptions = gym.getDescriptions().stream()
                .filter(description -> description.getCategory() != null)
                .collect(Collectors.toMap(description -> description.getCategory().getId(), Function.identity(), (a, b) -> a));
        for (int i = 0; i < change.covers().size(); i++) {
            Long categoryId = change.covers().get(i).categoryId();
            String url = urls.get(i);
            GymDescription description = descriptions.get(categoryId);
            if (description == null) {
                description = GymDescription.builder().gym(gym).category(plan.categories().get(categoryId)).build();
                gym.getDescriptions().add(description);
            }
            replaced.add(description.getCoverImageUrl());
            description.setCoverImageUrl(url);
            if (categoryId.equals(change.coverCategoryId())) {
                replaced.add(gym.getCoverImageUrl());
                gym.setCoverImageUrl(url);
            }
        }

        for (Long roomId : change.removedRoomIds()) {
            Room room = plan.rooms().get(roomId);
            room.getImages().forEach(image -> replaced.add(image.getPictureUrl()));
            gym.getRooms().remove(room);
        }
        change.renamedRooms().forEach((roomId, name) -> {
            if (!change.removedRoomIds().contains(roomId)) plan.rooms().get(roomId).setName(name.trim());
        });

        int offset = change.covers().size();
        for (int i = 0; i < change.newRooms().size(); i++) {
            GymImagesUpdate.NewRoom added = change.newRooms().get(i);
            Room room = Room.builder().name(added.name().trim()).gym(gym)
                    .category(added.categoryId() == null ? null : plan.categories().get(added.categoryId())).build();
            room.getImages().add(RoomImage.builder().room(room).pictureUrl(urls.get(offset + i)).build());
            gym.getRooms().add(room);
        }
        gymRepository.save(gym);

        // Old files go once the change is committed, unless the gym still shows them somewhere.
        Set<String> inUse = new HashSet<>();
        inUse.add(gym.getCoverImageUrl());
        gym.getDescriptions().forEach(description -> inUse.add(description.getCoverImageUrl()));
        List<String> stale = replaced.stream().filter(url -> url != null && !url.isBlank() && !inUse.contains(url))
                .distinct().toList();
        if (!stale.isEmpty()) {
            fileStorageService.deleteFilesAfterCommit(stale);
        }
    }

    private Gym loadGym(Long gymId) {
        return gymRepository.findById(gymId)
                .orElseThrow(() -> new ResourceNotFoundException("GYM_NOT_FOUND", "error.gym_not_found"));
    }

    private static Long categoryIdOf(Room room) {
        return room.getCategory() == null ? null : room.getCategory().getId();
    }

    private static void checkName(String name) {
        if (name == null || name.isBlank()) {
            throw new BadRequestException("ROOM_NAME_REQUIRED", "error.room_name_required");
        }
        if (name.trim().length() > MAX_NAME_LENGTH) {
            throw new BadRequestException("ROOM_NAME_TOO_LONG", "error.room_name_too_long");
        }
    }

    private record Plan(Map<Long, Category> categories, Map<Long, Room> rooms) {}
}
