package az.fitnest.catalog.landing;

import az.fitnest.catalog.dto.response.MapPlaceResponse;
import az.fitnest.catalog.dto.response.MapPlaceResponse.Kind;
import az.fitnest.catalog.dto.v4.GymMembershipPolicyV4.Tier;
import az.fitnest.catalog.service.homegym.HomeGymRuleService;
import az.fitnest.catalog.service.homegym.HomeGymRuleService.HomeGymInfo;
import az.fitnest.catalog.service.PackageDirectory;
import az.fitnest.catalog.landing.LandingCatalog.Entry;
import az.fitnest.catalog.landing.LandingCatalog.Listing;
import az.fitnest.catalog.landing.LandingCatalog.Localized;
import az.fitnest.catalog.landing.dto.LandingCategory;
import az.fitnest.catalog.landing.dto.LandingFilters;
import az.fitnest.catalog.landing.dto.LandingGymCard;
import az.fitnest.catalog.landing.dto.LandingGymDetail;
import az.fitnest.catalog.landing.dto.LandingPlanServices;
import az.fitnest.catalog.landing.dto.LandingLogo;
import az.fitnest.catalog.landing.dto.LandingPlace;
import az.fitnest.catalog.landing.dto.LandingStats;
import az.fitnest.catalog.landing.dto.LandingStoreCard;
import az.fitnest.catalog.landing.dto.LandingWorkHours;
import az.fitnest.catalog.mapper.GymMapper;
import az.fitnest.catalog.model.entity.Address;
import az.fitnest.catalog.model.entity.Category;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.model.entity.GymDescription;
import az.fitnest.catalog.model.entity.GymImage;
import az.fitnest.catalog.model.entity.GymSubscription;
import az.fitnest.catalog.model.entity.Room;
import az.fitnest.catalog.model.entity.RoomImage;
import az.fitnest.catalog.model.entity.Store;
import az.fitnest.catalog.model.entity.StoreDiscount;
import az.fitnest.catalog.model.entity.StoreWorkHours;
import az.fitnest.catalog.model.entity.SupportedService;
import az.fitnest.catalog.model.entity.Translation;
import az.fitnest.catalog.repository.CategoryRepository;
import az.fitnest.catalog.repository.GymImageRepository;
import az.fitnest.catalog.repository.GymRepository;
import az.fitnest.catalog.repository.TrainerRepository;
import az.fitnest.catalog.service.GymMembershipPolicyV4Service;
import az.fitnest.catalog.service.landing.LandingMembershipSupport;
import az.fitnest.catalog.util.AzerbaijanLocations;
import az.fitnest.catalog.util.PublicLandingMedia;
import az.fitnest.order.grpc.SubscriptionPackageInfo;
import az.fitnest.order.grpc.SubscriptionPackageOption;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.Session;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.text.Collator;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static az.fitnest.catalog.landing.LandingText.clean;
import static az.fitnest.catalog.landing.LandingText.firstNonBlank;
import static az.fitnest.catalog.landing.LandingText.fold;

/** Reads all public gyms and stores with a fixed number of queries, however many gyms there are. */
@Slf4j
@Component
@RequiredArgsConstructor
class LandingCatalogLoader {

    static final String MEDIA_PATH = "/landing/v1/media/";

    private static final int MAX_GALLERY_IMAGES = 16;
    private static final int MAX_CARD_PHOTOS = 6;
    private static final int MAX_SUMMARY_CHARS = 320;
    private static final int MAX_AMENITIES = 24;
    private static final int MAX_CATEGORIES = 8;
    private static final int MAX_LOGOS = 500;
    private static final int MAX_DESCRIPTION_CHARS = 2000;
    private static final int NEW_STORE_DAYS = 30;
    private static final List<String> TIERS = LandingMembershipSupport.tiersFrom(LandingMembershipSupport.BRONZE);
    private static final Set<String> OTHER_CATEGORY = Set.of("diger", "other", "другое");
    private static final DateTimeFormatter STORE_TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final EntityManager entityManager;
    private final GymRepository gymRepository;
    private final GymImageRepository gymImageRepository;
    private final CategoryRepository categoryRepository;
    private final TrainerRepository trainerRepository;
    private final GymMembershipPolicyV4Service membershipPolicyService;
    private final PackageDirectory packageDirectory;
    private final HomeGymRuleService homeGymRuleService;

