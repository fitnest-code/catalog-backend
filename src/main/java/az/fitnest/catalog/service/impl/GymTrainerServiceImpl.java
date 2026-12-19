package az.fitnest.catalog.service.impl;

import az.fitnest.catalog.client.UserServiceGrpcClient;
import az.fitnest.catalog.dto.*;
import az.fitnest.catalog.dto.request.*;
import az.fitnest.catalog.dto.response.*;
import az.fitnest.catalog.dto.response.GymTrainerResponse;
import az.fitnest.catalog.dto.PaginatedResponse;
import az.fitnest.catalog.dto.request.TrainerRequest;
import az.fitnest.catalog.dto.response.ProfessionResponse;
import az.fitnest.catalog.exception.ResourceNotFoundException;
import az.fitnest.catalog.model.entity.Profession;
import az.fitnest.catalog.model.entity.Trainer;
import az.fitnest.catalog.repository.GymRepository;
import az.fitnest.catalog.repository.ProfessionRepository;
import az.fitnest.catalog.repository.TrainerRepository;
import az.fitnest.catalog.repository.TrainerReservationDateRepository;
import az.fitnest.catalog.service.FileStorageService;
import az.fitnest.catalog.model.entity.LessonType;
import java.util.Map;
import az.fitnest.catalog.service.TranslationService;
import az.fitnest.catalog.util.UserContext;
import az.fitnest.catalog.client.CachedUser;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class GymTrainerServiceImpl implements az.fitnest.catalog.service.GymTrainerService {

    private final GymRepository gymRepository;
    private final TrainerRepository trainerRepository;
    private final ProfessionRepository professionRepository;
    private final az.fitnest.catalog.repository.TranslationRepository translationRepository;
    private final FileStorageService fileStorageService;
    private final TranslationService translationService;
    private final UserServiceGrpcClient userServiceGrpcClient;
    private final TrainerReservationDateRepository trainerReservationDateRepository;
    private final az.fitnest.catalog.repository.LessonTypeRepository lessonTypeRepository;
    private final java.util.concurrent.Executor imageUploadExecutor;

    @Transactional(readOnly = true)
    public PaginatedResponse<GymTrainerResponse> getTrainers(Long gymId, int page, int pageSize, String sortDir) {
        if (!gymRepository.existsById(gymId)) {
            throw new ResourceNotFoundException("GYM_NOT_FOUND", "error.gym_not_found");
        }
        Sort.Direction direction = "asc".equalsIgnoreCase(sortDir) ? Sort.Direction.ASC : Sort.Direction.DESC;
        Page<Trainer> trainerPage = trainerRepository.findByGymId(gymId, pageable(page, pageSize, Sort.by(direction, "id")));
        String userLanguage = resolveUserLanguage();
        List<GymTrainerResponse> items = trainerPage.getContent().stream()
                .map(t -> toGymTrainerDto(t, userLanguage))
                .collect(Collectors.toList());

        return PaginatedResponse.<GymTrainerResponse>builder()
                .items(items)
                .total(trainerPage.getTotalElements())
                .page(page)
                .pageSize(pageSize)
                .build();
    }

    @Transactional(readOnly = true)
    @Override
    public PaginatedResponse<GymTrainerResponseV2> getTrainersV2(Long gymId, int page, int pageSize, String sortDir) {
        return getTrainersV2(gymId, page, pageSize, sortDir, null);
    }

    @Transactional(readOnly = true)
    @Override
    public PaginatedResponse<GymTrainerResponseV2> getTrainersV2(Long gymId, int page, int pageSize, String sortDir, String search) {
        if (!gymRepository.existsById(gymId)) {
            throw new ResourceNotFoundException("GYM_NOT_FOUND", "error.gym_not_found");
        }
        Sort.Direction direction = "asc".equalsIgnoreCase(sortDir) ? Sort.Direction.ASC : Sort.Direction.DESC;
        String pat = az.fitnest.catalog.util.SearchText.likePattern(search);
        Page<Trainer> trainerPage;
        if (pat == null) {
            trainerPage = trainerRepository.findByGymId(gymId, pageable(page, pageSize, Sort.by(direction, "id")));
        } else {
            String digits = az.fitnest.catalog.util.SearchText.phoneDigits(search);
            String norm = az.fitnest.catalog.util.SearchText.normalize(search);
            String idText = norm.matches("\\d{1,18}") ? norm : "-";
            Pageable pg = pageable(page, pageSize, Sort.unsorted());
            String phonePat = digits == null ? "!" : "%" + digits + "%";
            trainerPage = direction == Sort.Direction.ASC
                    ? trainerRepository.searchAsc(gymId, pat, phonePat, idText, pg)
                    : trainerRepository.searchDesc(gymId, pat, phonePat, idText, pg);
        }
        String userLanguage = resolveUserLanguage();
        List<Trainer> content = trainerPage.getContent();
        // Fixed query count per page: links, professions, translations (not per trainer).
        Map<Long, List<Long>> lessonIds = new java.util.HashMap<>();
        Map<Long, java.util.Set<Long>> categoryIds = new java.util.HashMap<>();
        Map<String, String> tr = new java.util.HashMap<>();
        Map<Long, String> professionNames = new java.util.HashMap<>();
        if (!content.isEmpty()) {
            List<Long> ids = content.stream().map(Trainer::getId).toList();
            for (Object[] r : trainerRepository.findLessonAndCategoryLinks(ids)) {
                Long tid = ((Number) r[0]).longValue();
                lessonIds.computeIfAbsent(tid, k -> new java.util.ArrayList<>()).add(((Number) r[1]).longValue());
                if (r[2] != null) categoryIds.computeIfAbsent(tid, k -> new java.util.LinkedHashSet<>()).add(((Number) r[2]).longValue());
            }
            List<Long> profIds = content.stream().map(t -> t.getProfession() == null ? null : t.getProfession().getId())
                    .filter(java.util.Objects::nonNull).distinct().toList();
            professionRepository.findAllById(profIds).forEach(pr -> professionNames.put(pr.getId(), pr.getName()));
            if (userLanguage != null && !"AZ".equalsIgnoreCase(userLanguage)) {
                String lang = userLanguage.toUpperCase();
                translationRepository.findByEntityTypeAndEntityIdInAndLanguageCode("Trainer",
                        ids.stream().map(String::valueOf).toList(), lang)
                        .forEach(x -> tr.put("T" + x.getEntityId() + x.getFieldName(), x.getFieldValue()));
                if (!profIds.isEmpty()) {
                    translationRepository.findByEntityTypeAndEntityIdInAndLanguageCode("PROFESSION",
                            profIds.stream().map(String::valueOf).toList(), lang)
                            .forEach(x -> tr.put("P" + x.getEntityId() + x.getFieldName(), x.getFieldValue()));
                }
            }
        }
        List<GymTrainerResponseV2> items = content.stream().map(t -> {
            ProfessionResponse prof = null;
            if (t.getProfession() != null) {
                Long pid = t.getProfession().getId();
                String n = tr.get("P" + pid + "name");
                prof = ProfessionResponse.builder().id(pid)
                        .name(n != null && !n.isEmpty() ? n : professionNames.get(pid)).build();
            }
            String n = tr.get("T" + t.getId() + "name");
            String sn = tr.get("T" + t.getId() + "surname");
            return GymTrainerResponseV2.builder()
                    .trainer_id(t.getId().toString())
                    .name(n != null && !n.isEmpty() ? n : t.getName())
                    .surname(sn != null && !sn.isEmpty() ? sn : t.getSurname())
                    .profession(prof)
                    .picture(t.getPicture())
                    .phone(t.getPhone())
                    .email(t.getEmail())
                    .lessonTypeIds(lessonIds.getOrDefault(t.getId(), List.of()).stream().distinct().toList())
                    .categoryIds(new java.util.ArrayList<>(categoryIds.getOrDefault(t.getId(), java.util.Set.of())))
                    .build();
        }).collect(Collectors.toList());

        return PaginatedResponse.<GymTrainerResponseV2>builder()
                .items(items)
                .total(trainerPage.getTotalElements())
                .page(page)
                .pageSize(pageSize)
                .build();
    }

    @Transactional
    @CacheEvict(cacheNames = {"gym-detail", "main-page-gyms", "gym-listings"}, allEntries = true)
    public void addTrainer(Long gymId, TrainerRequest request, MultipartFile photo) {
        az.fitnest.catalog.model.entity.Gym gym = gymRepository.findById(gymId)
                .orElseThrow(() -> new ResourceNotFoundException("GYM_NOT_FOUND", "error.gym_not_found"));

        Trainer trainer = new Trainer();
        updateTrainerFromRequest(gymId, trainer, request);

        if (photo != null && !photo.isEmpty()) {
            MultipartFile validated = fileStorageService.validateAndWrapImage(photo);
            trainer.setPicture(fileStorageService.saveFile(validated, "/trainers"));
        }

        gym.getTrainers().add(trainer);
        gymRepository.save(gym);

        if (trainer.getId() != null) {
            translationService.copyAzForProperNouns("Trainer", trainer.getId().toString(), "name", trainer.getName());
            if (trainer.getSurname() != null) {
                translationService.copyAzForProperNouns("Trainer", trainer.getId().toString(), "surname", trainer.getSurname());
            }
        }
    }

    @Transactional
    @CacheEvict(cacheNames = {"gym-detail", "main-page-gyms", "gym-listings"}, allEntries = true)
    public void updateTrainer(Long gymId, Long trainerId, TrainerRequest request, MultipartFile photo) {
        Trainer trainer = trainerRepository.findById(trainerId)
                .orElseThrow(() -> new ResourceNotFoundException("TRAINER_NOT_FOUND", "error.trainer_not_found"));
        if (!gymId.equals(trainer.getGymId())) {
            throw new ResourceNotFoundException("TRAINER_NOT_FOUND", "error.trainer_not_found");
        }

        updateTrainerFromRequest(gymId, trainer, request);

        if (photo != null && !photo.isEmpty()) {
            MultipartFile validated = fileStorageService.validateAndWrapImage(photo);
            trainer.setPicture(fileStorageService.saveFile(validated, "/trainers", trainer.getPicture()));
        }

        trainerRepository.save(trainer);

        translationService.copyAzForProperNouns("Trainer", trainer.getId().toString(), "name", trainer.getName());
        if (trainer.getSurname() != null) {
            translationService.copyAzForProperNouns("Trainer", trainer.getId().toString(), "surname", trainer.getSurname());
        }
    }

    @Transactional
    @CacheEvict(cacheNames = {"gym-detail", "main-page-gyms", "gym-listings"}, allEntries = true)
    public void deleteTrainer(Long gymId, Long trainerId) {
        Trainer trainerToDelete = trainerRepository.findById(trainerId)
                .orElseThrow(() -> new ResourceNotFoundException("TRAINER_NOT_FOUND", "error.trainer_not_found"));
        if (!gymId.equals(trainerToDelete.getGymId())) {
            throw new ResourceNotFoundException("TRAINER_NOT_FOUND", "error.trainer_not_found");
        }

        if (trainerToDelete.getPicture() != null && !trainerToDelete.getPicture().isBlank()) {
            fileStorageService.deleteFilesAfterCommit(java.util.List.of(trainerToDelete.getPicture()));
        }
        trainerRepository.delete(trainerToDelete);
    }

    private void updateTrainerFromRequest(Long gymId, Trainer trainer, TrainerRequest request) {
        trainer.setName(request.name());
        trainer.setSurname(request.surname());

        if (request.professionId() != null) {
            Profession profession = professionRepository.findById(request.professionId())
                    .orElseThrow(() -> new ResourceNotFoundException("PROFESSION_NOT_FOUND", "error.profession_not_found"));
            trainer.setProfession(profession);
        } else {
            trainer.setProfession(null);
        }

        trainer.setPhone(az.fitnest.catalog.util.PhoneUtil.normalize(request.phone()));
        trainer.setEmail(request.email());

        if (request.lessonTypeIds() != null) {
            trainer.getEnabledLessonTypes().clear();
            trainer.getEnabledLessonTypes().addAll(resolveLessonTypes(gymId, request.lessonTypeIds()));
        }
    }

    /**
     * Lesson types belong to categories: a lesson type is available for a gym when
     * one of the gym's categories contains it.
     */
    private List<LessonType> resolveLessonTypes(Long gymId, List<Long> lessonTypeIds) {
        if (lessonTypeIds.isEmpty()) {
            return List.of();
        }

        az.fitnest.catalog.model.entity.Gym gym = gymRepository.findById(gymId)
                .orElseThrow(() -> new ResourceNotFoundException("GYM_NOT_FOUND", "error.gym_not_found"));

        java.util.Map<Long, LessonType> availableById = gym.getAvailableLessonTypes().stream()
                .collect(Collectors.toMap(LessonType::getId, lt -> lt));

        List<LessonType> resolved = new java.util.ArrayList<>();
        for (Long id : lessonTypeIds) {
            LessonType lessonType = availableById.get(id);
            if (lessonType == null) {
                throw new ResourceNotFoundException("LESSON_TYPE_NOT_FOUND", "error.lesson_type_not_found");
            }
            resolved.add(lessonType);
        }
        return resolved;
    }

    public void updateTrainerPhoto(Long gymId, Long trainerId, MultipartFile file) {
        MultipartFile validatedFile = fileStorageService.validateAndWrapImage(file);

        Trainer trainer = trainerRepository.findById(trainerId)
                .orElseThrow(() -> new ResourceNotFoundException("TRAINER_NOT_FOUND", "error.trainer_not_found"));
        if (!gymId.equals(trainer.getGymId())) {
            throw new ResourceNotFoundException("TRAINER_NOT_FOUND", "error.trainer_not_found");
        }

        String newUrl = fileStorageService.saveFile(validatedFile, "/trainers", trainer.getPicture());
        updateTrainerPhotoInternal(trainerId, newUrl);
    }

    @Transactional
    @CacheEvict(cacheNames = {"gym-detail", "main-page-gyms", "gym-listings"}, allEntries = true)
    protected void updateTrainerPhotoInternal(Long trainerId, String newUrl) {
        Trainer trainer = trainerRepository.findById(trainerId).get();
        trainer.setPicture(newUrl);
        trainerRepository.save(trainer);
    }

    private GymTrainerResponse toGymTrainerDto(Trainer t, String language) {
        ProfessionResponse professionDto = null;
        if (t.getProfession() != null) {
            String localizedName = translationService.getTranslatedValue("PROFESSION", String.valueOf(t.getProfession().getId()), "name", language);
            if (localizedName == null || localizedName.isEmpty()) {
                localizedName = t.getProfession().getName();
            }
            professionDto = ProfessionResponse.builder()
                    .id(t.getProfession().getId())
                    .name(localizedName)
                    .build();
        }

        java.util.List<Long> lessonTypeIds = new java.util.ArrayList<>();
        if (t.getEnabledLessonTypes() != null) {
            for (LessonType lt : t.getEnabledLessonTypes()) {
                lessonTypeIds.add(lt.getId());
            }
        }

        String localizedName = translationService.getTranslatedValue("Trainer", String.valueOf(t.getId()), "name", language);
        if (localizedName == null || localizedName.isEmpty()) {
            localizedName = t.getName();
        }
        String localizedSurname = translationService.getTranslatedValue("Trainer", String.valueOf(t.getId()), "surname", language);
        if (localizedSurname == null || localizedSurname.isEmpty()) {
            localizedSurname = t.getSurname();
        }

        return GymTrainerResponse.builder()
                .trainer_id(t.getId() != null ? t.getId().toString() : null)
                .name(localizedName)
                .surname(localizedSurname)
                .profession(professionDto)
                .picture(t.getPicture())
                .phone(t.getPhone())
                .email(t.getEmail())
                .lessonTypeIds(lessonTypeIds)
                .build();
    }

    private Pageable pageable(int page, int size, Sort sort) {
        int safePage = Math.max(page, 1) - 1;
        int safeSize = Math.max(1, Math.min(size, 100));
        return PageRequest.of(safePage, safeSize, sort);
    }

    private String resolveUserLanguage() {
        return az.fitnest.catalog.util.UserContext.getUserLanguage();
    }

    private String resolveUserLanguage(Long userId) {
        return az.fitnest.catalog.util.UserContext.getUserLanguage();
    }

    @Transactional
    @CacheEvict(cacheNames = {"gym-detail", "main-page-gyms", "gym-listings"}, allEntries = true)
    public void toggleTrainerReservation(Long gymId, Long trainerId, boolean enabled, Long lessonId) {
        Trainer trainer = trainerRepository.findById(trainerId)
                .orElseThrow(() -> new ResourceNotFoundException("TRAINER_NOT_FOUND", "error.trainer_not_found"));
        if (!gymId.equals(trainer.getGymId())) {
            throw new ResourceNotFoundException("TRAINER_NOT_FOUND", "error.trainer_not_found");
        }

        if (lessonId != null) {
            List<LessonType> resolved = resolveLessonTypes(gymId, List.of(lessonId));
            LessonType lesson = resolved.get(0);
            if (enabled) {
                trainer.getEnabledLessonTypes().add(lesson);
            } else {
                trainer.getEnabledLessonTypes().remove(lesson);
            }
        }

        trainerRepository.save(trainer);
    }

    @Transactional
    public void addTrainerAvailability(Long gymId, Long trainerId, Long lessonId, az.fitnest.catalog.dto.request.TrainerAvailabilityRequest request) {
        Trainer trainer = trainerRepository.findById(trainerId)
                .orElseThrow(() -> new ResourceNotFoundException("TRAINER_NOT_FOUND", "error.trainer_not_found"));
        if (!gymId.equals(trainer.getGymId())) {
            throw new ResourceNotFoundException("TRAINER_NOT_FOUND", "error.trainer_not_found");
        }

        LessonType lessonType = resolveLessonTypes(gymId, List.of(lessonId)).get(0);

        if (request.getStartTime().isAfter(request.getEndTime()) || request.getStartTime().equals(request.getEndTime())) {
            throw new az.fitnest.catalog.exception.BadRequestException("INVALID_TIME_RANGE", "error.invalid_time_range");
        }

        if (trainerReservationDateRepository.existsOverlappingAvailability(trainerId, request.getDate(), request.getStartTime(), request.getEndTime())) {
            throw new az.fitnest.catalog.exception.BadRequestException("TRAINER_AVAILABILITY_OVERLAP", "error.trainer_availability_overlap");
        }

        az.fitnest.catalog.model.entity.TrainerReservationDate availability = az.fitnest.catalog.model.entity.TrainerReservationDate.builder()
                .trainer(trainer)
                .classType(lessonType)
                .gymId(gymId)
                .date(request.getDate())
                .startTime(request.getStartTime())
                .endTime(request.getEndTime())
                .emptySpaces(request.getEmptySpaces())
                .build();
        trainerReservationDateRepository.save(availability);

        gymRepository.findById(gymId).ifPresent(gym -> {
            if (!Boolean.TRUE.equals(gym.getIsReservationEnabled())) {
                gym.setIsReservationEnabled(true);
                gymRepository.save(gym);
            }
        });
    }

    public void addTrainers(Long gymId, List<String> names, List<String> surnames, List<Long> professionIds,
                           List<String> emails, List<String> phones, List<MultipartFile> photos, List<String> lessonTypesPerTrainer) {
        if (names == null) return;

        List<java.util.concurrent.CompletableFuture<String>> futures = new java.util.ArrayList<>();
        if (photos != null) {
            for (MultipartFile photo : photos) {
                if (photo != null && !photo.isEmpty()) {
                    MultipartFile validated = fileStorageService.validateAndWrapImage(photo);
                    futures.add(java.util.concurrent.CompletableFuture.supplyAsync(() -> 
                        fileStorageService.saveFile(validated, "/trainers"), 
                        imageUploadExecutor
                    ));
                } else {
                    futures.add(java.util.concurrent.CompletableFuture.completedFuture(null));
                }
            }
        }

        List<String> photoUrls = futures.stream()
                .map(java.util.concurrent.CompletableFuture::join)
                .toList();

        addTrainersInternal(gymId, names, surnames, professionIds, emails, phones, photoUrls, lessonTypesPerTrainer);
    }

    @Transactional
    @CacheEvict(cacheNames = {"gym-detail", "main-page-gyms", "gym-listings"}, allEntries = true)
    protected void addTrainersInternal(Long gymId, List<String> names, List<String> surnames, List<Long> professionIds,
                                      List<String> emails, List<String> phones, List<String> photoUrls, List<String> lessonTypesPerTrainer) {
        az.fitnest.catalog.model.entity.Gym gym = gymRepository.findById(gymId)
                .orElseThrow(() -> new ResourceNotFoundException("GYM_NOT_FOUND", "error.gym_not_found"));

        List<LessonType> gymLessons = new java.util.ArrayList<>(gym.getAvailableLessonTypes());

        for (int i = 0; i < names.size(); i++) {
            Trainer trainer = new Trainer();
            trainer.setName(names.get(i));

            if (surnames != null && i < surnames.size()) {
                trainer.setSurname(surnames.get(i));
            }
            if (emails != null && i < emails.size()) {
                trainer.setEmail(emails.get(i));
            }
            if (phones != null && i < phones.size()) {
                trainer.setPhone(az.fitnest.catalog.util.PhoneUtil.normalize(phones.get(i)));
            }

            if (professionIds != null && i < professionIds.size() && professionIds.get(i) != null && professionIds.get(i) > 0) {
                Profession profession = professionRepository.findById(professionIds.get(i))
                        .orElseThrow(() -> new ResourceNotFoundException("PROFESSION_NOT_FOUND", "error.profession_not_found"));
                trainer.setProfession(profession);
            }

            if (photoUrls != null && i < photoUrls.size()) {
                trainer.setPicture(photoUrls.get(i));
            }

            if (lessonTypesPerTrainer != null && i < lessonTypesPerTrainer.size()) {
                String str = lessonTypesPerTrainer.get(i);
                if (str != null && !str.isBlank()) {
                    for (String item : str.split(",")) {
                        String trimmed = item.trim();
                        if (trimmed.isEmpty()) continue;
                        gymLessons.stream()
                            .filter(gl -> trimmed.equalsIgnoreCase(gl.getName()) || trimmed.equals(String.valueOf(gl.getId())))
                            .findFirst()
                            .ifPresent(trainer.getEnabledLessonTypes()::add);
                    }
                }
            }

            gym.getTrainers().add(trainer);
        }
        gymRepository.save(gym);

        for (Trainer trainer : gym.getTrainers()) {
            if (trainer.getId() != null) {
                translationService.copyAzForProperNouns("Trainer", trainer.getId().toString(), "name", trainer.getName());
                if (trainer.getSurname() != null) {
                    translationService.copyAzForProperNouns("Trainer", trainer.getId().toString(), "surname", trainer.getSurname());
                }
            }
        }
    }

    @Override
    public void addTrainersWithUrls(Long gymId, List<String> names, List<String> surnames, List<Long> professionIds,
                                    List<String> emails, List<String> phones, List<String> photoUrls, List<String> lessonTypesPerTrainer) {
        addTrainersInternal(gymId, names, surnames, professionIds, emails, phones, photoUrls, lessonTypesPerTrainer);
    }
}
