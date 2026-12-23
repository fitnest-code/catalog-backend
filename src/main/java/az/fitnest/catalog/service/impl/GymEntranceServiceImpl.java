package az.fitnest.catalog.service.impl;

import az.fitnest.catalog.util.SqlValues;

import az.fitnest.catalog.client.OrderServiceGrpcClient;
import az.fitnest.catalog.client.UserServiceGrpcClient;
import az.fitnest.catalog.dto.PaginatedResponse;
import az.fitnest.catalog.util.SearchText;
import az.fitnest.catalog.dto.response.*;
import az.fitnest.catalog.exception.BadRequestException;
import az.fitnest.catalog.exception.ForbiddenException;
import az.fitnest.catalog.exception.ResourceNotFoundException;
import az.fitnest.catalog.exception.UnauthorizedException;
import az.fitnest.catalog.model.entity.*;
import az.fitnest.catalog.model.enums.ReservationStatus;
import az.fitnest.catalog.repository.*;
import az.fitnest.catalog.service.GymEntranceService;
import az.fitnest.catalog.service.GymQrCodeService;
import az.fitnest.catalog.service.visithistory.VisitAttemptEventPublisher;
import az.fitnest.catalog.util.GeoDistance;
import az.fitnest.catalog.util.PlatformUtil;
import az.fitnest.catalog.util.UserContext;
import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@lombok.extern.slf4j.Slf4j
@Service
@RequiredArgsConstructor
public class GymEntranceServiceImpl implements GymEntranceService {

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    private final GymRepository gymRepository;
    private final GymEntranceHistoryRepository gymEntranceHistoryRepository;
    private final az.fitnest.catalog.service.admin.AdminGymAccess adminGymAccess;
    private final az.fitnest.catalog.repository.CategoryRepository categoryRepository;
    private final ReservationRepository reservationRepository;
    private final OrderServiceGrpcClient orderServiceGrpcClient;
    private final UserServiceGrpcClient userServiceGrpcClient;
    private final GymQrCodeService gymQrCodeService;
    private static final int MONTHLY_PRICE_FROM_VISIT = 13;
    private final MessageSource messageSource;
    private final az.fitnest.catalog.service.TranslationService translationService;
    private final az.fitnest.catalog.service.homegym.HomeGymRuleService homeGymRuleService;
    private final VisitAttemptEventPublisher visitAttemptEventPublisher;
    private final az.fitnest.catalog.service.category.CategoryEntryPriceResolver categoryEntryPriceResolver;