    @Transactional(readOnly = true)
    public LandingCatalog load() {
        // Each list of a gym (hours, rooms, plans…) comes in one query for all gyms instead of one per gym.
        entityManager.unwrap(Session.class).setSubselectFetchingEnabled(true);
        // Into the session first, so reading a gym's or a room's category below costs no query.
        categoryRepository.findAll();

        List<Gym> gyms = entityManager.createQuery("""
                select g from Gym g
                where g.status = az.fitnest.catalog.model.enums.GymStatus.ACTIVE
                order by g.createdDate desc, g.id desc""", Gym.class).getResultList();
        List<Store> stores = entityManager.createQuery("""
                select s from Store s where upper(s.status) = 'ACTIVE'
                order by s.createdDate desc, s.id desc""", Store.class).getResultList();
        Map<Long, List<String>> photos = photosByGym();
        Map<Long, Set<Long>> offered = membershipPolicyService.offeredPackageIdsByGym(
                gyms.stream().map(Gym::getId).toList());
        List<SubscriptionPackageInfo> plans = plans();
        Map<Long, String> planNames = plans.stream().filter(SubscriptionPackageInfo::getIsActive).collect(Collectors.toMap(
                SubscriptionPackageInfo::getPackageId, SubscriptionPackageInfo::getName, (first, second) -> first));
        Map<Long, List<String>> tiers = new HashMap<>();
        Map<Long, Map<String, List<SupportedService>>> servicesByTier = new HashMap<>();
        for (Gym gym : gyms) {
            tiers.put(gym.getId(), tiers(gym, offered.get(gym.getId()), planNames));
            servicesByTier.put(gym.getId(), servicesByTier(gym, offered.get(gym.getId()), planNames));
        }

        Media media = new Media();
        Translations translations = translations();
        Map<LandingLanguage, Localized> byLanguage = new EnumMap<>(LandingLanguage.class);
        for (LandingLanguage language : LandingLanguage.values()) {
            byLanguage.put(language, localize(gyms, photos, tiers, servicesByTier, language, translations, media));
        }
        Listing<LandingStoreCard> storeList = storeList(stores, planNames, media);
        List<LandingLogo> logos = gymImageRepository.findActiveGymLogos(MAX_LOGOS).stream()
                .map(logo -> new LandingLogo(String.valueOf(logo.getGymId()), logo.getName(), media.url(logo.getUrl())))
                .filter(logo -> logo.logoUrl() != null)
                .toList();
        Map<Long, LandingStoreCard> storesById = storeList.entries().stream().map(Entry::card)
                .collect(Collectors.toUnmodifiableMap(LandingStoreCard::storeId, Function.identity()));
        return new LandingCatalog(Collections.unmodifiableMap(byLanguage), storeList, storesById, logos,
                stats(tiers, stores.size(), plans), mapPlaces(gyms, byLanguage.get(LandingLanguage.AZ), stores, storeList),
                Set.copyOf(media.ids));
    }

    private Localized localize(List<Gym> gyms, Map<Long, List<String>> photos, Map<Long, List<String>> tiers,
                               Map<Long, Map<String, List<SupportedService>>> servicesByTier,
                               LandingLanguage language, Translations translations, Media media) {
        List<Entry<LandingGymCard>> entries = new ArrayList<>(gyms.size());
        Map<Long, LandingGymDetail> details = HashMap.newHashMap(gyms.size());
        for (Gym gym : gyms) {
            LandingGymDetail detail = detail(gym, photos.getOrDefault(gym.getId(), List.of()),
                    tiers.get(gym.getId()), servicesByTier.get(gym.getId()), language, translations, media);
            LandingGymCard card = detail.card();
            details.put(gym.getId(), detail);
            entries.add(new Entry<>(card.gymId(), card,
                    place(card.gymId(), card.coverImageUrl(), card.latitude(), card.longitude()),
                    card.city(), card.rayon(), card.categories().stream().map(LandingCategory::name).toList(),
                    card.accessMemberships(),
                    searchText(card.name(), card.location(), card.city(), card.rayon(), detail.description())));
        }
        // All districts of the capital, also those without a gym yet.
        boolean hasBaki = entries.stream().anyMatch(entry -> AzerbaijanLocations.BAKI.equals(entry.city()));
        return new Localized(listing(entries, hasBaki
                ? Map.of(AzerbaijanLocations.BAKI, AzerbaijanLocations.BAKI_RAYONS)
                : Map.of()), Map.copyOf(details));
    }

