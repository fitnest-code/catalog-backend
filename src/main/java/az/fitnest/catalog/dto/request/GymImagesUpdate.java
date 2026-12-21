package az.fitnest.catalog.dto.request;

import az.fitnest.catalog.exception.BadRequestException;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Every change of a gym's Şəkillər tab in one request: new category covers, new photos, removed photos and renamed
 * photos. {@code coverCategoryId} names the category whose new cover is also the gym's own cover.
 */
public record GymImagesUpdate(
        List<Cover> covers,
        Long coverCategoryId,
        List<NewRoom> newRooms,
        Set<Long> removedRoomIds,
        Map<Long, String> renamedRooms
) {

    public record Cover(Long categoryId, MultipartFile file) {}

    public record NewRoom(String name, Long categoryId, MultipartFile photo) {}

    /**
     * Pairs the multipart request's parallel lists. Lists that do not line up, a category with two covers, a room
     * renamed twice or a missing id are rejected here, before anything is read or stored.
     */
    public static GymImagesUpdate of(List<MultipartFile> coverFiles, List<Long> coverCategoryIds, Long coverCategoryId,
                                     List<String> roomNames, List<Long> roomCategoryIds, List<MultipartFile> roomPhotos,
                                     List<Long> removedRoomIds, List<Long> renamedRoomIds, List<String> renamedRoomNames) {
        List<MultipartFile> files = orEmpty(coverFiles);
        List<Long> categoryIds = orEmpty(coverCategoryIds);
        List<String> names = orEmpty(roomNames);
        List<MultipartFile> photos = orEmpty(roomPhotos);
        List<Long> roomCategories = orEmpty(roomCategoryIds);
        List<Long> renamedIds = orEmpty(renamedRoomIds);
        List<String> renamedNames = orEmpty(renamedRoomNames);
        if (files.size() != categoryIds.size() || names.size() != photos.size()
                || (!roomCategories.isEmpty() && roomCategories.size() != names.size())
                || renamedIds.size() != renamedNames.size()) {
            throw invalid();
        }

        List<Cover> covers = new ArrayList<>();
        Set<Long> coveredCategories = new HashSet<>();
        for (int i = 0; i < files.size(); i++) {
            if (categoryIds.get(i) == null || !coveredCategories.add(categoryIds.get(i))) throw invalid();
            covers.add(new Cover(categoryIds.get(i), files.get(i)));
        }
        List<NewRoom> newRooms = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            newRooms.add(new NewRoom(names.get(i), roomCategories.isEmpty() ? null : roomCategories.get(i), photos.get(i)));
        }
        Map<Long, String> renamed = new LinkedHashMap<>();
        for (int i = 0; i < renamedIds.size(); i++) {
            if (renamedIds.get(i) == null || renamed.put(renamedIds.get(i), renamedNames.get(i)) != null) throw invalid();
        }
        List<Long> removed = orEmpty(removedRoomIds);
        if (removed.stream().anyMatch(Objects::isNull)) throw invalid();
        return new GymImagesUpdate(covers, coverCategoryId, newRooms, new HashSet<>(removed), renamed);
    }

    public boolean isEmpty() {
        return covers.isEmpty() && newRooms.isEmpty() && removedRoomIds.isEmpty() && renamedRooms.isEmpty();
    }

    /** Covers first, then new photos: the order the files are checked, stored and applied in. */
    public List<MultipartFile> files() {
        List<MultipartFile> all = new ArrayList<>(covers.size() + newRooms.size());
        covers.forEach(cover -> all.add(cover.file()));
        newRooms.forEach(room -> all.add(room.photo()));
        return all;
    }

    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }

    private static BadRequestException invalid() {
        return new BadRequestException("GYM_IMAGES_INVALID", "error.gym_images_invalid");
    }
}