    private String getUserLanguage(Long userId) {
        try {
            var requestAttributes = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
            if (requestAttributes instanceof org.springframework.web.context.request.ServletRequestAttributes) {
                jakarta.servlet.http.HttpServletRequest request = ((org.springframework.web.context.request.ServletRequestAttributes) requestAttributes).getRequest();
                String acceptLanguage = request.getHeader("Accept-Language");
                if (acceptLanguage != null && !acceptLanguage.trim().isEmpty()) {
                    String upper = acceptLanguage.trim().split("[,;-]")[0].toUpperCase();
                    if (upper.equals("EN") || upper.equals("RU") || upper.equals("AZ")) {
                        return upper;
                    }
                }
            }
        } catch (Exception ignored) {
        }

        if (userId != null) {
            try {
                az.fitnest.catalog.client.CachedUser user = userServiceGrpcClient.getUserById(userId);
                if (user != null && user.getLanguage() != null && !user.getLanguage().isBlank()) {
                    String lang = user.getLanguage().toUpperCase().trim();
                    if (lang.equals("EN") || lang.equals("RU") || lang.equals("AZ")) {
                        return lang;
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return az.fitnest.catalog.util.UserContext.getUserLanguage();
    }

    private String getLocalizedGymName(Gym gym, String userLanguage) {
        if (gym == null)
            return null;
        return gym.getName();
    }

    /** One batched lookup for a list of history rows; users that cannot be resolved are simply absent. */
    private Map<Long, az.fitnest.catalog.client.CachedUser> usersOf(List<GymEntranceHistory> rows) {
        try {
            return userServiceGrpcClient.getUsersByIds(
                    rows.stream().map(GymEntranceHistory::getUserId).filter(java.util.Objects::nonNull).distinct().toList());
        } catch (Exception e) {
            return Map.of();
        }
    }

    private Double calculateDistanceMeters(Double lat1, Double lng1, Double lat2, Double lng2) {
        return GeoDistance.distanceMeters(lat1, lng1, lat2, lng2);
    }

    private boolean isTimeWithinSlots(java.util.Collection<GymWorkHour> slots, java.time.DayOfWeek today, java.time.LocalTime currentTime) {
        if (slots == null || slots.isEmpty()) {
            return false;
        }

        az.fitnest.catalog.model.enums.GymWorkHourPeriod periodToday = az.fitnest.catalog.model.enums.GymWorkHourPeriod.valueOf(today.name());
        az.fitnest.catalog.model.enums.GymWorkHourPeriod periodYesterday = az.fitnest.catalog.model.enums.GymWorkHourPeriod.valueOf(today.minus(1).name());

        // Check if there is a slot starting today that covers current time
        boolean matchesToday = slots.stream()
                .filter(h -> h.getPeriod() == periodToday)
                .anyMatch(h -> {
                    java.time.LocalTime from = h.getFromTime();
                    java.time.LocalTime to = h.getToTime();
                    if (from == null && to == null) return true;
                    if (from == null) return !currentTime.isAfter(to);
                    if (to == null) return !currentTime.isBefore(from);
                    if (!from.isAfter(to)) {
                        return !currentTime.isBefore(from) && !currentTime.isAfter(to);
                    } else {
                        return !currentTime.isBefore(from);
                    }
                });

        if (matchesToday) {
            return true;
        }

        // Check if there is a slot starting yesterday that crossed midnight into today and covers current time
        boolean matchesYesterday = slots.stream()
                .filter(h -> h.getPeriod() == periodYesterday)
                .anyMatch(h -> {
                    java.time.LocalTime from = h.getFromTime();
                    java.time.LocalTime to = h.getToTime();
                    if (from != null && to != null && from.isAfter(to)) {
                        return !currentTime.isAfter(to);
                    }
                    return false;
                });

        return matchesYesterday;
    }

    /** Public/static so the v5 service resolves the gym from a QR exactly like the classic scan does. */
    public static Long extractGymIdFromQr(String qrCodeValue) {
        if (qrCodeValue == null || qrCodeValue.isBlank())
            return null;
        try {
            return Long.parseLong(qrCodeValue.trim());
        } catch (NumberFormatException e) {
            try {
                java.util.regex.Pattern pattern = java.util.regex.Pattern.compile("/gym/(\\d+)");
                java.util.regex.Matcher matcher = pattern.matcher(qrCodeValue);
                if (matcher.find()) {
                    return Long.parseLong(matcher.group(1));
                }
                return null;
            } catch (Exception ex) {
                return null;
            }
        }
    }

    @Override
    @Transactional
    public String getGymQrUrl(Long gymId) {
        Gym gym = gymRepository.findById(gymId).orElseThrow(() ->
                new ResourceNotFoundException("GYM_NOT_FOUND", "error.gym_not_found"));

        String qrCodeUrl = gym.getQrCodeUrl();
        // The QR only encodes the gym id, so a stored file for this id never goes stale: no storage round trip per call.
        boolean needsRegenerate = qrCodeUrl == null || qrCodeUrl.trim().isEmpty() || qrCodeUrl.contains("PENDING")
                || qrCodeUrl.contains("/qr") || !gymId.toString().equals(gym.getQrCodeValue());
        if (needsRegenerate) {
            qrCodeUrl = gymQrCodeService.generateAndSaveQrCodeSync(gymId);
        }
        return qrCodeUrl;
    }

    @Override
    @Transactional
    public GymEntranceScanResponse scanGymQrEntrance(Object principal, String qrCodeValue, Double lat, Double lng,
                                                     String userAgent, String confirmation,
                                                     String confirmationToken, String qrScanId) {
        // categoryId == null keeps the classic v1/v4 behaviour byte-for-byte.
        return doScan(principal, qrCodeValue, lat, lng, userAgent, confirmation, confirmationToken, qrScanId, null)
                .response();
    }

    @Override
    @Transactional
    public CategoryScanOutcome scanGymQrEntrance(Object principal, String qrCodeValue, Double lat, Double lng,
                                                 String userAgent, String confirmation,
                                                 String confirmationToken, String qrScanId, Long categoryId) {
        return doScan(principal, qrCodeValue, lat, lng, userAgent, confirmation, confirmationToken, qrScanId,
                categoryId);
    }

    private CategoryScanOutcome doScan(Object principal, String qrCodeValue, Double lat, Double lng,
                                       String userAgent, String confirmation,
                                       String confirmationToken, String qrScanId, Long categoryId) {
        String platform = PlatformUtil.detectPlatform(userAgent);
        Long userId = UserContext.extractUserId(principal);
        if (userId == null) {
            throw new IllegalArgumentException("error.unauthorized");
        }
        Long gymId = extractGymIdFromQr(qrCodeValue);
        if (gymId == null) {
            throw new IllegalArgumentException("error.invalid_qr_code");
        }
        Gym gym = gymRepository.findById(gymId)
                .orElseThrow(() -> new ResourceNotFoundException("GYM_NOT_FOUND", "error.gym_not_found"));
        LocalDateTime scanMoment = LocalDateTime.now(ZoneId.of("Asia/Baku"));
        Address gymAddressRef = gym.getAddress();
        Double scanDistanceMeters = calculateDistanceMeters(lat, lng,
                gymAddressRef == null ? null : gymAddressRef.getLatitude(),
                gymAddressRef == null ? null : gymAddressRef.getLongitude());

        boolean allowed = true;
        String reason = null;
        String status = "ELIGIBLE";
        String decision = null;
        String messageKey = null;
        String entryType = null;
        Long visitId = null;
        Long homeGymId = null;
        Long standardVisitsUsed = null;
        Integer standardVisitsLimit = null;
        Long homeVisitsThisPeriod = null;
        String nextHomeEntryAt = null;
        String unlocksAt = null;
        String renewsAt = null;
        String confirmationType = null;
        String returnedConfirmationToken = null;
        String confirmationExpiresAt = null;
        Long targetGymId = null;
        String targetGymName = null;
        String homeGymName = null;
        String availableHours = null;
        String packageName = null;
        long subscriptionId = 0;
        int totalLimit = 0;
        GymEntranceHistory firstEntry = null;

        Double amount = 0.0;
        // Subcategory price override for the order check-in; stays null for classic / main-category scans
        // so HomeGymRuleService prices keep applying unchanged.
        Double categorySinglePrice = null;
        Double categoryMonthlyPrice = null;
        Long packageId = null;
        boolean isTestUser = UserContext.isTestUser();
        az.fitnest.catalog.service.homegym.HomeGymRuleService.CheckInResolution resolution = null;

        if (isTestUser) {
            decision = "ENTERED_STANDARD";
        } else {
            try {
                az.fitnest.order.grpc.ActiveSubscriptionResponse subResp =
                        orderServiceGrpcClient.getActiveSubscription(userId);
                String subStatus = subResp.getSubscriptionStatus();
                if (az.fitnest.catalog.util.SubscriptionStatusRule.isFrozen(subStatus)) {
                    allowed = false;
                    reason = "SUBSCRIPTION_FROZEN";
                    decision = "SUBSCRIPTION_FROZEN";
                    messageKey = "error.subscription_frozen";
                    rejectAttempt(userId, gym, packageName, qrScanId,
                            VisitAttemptEventPublisher.SUBSCRIPTION_FROZEN, scanMoment);
                } else if (!az.fitnest.catalog.util.SubscriptionStatusRule.canEnterGym(subStatus)) {
                    allowed = false;
                    reason = "NO_ACTIVE_SUBSCRIPTION";
                    rejectAttempt(userId, gym, packageName, qrScanId,
                            VisitAttemptEventPublisher.SUBSCRIPTION_EXPIRED, scanMoment);
                } else if (subResp.getPackageId() <= 0) {
                    allowed = false;
                    reason = "NO_ACTIVE_SUBSCRIPTION";
                    rejectAttempt(userId, gym, packageName, qrScanId,
                            VisitAttemptEventPublisher.SUBSCRIPTION_EXPIRED, scanMoment);
                } else {
                    long userPackageId = subResp.getPackageId();
                    subscriptionId = subResp.getSubscriptionId();
                    totalLimit = subResp.getTotalLimit();
                    packageId = userPackageId;
                    var packageContext = homeGymRuleService.packageContext(userPackageId);
                    packageName = packageContext.name();
                    if (!homeGymRuleService.supportsPackage(gym, packageContext)) {
                        allowed = false;
                        reason = "GYM_NOT_SUPPORTED";
                        rejectAttempt(userId, gym, packageName, qrScanId,
                                VisitAttemptEventPublisher.GYM_NOT_IN_PACKAGE, scanMoment);
                    } else {
                        java.time.LocalDateTime nowBaku =
                                java.time.LocalDateTime.now(ZoneId.of("Asia/Baku"));
                        resolution = homeGymRuleService.resolveForCheckIn(gym, packageContext, nowBaku);
                        availableHours = resolution.availableHours();
                        if (!resolution.allowed()) {
                            allowed = false;
                            reason = resolution.reason();
                            decision = "TIER_NOT_ALLOWED_AT_THIS_TIME";
                            rejectAttempt(userId, gym, packageName, qrScanId,
                                    VisitAttemptEventPublisher.TIER_NOT_ALLOWED_AT_THIS_TIME, scanMoment);
                        } else {
                            amount = resolution.singlePrice() != null ? resolution.singlePrice() : 0.0;
                            if (categoryId != null) {
                                var catPrices = categoryEntryPriceResolver.resolve(gym, userPackageId, categoryId);
                                // Only subcategories have their own price table; main category keeps the
                                // gym_package_price value HomeGymRuleService already resolved above.
                                if (catPrices.fromSubcategoryTable()) {
                                    categorySinglePrice = catPrices.singlePrice();
                                    categoryMonthlyPrice = catPrices.monthlyPrice();
                                    amount = categorySinglePrice != null ? categorySinglePrice : 0.0;
                                }
                            }
                        }
                    }
                }
            } catch (org.springframework.web.server.ResponseStatusException e) {
                // CATEGORY_* validation errors from CategoryEntryPriceResolver must reach the client as
                // 4xx instead of being masked as NO_ACTIVE_SUBSCRIPTION by the catch-all below.
                throw e;
            } catch (Exception e) {
                allowed = false;
                reason = "NO_ACTIVE_SUBSCRIPTION";
            }
        }

        if (allowed && !isTestUser) {
            java.time.LocalDateTime nowBaku = java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Baku"));
            java.time.LocalDateTime twoHoursAgo = nowBaku.minusHours(2);
            boolean alreadyScanned = gymEntranceHistoryRepository.existsByUserIdAndGymIdAndStatusInAndScanDateBetween(
                    userId, gymId, java.util.List.of("ELIGIBLE", "Uğurlu"), twoHoursAgo, nowBaku);
            if (alreadyScanned) {
                allowed = false;
                reason = "ALREADY_SCANNED_TODAY";
                // The app shows a success screen for this, so repeat what the first entry showed.
                firstEntry = gymEntranceHistoryRepository
                        .findFirstByUserIdAndGymIdAndStatusInAndScanDateBetweenOrderByScanDateDesc(
                                userId, gymId, java.util.List.of("ELIGIBLE", "Uğurlu"), twoHoursAgo, nowBaku)
                        .orElse(null);
                try {
                    var context = orderServiceGrpcClient.getHomeGymContext(userId, subscriptionId);
                    if (context.getFound()) {
                        homeGymId = context.getHomeGymId() > 0 ? context.getHomeGymId() : null;
                        entryType = gymId.equals(homeGymId) ? "HOME_UNLIMITED" : "STANDARD";
                        homeVisitsThisPeriod = context.getHomeVisitsThisPeriod();
                        standardVisitsUsed = context.getStandardVisitsThisPeriod();
                        // shortcut: mirrors order's HomeGymLimits.oneMonthOf (12); send it over gRPC if it becomes configurable.
                        standardVisitsLimit = totalLimit < 24 ? totalLimit : 12;
                    }
                } catch (Exception e) {
                    log.warn("Counters unavailable for repeated scan, userId={}: {}", userId, e.getMessage());
                }
            }
        }

        if (allowed && !isTestUser) {
            if (!GeoDistance.isValidCoordinate(lat, lng)) {
                allowed = false;
                reason = "LOCATION_REQUIRED";
                rejectAttempt(userId, gym, packageName, qrScanId,
                        VisitAttemptEventPublisher.LOCATION_REQUIRED, scanMoment);
            } else {
                Address address = gym.getAddress();
                boolean gymHasCoords = address != null
                        && GeoDistance.isValidCoordinate(address.getLatitude(), address.getLongitude());
                if (gymHasCoords) {
                    if (scanDistanceMeters == null || scanDistanceMeters > GeoDistance.MAX_ENTRANCE_DISTANCE_METERS) {
                        allowed = false;
                        reason = "TOO_FAR_FROM_GYM";
                        rejectAttempt(userId, gym, packageName, qrScanId,
                                VisitAttemptEventPublisher.TOO_FAR_FROM_GYM, scanMoment);
                    }
                }
            }
        }

        if (allowed && !isTestUser) {
            try {
                // Check if there is an active reservation at this gym today
                List<Reservation> activeReservations = reservationRepository.findActiveReservationsForCheckIn(
                        userId, gymId, java.time.LocalDate.now(), java.time.LocalTime.now(),
                        List.of(ReservationStatus.APPROVED, ReservationStatus.PENDING)
                );

                boolean consumeFrozen = false;
                Reservation targetReservation = null;
                if (!activeReservations.isEmpty()) {
                    consumeFrozen = true;
                    targetReservation = activeReservations.get(0);
                }

                az.fitnest.order.grpc.CheckInResponse orderResponse =
                        orderServiceGrpcClient.checkIn(userId, gymId, consumeFrozen, confirmation,
                                confirmationToken,
                                resolution != null ? resolution.ruleId() : null,
                                resolution != null ? resolution.pricePackageName() : null,
                                categorySinglePrice != null ? categorySinglePrice
                                        : (resolution != null ? resolution.singlePrice() : null),
                                categoryMonthlyPrice != null ? categoryMonthlyPrice
                                        : (resolution != null ? resolution.unlimitedPrice() : null),
                                gym.getName(),
                                resolution != null ? resolution.availableHours() : null,
                                qrScanId,
                                categoryId,
                                // Only subcategories carry their own price.
                                categorySinglePrice != null);

                decision = orderResponse.getDecision() != null && !orderResponse.getDecision().isBlank()
                        ? orderResponse.getDecision() : null;
                messageKey = emptyToNull(orderResponse.getMessageKey());
                entryType = emptyToNull(orderResponse.getEntryType());
                visitId = orderResponse.getVisitId() > 0 ? orderResponse.getVisitId() : null;
                homeGymId = orderResponse.getHomeGymId() > 0 ? orderResponse.getHomeGymId() : null;
                standardVisitsUsed = orderResponse.getStandardVisitsUsed();
                standardVisitsLimit = orderResponse.getStandardVisitsLimit();
                homeVisitsThisPeriod = orderResponse.getHomeVisitsThisPeriod();
                nextHomeEntryAt = emptyToNull(orderResponse.getNextHomeEntryAt());
                unlocksAt = emptyToNull(orderResponse.getUnlocksAt());
                renewsAt = emptyToNull(orderResponse.getRenewsAt());
                confirmationType = emptyToNull(orderResponse.getConfirmationType());
                returnedConfirmationToken = emptyToNull(orderResponse.getConfirmationToken());
                confirmationExpiresAt = emptyToNull(orderResponse.getConfirmationExpiresAt());
                targetGymId = orderResponse.getTargetGymId() > 0 ? orderResponse.getTargetGymId() : null;
                homeGymName = emptyToNull(orderResponse.getHomeGymName());
                if (orderResponse.getAvailableHours() != null
                        && !orderResponse.getAvailableHours().isBlank()) {
                    availableHours = orderResponse.getAvailableHours();
                }
                if (orderResponse.getGymName() != null && !orderResponse.getGymName().isBlank()) {
                    targetGymName = orderResponse.getGymName();
                }

                // The app offers this gym as the home gym, so it needs the scanned gym's id.
                if ("ENTERED_OFFER_HOME_GYM".equals(decision)) {
                    targetGymId = gymId;
                }

                boolean entered = decision != null && decision.startsWith("ENTERED_");
                if (decision == null) {
                    allowed = false;
                    reason = "CHECKIN_FAILED";
                    decision = "CHECKIN_FAILED";
                } else if (!entered) {
                    allowed = false;
                    reason = decision;
                } else {
                    allowed = true;
                }

                if (entered && targetReservation != null) {
                    targetReservation.setAttended(true);
                    if (targetReservation.getStatus() == ReservationStatus.PENDING) {
                        targetReservation.setStatus(ReservationStatus.APPROVED);
                        targetReservation.setApprovedAt(LocalDateTime.now());
                    }
                    reservationRepository.save(targetReservation);
                }
            } catch (Exception e) {
                allowed = false;
                status = "UNSUCCESSFUL";
                reason = "CHECKIN_FAILED";
                decision = "CHECKIN_FAILED";
            }
        }

        if (!allowed) {
            status = "UNSUCCESSFUL";
        }

        GymEntranceHistory history = GymEntranceHistory.builder()
                .userId(userId)
                .gymId(gymId)
                .scanDate(scanMoment)
                .status(status)
                .reason(reason)
                .platform(platform)
                .amount(amount)
                .paymentType(allowed && !isTestUser ? "HOME_UNLIMITED".equals(entryType) ? "HOME" : "SINGLE" : null)
                .packageId(packageId)
                .categoryId(categoryId)
                .userLatitude(GeoDistance.isValidCoordinate(lat, lng) ? lat : null)
                .userLongitude(GeoDistance.isValidCoordinate(lat, lng) ? lng : null)
                .distanceMeters(scanDistanceMeters != null && Double.isFinite(scanDistanceMeters) ? scanDistanceMeters : null)
                .build();
        if ("HOME".equals(history.getPaymentType()) && homeVisitsThisPeriod != null) {
            applyMonthlyPrice(history, homeVisitsThisPeriod, categoryMonthlyPrice != null ? categoryMonthlyPrice
                    : resolution != null ? resolution.unlimitedPrice() : null);
        }
        // Only a question to the user so far: declining it must leave no trace (SCRUM-237).
        if (!"HOME_GYM_CONFIRMATION_REQUIRED".equals(decision)) {
            gymEntranceHistoryRepository.save(history);
        }

        String userLanguage = getUserLanguage(userId);
        String localizedName = getLocalizedGymName(gym, userLanguage);
        Address addr = gym.getAddress();
        String gymAddress = addr != null ? addr.getAddressText() : null;

        LocalDateTime enteredAt = firstEntry != null ? firstEntry.getScanDate() : allowed ? scanMoment : null;
        GymEntranceScanResponse scanResponse = GymEntranceScanResponse.builder()
                .gymName(localizedName)
                .gymAddress(enteredAt != null ? gymAddress : null)
                .enterDate(enteredAt != null ? enteredAt.toLocalDate().toString() : null)
                .enterHour(enteredAt != null
                        ? enteredAt.toLocalTime().withSecond(0).withNano(0).toString()
                        : null)
                .isAllowed(allowed)
                .status(status)
                .reason(reason)
                .decision(decision)
                .messageKey(messageKey)
                .entryType(entryType)
                .visitId(visitId)
                .homeGymId(homeGymId)
                .standardVisitsUsed(standardVisitsUsed)
                .standardVisitsLimit(standardVisitsLimit)
                .homeVisitsThisPeriod(homeVisitsThisPeriod)
                .nextHomeEntryAt(nextHomeEntryAt)
                .unlocksAt(unlocksAt)
                .renewsAt(renewsAt)
                .confirmationType(confirmationType)
                .confirmationToken(returnedConfirmationToken)
                .confirmationExpiresAt(confirmationExpiresAt)
                .targetGymId(targetGymId)
                .targetGymName(targetGymName)
                .homeGymName(homeGymName)
                .availableHours(availableHours)
                .packageName(packageName)
                .build();
        // A repeated scan shows the first entry, so also its zone and not the one picked now.
        return new CategoryScanOutcome(scanResponse, amount, firstEntry != null ? firstEntry.getCategoryId() : categoryId);
    }

    private String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    /**
     * Publishes a rejection that order never sees (catalog short-circuits before the
     * gRPC check-in). The event is emitted after the scan transaction commits.
     */
    private void rejectAttempt(Long userId, Gym gym, String packageName, String qrScanId,
                               String rejectCode, LocalDateTime scannedAt) {
        visitAttemptEventPublisher.rejected(userId, gym.getId(), gym.getName(), packageName,
                qrScanId, rejectCode, scannedAt);
    }


    @Override
    @Transactional(readOnly = true)
    public List<GymEntranceHistoryAdminResponse> getGymEntranceHistory(Long gymId) {
        if (!gymRepository.existsById(gymId)) {
            throw new ResourceNotFoundException("GYM_NOT_FOUND", "error.gym_not_found");
        }
        List<GymEntranceHistory> historyList = gymEntranceHistoryRepository.findByGymIdOrderByScanDateDesc(gymId);
        Map<Long, az.fitnest.catalog.client.CachedUser> users = usersOf(historyList);
        return historyList.stream().map(h -> {
            String firstName = "";
            String lastName = "";
            String phone = "";
            String profilePhotoUrl = "";
            az.fitnest.catalog.client.CachedUser user = users.get(h.getUserId());
            if (user != null) {
                firstName = user.getFirstName();
                lastName = user.getLastName();
                phone = user.getMobile();
                profilePhotoUrl = user.getProfileImageUrl();
            } else {
                firstName = "User";
                lastName = String.valueOf(h.getUserId());
            }
            String formattedDate = h.getScanDate()
                    .format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"));
            String displayStatus = "Uğursuz";
            if ("ELIGIBLE".equalsIgnoreCase(h.getStatus()) || "Uğurlu".equalsIgnoreCase(h.getStatus())) {
                displayStatus = "Uğurlu";
            }
            String userLang = getUserLanguage(h.getUserId());
            String translatedStatus = translationService.getTranslatedValue("ENTRANCE_STATUS", displayStatus, "name", userLang);
            if (translatedStatus != null && !translatedStatus.isEmpty()) {
                displayStatus = translatedStatus;
            }
            return GymEntranceHistoryAdminResponse.builder()
                    .id(h.getId())
                    .userId(h.getUserId())
                    .firstName(firstName)
                    .lastName(lastName)
                    .phone(phone)
                    .scanDateTime(formattedDate)
                    .status(displayStatus)
                    .reason(h.getReason())
                    .amount(h.getAmount() != null ? h.getAmount() : 0.0)
                    .profilePhotoUrl(profilePhotoUrl)
                    .userLatitude(h.getUserLatitude())
                    .userLongitude(h.getUserLongitude())
                    .distanceMeters(h.getDistanceMeters())
                    .build();
        }).collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public GymEntranceEligibilityResponse checkGymEntranceEligibility(Object principal) {
        Long userId = UserContext.extractUserId(principal);
        if (userId == null) {
            throw new IllegalArgumentException("error.unauthorized");
        }
        if (UserContext.isTestUser()) {
            return GymEntranceEligibilityResponse.builder()
                    .allowed(true)
                    .status("ELIGIBLE")
                    .build();
        }
        az.fitnest.order.grpc.ActiveSubscriptionResponse subResp = null;
        try {
            subResp = orderServiceGrpcClient.getActiveSubscription(userId);
            String status = subResp.getSubscriptionStatus();
            if (az.fitnest.catalog.util.SubscriptionStatusRule.isFrozen(status)) {
                return GymEntranceEligibilityResponse.builder()
                        .allowed(false)
                        .status("INELIGIBLE")
                        .reason(localizeEligibilityReason("SUBSCRIPTION_FROZEN"))
                        .reasonCode("SUBSCRIPTION_FROZEN")
                        .build();
            }
            if (!az.fitnest.catalog.util.SubscriptionStatusRule.canEnterGym(status)) {
                return GymEntranceEligibilityResponse.builder()
                        .allowed(false)
                        .status("INELIGIBLE")
                        .reason(localizeEligibilityReason("NO_ACTIVE_SUBSCRIPTION"))
                        .reasonCode("NO_ACTIVE_SUBSCRIPTION")
                        .build();
            }
            int visitLimitRemaining = subResp.getRemainingLimit();
            // The home gym stays open past the general limit; the scan itself applies its gates.
            if (visitLimitRemaining <= 0 && !subResp.getHomeGymMode()) {
                return GymEntranceEligibilityResponse.builder()
                        .allowed(false)
                        .status("INELIGIBLE")
                        .reason(localizeEligibilityReason("VISIT_LIMIT_EXCEEDED"))
                        .reasonCode("VISIT_LIMIT_EXCEEDED")
                        .build();
            }
            return GymEntranceEligibilityResponse.builder()
                    .allowed(true)
                    .status("ELIGIBLE")
                    .build();
        } catch (Exception e) {
            return GymEntranceEligibilityResponse.builder()
                    .allowed(false)
                    .status("INELIGIBLE")
                    .reason(localizeEligibilityReason("NO_ACTIVE_SUBSCRIPTION"))
                    .reasonCode("NO_ACTIVE_SUBSCRIPTION")
                    .build();
        }
    }

    /**
     * Same rule as order-backend's HomeGymSettlementService: from the 13th primary-gym entry of a
     * subscription-month the gym gets one monthly price instead of the single prices. The entry that reaches
     * 13 carries it and the others become 0, so every sum of amounts matches what the gym is paid.
     */
    private void applyMonthlyPrice(GymEntranceHistory entry, long homeVisits, Double monthlyPrice) {
        if (homeVisits < MONTHLY_PRICE_FROM_VISIT || monthlyPrice == null || monthlyPrice <= 0) return;
        List<GymEntranceHistory> earlier = gymEntranceHistoryRepository
                .findByUserIdAndGymIdAndPaymentTypeInOrderByScanDateDesc(entry.getUserId(), entry.getGymId(),
                        List.of("HOME", "MONTHLY"), org.springframework.data.domain.Limit.of((int) homeVisits - 1));
        boolean alreadyCharged = earlier.stream().anyMatch(e -> "MONTHLY".equals(e.getPaymentType()));
        if (!alreadyCharged) {
            earlier.forEach(e -> {
                e.setAmount(0.0);
                e.setPaymentType("MONTHLY");
            });
            gymEntranceHistoryRepository.saveAll(earlier);
        }
        entry.setAmount(alreadyCharged ? 0.0 : monthlyPrice);
        entry.setPaymentType("MONTHLY");
    }

    private String localizeEligibilityReason(String reasonCode) {
        String messageKey = switch (reasonCode) {
            case "NO_ACTIVE_SUBSCRIPTION" -> "error.no_active_subscription";
            case "SUBSCRIPTION_FROZEN" -> "error.subscription_frozen";
            case "VISIT_LIMIT_EXCEEDED" -> "error.visit_limit_exceeded";
            default -> null;
        };
        if (messageKey == null) {
            return reasonCode;
        }
        try {
            return messageSource.getMessage(messageKey, null, reasonCode, LocaleContextHolder.getLocale());
        } catch (Exception e) {
            return reasonCode;
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<AdminQrScanHistoryResponse> getUserQrScanHistoryAdmin(Long userId, String query, String sort) {
        return queryQrHistory(userId, query, sort, null, null);
    }

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<AdminQrScanHistoryResponse> getUserQrScanHistoryAdminPage(Long userId, String query, String sort, int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.max(1, Math.min(size, 100));
        List<AdminQrScanHistoryResponse> items = queryQrHistory(userId, query, sort, (safePage - 1) * safeSize, safeSize);
        long total;
        if (safePage == 1 && items.size() < safeSize) {
            total = items.size(); // short first page: no count query needed
        } else {
            total = ((Number) qrHistoryQuery(QR_FROM, userId, query).getSingleResult()).longValue();
        }
        return PaginatedResponse.<AdminQrScanHistoryResponse>builder()
                .items(items).total(total).page(safePage).pageSize(safeSize).build();
    }

    private static final String QR_FROM = " FROM gym_entrance_history h LEFT JOIN gyms g ON g.id = h.gym_id WHERE h.user_id = :uid"
            + " AND (:pat = '%' OR translate(lower(g.name), '" + SearchText.SQL_FROM + "', '" + SearchText.SQL_TO + "') LIKE :pat ESCAPE '\\')";

    private jakarta.persistence.Query qrHistoryQuery(String from, Long userId, String query) {
        String pat = SearchText.likePattern(query);
        return entityManager.createNativeQuery(("SELECT count(*)" + from))
                .setParameter("uid", userId).setParameter("pat", pat == null ? "%" : pat);
    }

    @SuppressWarnings("unchecked")
    private List<AdminQrScanHistoryResponse> queryQrHistory(Long userId, String query, String sort, Integer offset, Integer limit) {
        String order = switch (sort == null ? "" : sort) {
            case "gymName_asc" -> "lower(g.name) ASC, h.id DESC";
            case "gymName_desc" -> "lower(g.name) DESC, h.id DESC";
            case "date_asc" -> "h.scan_date ASC NULLS LAST, h.id ASC";
            case "status_asc" -> "lower(h.status) ASC, h.scan_date DESC, h.id DESC";
            case "status_desc" -> "lower(h.status) DESC, h.scan_date DESC, h.id DESC";
            case "platform_asc" -> "lower(h.platform) ASC, h.scan_date DESC, h.id DESC";
            case "platform_desc" -> "lower(h.platform) DESC, h.scan_date DESC, h.id DESC";
            default -> "h.scan_date DESC, h.id DESC"; // date_desc and unspecified
        };
        String pat = SearchText.likePattern(query);
        var q = entityManager.createNativeQuery("SELECT h.scan_date, g.name, h.status, h.reason, h.platform,"
                        + " h.user_latitude, h.user_longitude, h.distance_meters" + QR_FROM + " ORDER BY " + order)
                .setParameter("uid", userId).setParameter("pat", pat == null ? "%" : pat);
        if (offset != null) q.setFirstResult(offset);
        if (limit != null) q.setMaxResults(limit);
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
        List<AdminQrScanHistoryResponse> out = new java.util.ArrayList<>();
        for (Object[] r : (List<Object[]>) q.getResultList()) {
            LocalDateTime scan = SqlValues.dateTime(r[0]);
            String status = (String) r[2];
            if ("ELIGIBLE".equalsIgnoreCase(status)) status = "Uğurlu";
            else if ("UNSUCCESSFUL".equalsIgnoreCase(status)) status = "Uğursuz";
            out.add(AdminQrScanHistoryResponse.builder()
                    .dateTime(scan != null ? scan.format(formatter) : "N/A")
                    .gymName(r[1] != null ? (String) r[1] : "Unknown Gym")
                    .status(status)
                    .failedReason((String) r[3])
                    .platform(r[4] != null ? (String) r[4] : "N/A")
                    .userLatitude((Double) r[5])
                    .userLongitude((Double) r[6])
                    .distanceMeters((Double) r[7])
                    .rawDate(scan)
                    .build());
        }
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    public GymAnalyticsResponse getGymAnalytics(Long gymId, LocalDateTime startDate, LocalDateTime endDate,
                                                 String statusFilter, String sort, int page, int pageSize) {
        adminGymAccess.requireStaff(gymId);
        if (!gymRepository.existsById(gymId)) {
            throw new ResourceNotFoundException("GYM_NOT_FOUND", "error.gym_not_found");
        }
        List<GymEntranceHistory> historyList;
        if (startDate != null && endDate != null) {
            historyList = gymEntranceHistoryRepository.findByGymIdAndScanDateBetweenOrderByScanDateDesc(gymId,
                    startDate, endDate);
        } else {
            historyList = gymEntranceHistoryRepository.findByGymIdOrderByScanDateDesc(gymId);
        }

        long successfulScans = 0;
        long failedScans = 0;
        double totalProfit = 0.0;

        for (GymEntranceHistory h : historyList) {
            if ("ELIGIBLE".equalsIgnoreCase(h.getStatus()) || "Uğurlu".equalsIgnoreCase(h.getStatus())) {
                successfulScans++;
                if (h.getAmount() != null) {
                    totalProfit += h.getAmount();
                }
            } else {
                failedScans++;
            }
        }

        java.util.stream.Stream<GymEntranceHistory> stream = historyList.stream();
        if (statusFilter != null && !statusFilter.isBlank()) {
            if ("SUCCESSFUL".equalsIgnoreCase(statusFilter) || "Uğurlu".equalsIgnoreCase(statusFilter)
                    || "ELIGIBLE".equalsIgnoreCase(statusFilter)) {
                stream = stream.filter(
                        h -> "ELIGIBLE".equalsIgnoreCase(h.getStatus()) || "Uğurlu".equalsIgnoreCase(h.getStatus()));
            } else if ("UNSUCCESSFUL".equalsIgnoreCase(statusFilter) || "Uğursuz".equalsIgnoreCase(statusFilter)
                    || "Xəta".equalsIgnoreCase(statusFilter)) {
                stream = stream.filter(h -> "UNSUCCESSFUL".equalsIgnoreCase(h.getStatus())
                        || "Uğursuz".equalsIgnoreCase(h.getStatus()) || "Xəta".equalsIgnoreCase(h.getStatus()));
            }
        }

        List<GymEntranceHistory> filteredList = stream.collect(Collectors.toList());

        if (sort != null) {
            switch (sort) {
                case "date_asc":
                    filteredList.sort(Comparator.comparing(GymEntranceHistory::getScanDate,
                            Comparator.nullsLast(Comparator.naturalOrder())));
                    break;
                case "date_desc":
                    filteredList.sort(Comparator
                            .comparing(GymEntranceHistory::getScanDate, Comparator.nullsLast(Comparator.naturalOrder()))
                            .reversed());
                    break;
                case "status_asc":
                    filteredList
                            .sort(Comparator.comparing(GymEntranceHistory::getStatus, String.CASE_INSENSITIVE_ORDER));
                    break;
                case "status_desc":
                    filteredList.sort(Comparator.comparing(GymEntranceHistory::getStatus, String.CASE_INSENSITIVE_ORDER)
                            .reversed());
                    break;
            }
        }

        int from = Math.max(0, (page - 1) * pageSize);
        int to = Math.min(filteredList.size(), from + pageSize);
        List<GymEntranceHistory> pageItems = from >= filteredList.size() ? new ArrayList<>()
                : new ArrayList<>(filteredList.subList(from, to));

        Map<Long, String> categoryNames = categoryRepository.findAllById(pageItems.stream()
                .map(GymEntranceHistory::getCategoryId).filter(java.util.Objects::nonNull).distinct().toList())
                .stream().collect(Collectors.toMap(c -> c.getCategoryId(), c -> c.getName(), (a, b) -> a));

        Map<Long, az.fitnest.catalog.client.CachedUser> users = usersOf(pageItems);
        List<GymEntranceHistoryAdminResponse> paginatedDtos = pageItems.stream().map(h -> {
            String firstName = "";
            String lastName = "";
            String phone = "";
            String profilePhotoUrl = "";
            az.fitnest.catalog.client.CachedUser user = users.get(h.getUserId());
            if (user != null) {
                firstName = user.getFirstName();
                lastName = user.getLastName();
                phone = user.getMobile();
                profilePhotoUrl = user.getProfileImageUrl();
            } else {
                firstName = "User";
                lastName = String.valueOf(h.getUserId());
            }
            String formattedDate = h.getScanDate()
                    .format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"));
            String displayStatus = "Uğursuz";
            if ("ELIGIBLE".equalsIgnoreCase(h.getStatus()) || "Uğurlu".equalsIgnoreCase(h.getStatus())) {
                displayStatus = "Uğurlu";
            }
            return GymEntranceHistoryAdminResponse.builder()
                    .id(h.getId())
                    .userId(h.getUserId())
                    .firstName(firstName)
                    .lastName(lastName)
                    .phone(phone)
                    .scanDateTime(formattedDate)
                    .status(displayStatus)
                    .reason(h.getReason())
                    .amount(h.getAmount() != null ? h.getAmount() : 0.0)
                    .profilePhotoUrl(profilePhotoUrl)
                    .userLatitude(h.getUserLatitude())
                    .userLongitude(h.getUserLongitude())
                    .distanceMeters(h.getDistanceMeters())
                    .categoryName(categoryNames.get(h.getCategoryId()))
                    .build();
        }).collect(Collectors.toList());

        PaginatedResponse<GymEntranceHistoryAdminResponse> paginatedResponse = PaginatedResponse.<GymEntranceHistoryAdminResponse>builder()
                .items(paginatedDtos)
                .total((long) filteredList.size())
                .page(page)
                .pageSize(pageSize)
                .build();

        // Apply admin manual overrides for the summary cards when present.
        Gym gym = gymRepository.findById(gymId).orElse(null);
        double effectiveProfit = totalProfit;
        long effectiveSuccessful = successfulScans;
        long effectiveFailed = failedScans;
        if (gym != null) {
            if (gym.getAnalyticsProfitOverride() != null) {
                effectiveProfit = gym.getAnalyticsProfitOverride();
            }
            if (gym.getAnalyticsSuccessfulScansOverride() != null) {
                effectiveSuccessful = gym.getAnalyticsSuccessfulScansOverride();
            }
            if (gym.getAnalyticsFailedScansOverride() != null) {
                effectiveFailed = gym.getAnalyticsFailedScansOverride();
            }
        }

        return GymAnalyticsResponse.builder()
                .totalProfit(effectiveProfit)
                .successfulScans(effectiveSuccessful)
                .failedScans(effectiveFailed)
                .history(paginatedResponse)
                .build();
    }

    @Override
    @Transactional
    public void updateGymAnalyticsOverrides(Long gymId, az.fitnest.catalog.dto.request.UpdateGymAnalyticsRequest request) {
        adminGymAccess.requireStaff(gymId);
        Gym gym = gymRepository.findById(gymId)
                .orElseThrow(() -> new ResourceNotFoundException("GYM_NOT_FOUND", "error.gym_not_found"));

        if (request.totalProfit() != null) {
            gym.setAnalyticsProfitOverride(request.totalProfit());
        }
        if (request.successfulScans() != null) {
            gym.setAnalyticsSuccessfulScansOverride(request.successfulScans());
        }
        if (request.failedScans() != null) {
            gym.setAnalyticsFailedScansOverride(request.failedScans());
        }

        gymRepository.save(gym);
    }
}