    private static Listing<LandingStoreCard> storeList(List<Store> stores, Map<Long, String> planNames, Media media) {
        List<Entry<LandingStoreCard>> entries = stores.stream().map(store -> {
            LandingStoreCard card = storeCard(store, media);
            String id = card.storeId().toString();
            return new Entry<>(id, card, place(id, card.coverImageUrl(), card.latitude(), card.longitude()),
                    card.city(), card.rayon(), Stream.ofNullable(card.category()).toList(),
                    card.packageDiscounts().stream()
                            .map(discount -> planNames.get(discount.packageId()))
                            .filter(Objects::nonNull)
                            .map(LandingMembershipSupport::membershipFromName)
                            .toList(),
                    searchText(card.name(), card.addressText(), card.city(), card.rayon()));
        }).toList();
        return listing(entries, entries.stream()
                .filter(entry -> entry.city() != null && entry.rayon() != null)
                .collect(Collectors.groupingBy(Entry::city, Collectors.mapping(Entry::rayon,
                        Collectors.collectingAndThen(Collectors.toSet(), LandingCatalogLoader::byAlphabet)))));
    }

    private static LandingPlace place(String id, String coverImageUrl, Double latitude, Double longitude) {
        // 0,0 is a form saved without a position, not a gym in the ocean.
        return latitude == null || longitude == null || latitude == 0 && longitude == 0 ? null : new LandingPlace(id, coverImageUrl, latitude, longitude);
    }

    /** The pins of the website with what the cards of the apps show; pictures as the lists of the apps send them. Names and addresses of gyms have one language. */
    private List<MapPlaceResponse> mapPlaces(List<Gym> gyms, Localized localized, List<Store> stores,
                                             Listing<LandingStoreCard> storeList) {
        Map<Long, HomeGymInfo> homeGyms = homeGymRuleService.homeGymInfoByGym(gyms);
        Map<String, Gym> gymsById = gyms.stream().collect(Collectors.toMap(gym -> gym.getId().toString(), Function.identity()));
        Map<String, Store> storesById = stores.stream().collect(Collectors.toMap(store -> store.getId().toString(), Function.identity()));
        return Stream.concat(
                localized.gyms().entries().stream().filter(entry -> entry.place() != null).map(entry -> {
                    Gym gym = gymsById.get(entry.id());
                    return mapPlace(entry, gym, homeGyms.get(gym.getId()));
                }),
                storeList.entries().stream().filter(entry -> entry.place() != null)
                        .map(entry -> mapPlace(entry, storesById.get(entry.id()))))
                .toList();
    }

    static MapPlaceResponse mapPlace(Entry<LandingGymCard> entry, Gym gym, HomeGymInfo homeGym) {
        LandingGymCard card = entry.card();
        return new MapPlaceResponse(Kind.GYM, gym.getId(), card.name(), gym.getCoverImageUrl(),
                PublicLandingMedia.extractFileId(card.photoUrl()), card.location(),
                entry.place().latitude(), entry.place().longitude(), gym.getRating(),
                gym.getCreatedDate() != null && gym.getCreatedDate().isAfter(LocalDateTime.now().minusMonths(1)),
                Tier.valueOf(card.minEntryMembership().toUpperCase(Locale.ROOT)),
                homeGym == null ? null : homeGym.minTier(), null, null, false,
                GymMapper.toWorkHoursText(gym.getGeneralWorkHours(), LandingLanguage.AZ.name()),
                GymMapper.genderWorkHours(gym, LandingLanguage.AZ.name()));
    }

    static MapPlaceResponse mapPlace(Entry<LandingStoreCard> entry, Store store) {
        LandingStoreCard card = entry.card();
        return new MapPlaceResponse(Kind.STORE, card.storeId(), card.name(), store.getCoverImageUrl(), null,
                card.addressText(), entry.place().latitude(), entry.place().longitude(), null, card.isNew(), null, null,
                card.packageDiscounts().stream().map(LandingStoreCard.PackageDiscount::percent)
                        .max(Comparator.naturalOrder()).orElse(null), card.socialUrl(), false, null, null);
    }

    private static String searchText(String... parts) {
        return Stream.of(parts).filter(Objects::nonNull).map(LandingText::fold).collect(Collectors.joining("\n"));
    }

    private LandingGymDetail detail(Gym gym, List<String> photos, List<String> tiers,
                                    Map<String, List<SupportedService>> servicesByTier,
                                    LandingLanguage language, Translations translations, Media media) {
        Address address = gym.getAddress() == null ? new Address() : gym.getAddress();
        String cover = media.url(gym.getCoverImageUrl());
        List<String> pictures = photos.stream().map(media::url).filter(Objects::nonNull).distinct().toList();
        List<String> gallery = Stream.concat(Stream.ofNullable(cover), pictures.stream())
                .distinct().limit(MAX_GALLERY_IMAGES).toList();
        List<String> realPhotos = pictures.stream().filter(url -> !url.equals(cover)).limit(MAX_CARD_PHOTOS).toList();

        String description = firstNonBlank(
                translations.get("GYM", gym.getId(), "description", language), gym.getDescription());
        if (description == null || description.isBlank()) {
            description = gym.getDescriptions().stream().map(GymDescription::getDescription)
                    .filter(text -> text != null && !text.isBlank()).findFirst().orElse(null);
        }
        String[] textAndNote = LandingText.splitNote(clean(description, MAX_DESCRIPTION_CHARS));
        String note = null;
        List<String> amenities = new ArrayList<>();
        for (String amenity : amenities(gym, language, translations)) {
            String amenityNote = LandingText.noteOf(amenity);
            if (amenityNote == null) {
                amenities.add(amenity);
            } else if (note == null) {
                note = amenityNote;
            }
        }

        LandingGymCard card = new LandingGymCard(
                gym.getId().toString(),
                clean(gym.getName(), 120),
                cover,
                realPhotos.isEmpty() ? null : realPhotos.getFirst(),
                realPhotos,
                clean(textAndNote[0], MAX_SUMMARY_CHARS),
                clean(AzerbaijanLocations.repairMojibake(address.getAddressText()), 200),
                clean(AzerbaijanLocations.canonical(address.getCity()), 80),
                clean(AzerbaijanLocations.canonicalRayon(address.getRayon()), 80),
                within(address.getLatitude(), 90),
                within(address.getLongitude(), 180),
                categories(gym, language, translations, media),
                tiers.getFirst(),
                // Higher plans get in too; the raw list stays for the stats (gyms that sell Platinum).
                LandingMembershipSupport.tiersFrom(tiers.getFirst()));
        return new LandingGymDetail(card, gallery, workHours(gym, language), workHoursByGender(gym, language), textAndNote[0],
                List.copyOf(amenities), clean(firstNonBlank(note, textAndNote[1]), 500),
                planServices(card.accessMemberships(), servicesByTier).stream()
                        .map(plan -> new LandingPlanServices(plan.getKey(), plan.getValue().stream()
                                .map(service -> serviceOf(service, language, translations, media))
                                .filter(service -> service.name() != null)
                                .distinct()
                                .toList()))
                        .toList());
    }

    /** The services the gym lists per plan tier (only plans it still offers), each tier's own rows merged. */
    private static Map<String, List<SupportedService>> servicesByTier(Gym gym, Set<Long> offered,
                                                                     Map<Long, String> planNames) {
        Map<String, Set<SupportedService>> byTier = new HashMap<>();
        gym.getSubscriptions().stream()
                .filter(row -> row.getPackageId() != null && (offered == null || offered.contains(row.getPackageId()))
                        && planNames.containsKey(row.getPackageId()))
                .forEach(row -> byTier.computeIfAbsent(
                                LandingMembershipSupport.membershipFromName(planNames.get(row.getPackageId())),
                                tier -> new HashSet<>())
                        .addAll(row.getSupportedServices()));
        Map<String, List<SupportedService>> sorted = new HashMap<>();
        byTier.forEach((tier, services) -> sorted.put(tier,
                services.stream().sorted(Comparator.comparing(SupportedService::getId)).toList()));
        return sorted;
    }

    /**
     * One entry per tier the gym admits, lowest first. A tier without services of its own gets those of the nearest
     * lower tier (higher plans enter too, with at least the same). Empty when the gym lists no services per plan.
     */
    static <S> List<Map.Entry<String, List<S>>> planServices(List<String> admitted, Map<String, List<S>> byTier) {
        if (byTier == null || byTier.values().stream().allMatch(List::isEmpty)) {
            return List.of();
        }
        List<Map.Entry<String, List<S>>> out = new ArrayList<>();
        List<S> previous = List.of();
        for (String tier : admitted) {
            List<S> own = byTier.getOrDefault(tier, List.of());
            previous = own.isEmpty() ? previous : own;
            out.add(Map.entry(tier, previous));
        }
        return out;
    }

    private static LandingCategory serviceOf(SupportedService service, LandingLanguage language,
                                             Translations translations, Media media) {
        return new LandingCategory(clean(firstNonBlank(
                translations.get("SUPPORTEDSERVICE", service.getId(), "name", language), service.getName()), 120),
                media.url(service.getIconUrl()));
    }

    private static List<LandingCategory> categories(Gym gym, LandingLanguage language, Translations translations,
                                                    Media media) {
        Map<String, LandingCategory> byName = new LinkedHashMap<>();
        Stream.of(gym.getMainCategories(), gym.getSubCategories())
                .flatMap(group -> group.stream().sorted(Comparator.comparing(Category::getId)))
                .forEach(category -> {
                    String name = categoryName(category, language, translations);
                    if (name != null && byName.size() < MAX_CATEGORIES && !byName.containsKey(name)) {
                        byName.put(name, new LandingCategory(name, media.url(category.getIconUrl())));
                    }
                });
        return List.copyOf(byName.values());
    }

    private static Collection<String> amenities(Gym gym, LandingLanguage language, Translations translations) {
        Set<String> names = new LinkedHashSet<>();
        gym.getSubscriptions().stream()
                .sorted(Comparator.comparing(GymSubscription::getId))
                .flatMap(subscription -> subscription.getSupportedServices().stream()
                        .sorted(Comparator.comparing(SupportedService::getId)))
                .forEach(service -> names.add(clean(firstNonBlank(
                        translations.get("SUPPORTEDSERVICE", service.getId(), "name", language),
                        service.getName()), 120)));
        gym.getRooms().stream().sorted(Comparator.comparing(Room::getId)).forEach(room -> {
            names.add(clean(room.getName(), 120));
            if (room.getCategory() != null) {
                names.add(categoryName(room.getCategory(), language, translations));
            }
        });
        names.remove(null);
        return names.stream().limit(MAX_AMENITIES).toList();
    }

    private static String categoryName(Category category, LandingLanguage language, Translations translations) {
        return clean(firstNonBlank(
                translations.get("CATEGORY", category.getId(), "name", language), category.getName()), 80);
    }

    private static List<String> workHours(Gym gym, LandingLanguage language) {
        List<String> general = GymMapper.toWorkHoursLines(gym.getGeneralWorkHours(), language.name());
        if (!general.isEmpty()) {
            return earliestFirst(general);
        }
        return earliestFirst(Stream.of(gym.getWorkHoursWoman(), gym.getWorkHoursMan())
                .flatMap(hours -> GymMapper.toWorkHoursLines(hours, language.name()).stream())
                .distinct()
                .toList());
    }

    static LandingWorkHours workHoursByGender(Gym gym, LandingLanguage language) {
        return new LandingWorkHours(
                earliestFirst(GymMapper.toWorkHoursLines(gym.getGeneralWorkHours(), language.name())),
                earliestFirst(GymMapper.toWorkHoursLines(gym.getWorkHoursWoman(), language.name())),
                earliestFirst(GymMapper.toWorkHoursLines(gym.getWorkHoursMan(), language.name())));
    }

    /** Keeps the order of the days, but a day with several slots ("Monday: 10:00 - 11:00") starts with the earliest. */
    static List<String> earliestFirst(List<String> lines) {
        Map<String, List<String>> byDay = lines.stream().collect(Collectors.groupingBy(
                line -> line.split(":", 2)[0], LinkedHashMap::new, Collectors.toList()));
        return byDay.values().stream().flatMap(day -> day.stream().sorted()).toList();
    }

    private static <T> Listing<T> listing(List<Entry<T>> entries, Map<String, List<String>> rayonsByCity) {
        Map<String, Integer> categoryCounts = new HashMap<>();
        entries.forEach(entry -> entry.categories().forEach(name -> categoryCounts.merge(name, 1, Integer::sum)));
        List<String> categories = categoryCounts.entrySet().stream()
                .sorted(Comparator
                        .comparing((Map.Entry<String, Integer> entry) -> OTHER_CATEGORY.contains(fold(entry.getKey())))
                        .thenComparing(Map.Entry::getValue, Comparator.reverseOrder())
                        .thenComparing(Map.Entry::getKey, String.CASE_INSENSITIVE_ORDER))
                .map(Map.Entry::getKey)
                .toList();
        List<String> cities = byAlphabet(entries.stream().map(Entry::city).filter(Objects::nonNull)
                .collect(Collectors.toSet()));
        return new Listing<>(List.copyOf(entries), new LandingFilters(cities, rayonsByCity, categories, TIERS));
    }

    private static List<String> byAlphabet(Collection<String> names) {
        return names.stream().sorted(Collator.getInstance(Locale.forLanguageTag("az-AZ"))).toList();
    }

    /** Lowest first, so the first one is what a visitor needs to enter. */
    private static List<String> tiers(Gym gym, Set<Long> offered, Map<Long, String> planNames) {
        // The membership policy wins over old plan rows that were left on the gym.
        return LandingMembershipSupport.accessMembershipsSorted(gym.getSubscriptions().stream()
                .map(GymSubscription::getPackageId)
                .filter(id -> id != null && (offered == null || offered.contains(id)))
                .map(planNames::get)
                .filter(Objects::nonNull)
                .toList());
    }

    /** Photos of the gym itself, then of its rooms. Logos are left out. */
    private Map<Long, List<String>> photosByGym() {
        Map<Long, List<String>> photos = new HashMap<>();
        for (GymImage image : entityManager.createQuery("""
                select i from GymImage i
                where i.gym.status = az.fitnest.catalog.model.enums.GymStatus.ACTIVE
                order by i.id""", GymImage.class).getResultList()) {
            if (Stream.of(image.getType(), image.getImageName(), image.getTitle())
                    .noneMatch(value -> value != null && "logo".equalsIgnoreCase(value.trim()))) {
                photos.computeIfAbsent(image.getGym().getId(), id -> new ArrayList<>()).add(image.getUrl());
            }
        }
        for (RoomImage image : entityManager.createQuery("""
                select i from RoomImage i join fetch i.room r
                where r.gym.status = az.fitnest.catalog.model.enums.GymStatus.ACTIVE
                order by r.id, i.id""", RoomImage.class).getResultList()) {
            photos.computeIfAbsent(image.getRoom().getGym().getId(), id -> new ArrayList<>())
                    .add(image.getPictureUrl());
        }
        return photos;
    }

    private static LandingStoreCard storeCard(Store store, Media media) {
        Address address = store.getAddress() == null ? new Address() : store.getAddress();
        List<StoreDiscount> discounts = store.getDiscounts().stream()
                .filter(discount -> discount.getPercent() != null).toList();
        String socialUrl = store.getSocialLink() == null ? null : clean(store.getSocialLink().getUrl(), 300);
        return new LandingStoreCard(
                store.getId(),
                clean(store.getName(), 120),
                media.url(store.getCoverImageUrl()),
                clean(AzerbaijanLocations.canonical(address.getCity()), 80),
                clean(AzerbaijanLocations.canonicalRayon(address.getRayon()), 80),
                clean(AzerbaijanLocations.repairMojibake(address.getAddressText()), 200),
                within(address.getLatitude(), 90),
                within(address.getLongitude(), 180),
                clean(store.getCategory(), 80),
                discounts.stream().map(StoreDiscount::getPercent).distinct().sorted()
                        .map(percent -> percent + "%").toList(),
                discounts.stream().filter(discount -> discount.getPackageId() != null)
                        .sorted(Comparator.comparing(StoreDiscount::getPackageId))
                        .map(discount -> new LandingStoreCard.PackageDiscount(
                                discount.getPackageId(), discount.getPercent()))
                        .toList(),
                store.getCreatedDate() != null
                        && store.getCreatedDate().isAfter(LocalDateTime.now().minusDays(NEW_STORE_DAYS)),
                clean(store.getPhone(), 32),
                workHoursText(store.getWorkHours()),
                // Only web links: a "javascript:" link would run in the visitor's browser.
                socialUrl != null && socialUrl.matches("(?i)https?://\\S+") ? socialUrl : null);
    }

    private static String workHoursText(StoreWorkHours hours) {
        return hours == null || hours.getFromTime() == null || hours.getToTime() == null
                ? null
                : hours.getFromTime().format(STORE_TIME) + " - " + hours.getToTime().format(STORE_TIME);
    }

    private LandingStats stats(Map<Long, List<String>> tiers, int storeCount, List<SubscriptionPackageInfo> plans) {
        List<SubscriptionPackageInfo> active = plans.stream().filter(SubscriptionPackageInfo::getIsActive).toList();
        int monthlyVisits = active.stream()
                .filter(plan -> LandingMembershipSupport.BRONZE.equals(LandingMembershipSupport.membershipFromName(plan.getName())))
                .flatMap(plan -> plan.getOptionsList().stream())
                .filter(option -> option.getDurationMonths() == 1)
                .mapToInt(SubscriptionPackageOption::getEntryLimit)
                .findFirst().orElse(0);
        return new LandingStats(
                // The whole partner network on purpose, gyms that are switched off included.
                gymRepository.count(),
                storeCount,
                trainerRepository.count(),
                tiers.values().stream().filter(list -> list.contains("platinum")).count(),
                active.size(),
                monthlyVisits);
    }

    /** The directory serves the plans it knew when the order service does not answer, so gyms do not all turn bronze. */
    private List<SubscriptionPackageInfo> plans() {
        try {
            return packageDirectory.gymPlans();
        } catch (RuntimeException e) {
            log.warn("Order service did not answer and no plans were ever loaded", e);
            return List.of();
        }
    }

    private Translations translations() {
        Map<String, String> values = new HashMap<>();
        for (Translation row : entityManager.createQuery("""
                select t from Translation t
                where t.languageCode in ('EN', 'RU')
                  and ((t.entityType = 'GYM' and t.fieldName = 'description')
                    or (t.entityType in ('CATEGORY', 'SUPPORTEDSERVICE') and t.fieldName = 'name'))""",
                Translation.class).getResultList()) {
            values.put(Translations.key(row.getEntityType(), row.getEntityId(), row.getFieldName(),
                    row.getLanguageCode()), row.getFieldValue());
        }
        return new Translations(values);
    }

    private static Double within(Double degrees, int limit) {
        return degrees != null && Math.abs(degrees) <= limit ? degrees : null;
    }

    /** Azerbaijani has no rows here: it is the text on the gym itself. */
    private record Translations(Map<String, String> values) {

        String get(String type, Long id, String field, LandingLanguage language) {
            return values.get(key(type, id.toString(), field, language.name()));
        }

        static String key(String type, String id, String field, String language) {
            return type + '|' + id + '|' + field + '|' + language;
        }
    }

    /** Turns stored file addresses into public ones and remembers them: only these files may be opened without login. */
    private static final class Media {
        private final Set<String> ids = new HashSet<>();

        String url(String stored) {
            String id = PublicLandingMedia.extractFileId(stored);
            if (id == null) {
                return null;
            }
            ids.add(id);
            return MEDIA_PATH + id;
        }
    }
}
