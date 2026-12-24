package az.fitnest.catalog.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import az.fitnest.catalog.client.OrderServiceGrpcClient;
import az.fitnest.catalog.dto.response.GymListResponseV3;
import az.fitnest.catalog.model.entity.Address;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.model.entity.SavedGym;
import az.fitnest.catalog.repository.GymImageRepository;
import az.fitnest.catalog.repository.GymMembershipPolicyV4Repository;
import az.fitnest.catalog.repository.GymPackagePriceRepository;
import az.fitnest.catalog.repository.GymRepository;
import az.fitnest.catalog.repository.GymTimeSlotRuleRepository;
import az.fitnest.catalog.repository.ReviewRepository;
import az.fitnest.catalog.repository.SavedGymRepository;
import az.fitnest.catalog.repository.TrainerRepository;
import az.fitnest.catalog.repository.projection.GymPhotoProjection;
import az.fitnest.catalog.service.GymMembershipPolicyV4Service;
import az.fitnest.catalog.service.PackageDirectory;
import az.fitnest.catalog.service.homegym.HomeGymRuleService;
import az.fitnest.order.grpc.SubscriptionPackageInfo;
import java.lang.reflect.Constructor;
import java.util.List;
import java.util.concurrent.Executor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.MessageSource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

class GymReadServiceImplV3SearchTest {

    private static final long BRONZE = 201L;
    private static final long SILVER = 202L;

    private GymRepository gymRepository;
    private SavedGymRepository savedGymRepository;
    private OrderServiceGrpcClient order;
    private final GymImageRepository gymImageRepository = mock(GymImageRepository.class);
    private GymReadServiceImpl service;

    @BeforeEach
    void setUp() throws Exception {
        gymRepository = mock(GymRepository.class);
        savedGymRepository = mock(SavedGymRepository.class);
        order = mock(OrderServiceGrpcClient.class);
        when(order.getGymPlans()).thenReturn(List.of(
                SubscriptionPackageInfo.newBuilder().setPackageId(BRONZE).setName("Bronze Plan").build(),
                SubscriptionPackageInfo.newBuilder().setPackageId(SILVER).setName("Silver Plan").build()));

        HomeGymRuleService rules = new HomeGymRuleService(
                mock(GymPackagePriceRepository.class),
                mock(GymTimeSlotRuleRepository.class),
                new PackageDirectory(order),
                mock(GymMembershipPolicyV4Repository.class));

        service = newService(rules);
    }

    @Test
    void homeEligibleTierSearchPassesFoldedLikePatternToClosestHomeQuery() {
        when(gymRepository.findClosestHomeGymIds(eq("%isb%"), isNull(), eq(List.of(BRONZE, SILVER)),
                eq(40.51), eq(50.10), any(Pageable.class)))
                .thenReturn(Page.empty());

        GymListResponseV3 result = service.getGymsV3(
                null, "İsb", "ALL", null, null, 1, 10, 40.51, 50.10, "DESC", true, null, "SILVER");

        assertEquals(0L, result.meta().total());
        verify(gymRepository).findClosestHomeGymIds(
                eq("%isb%"), isNull(), eq(List.of(BRONZE, SILVER)), eq(40.51), eq(50.10), any(Pageable.class));
    }

    @Test
    void nonHomeV3SearchPassesFoldedLikePatternToNativeClosestAndSortQueries() {
        when(gymRepository.findAllClosestWithFiltersNativeIdsV2(
                eq("%isb%"), isNull(), eq(false), eq(List.of(-1L)), eq(40.51), eq(50.10), any(Pageable.class)))
                .thenReturn(Page.empty());
        when(gymRepository.findGymIdsWithFiltersV2Desc(
                eq("%isb%"), isNull(), eq(false), eq(List.of(-1L)), any(Pageable.class)))
                .thenReturn(Page.empty());

        service.getGymsV3(null, "İsb", "ALL", null, null, 1, 10, 40.51, 50.10, "DESC", false, null, null);
        service.getGymsV3(null, "İsb", "ALL", null, null, 1, 10, null, null, "DESC", false, null, null);

        verify(gymRepository).findAllClosestWithFiltersNativeIdsV2(
                eq("%isb%"), isNull(), eq(false), eq(List.of(-1L)), eq(40.51), eq(50.10), any(Pageable.class));
        verify(gymRepository).findGymIdsWithFiltersV2Desc(
                eq("%isb%"), isNull(), eq(false), eq(List.of(-1L)), any(Pageable.class));
    }

    @Test
    void v2SearchPassesFoldedLikePatternToNativeQueries() {
        when(gymRepository.findAllClosestWithFiltersNativeIdsV2(
                eq("%isb%"), isNull(), eq(false), eq(List.of(-1L)), eq(40.51), eq(50.10), any(Pageable.class)))
                .thenReturn(Page.empty());
        when(gymRepository.findGymIdsWithFiltersV2Asc(
                eq("%isb%"), isNull(), eq(false), eq(List.of(-1L)), any(Pageable.class)))
                .thenReturn(Page.empty());

        service.getGymsV2(null, "İsb", "ALL", null, null, 1, 10, 40.51, 50.10, "ASC");
        service.getGymsV2(null, "İsb", "ALL", null, null, 1, 10, null, null, "ASC");

        verify(gymRepository).findAllClosestWithFiltersNativeIdsV2(
                eq("%isb%"), isNull(), eq(false), eq(List.of(-1L)), eq(40.51), eq(50.10), any(Pageable.class));
        verify(gymRepository).findGymIdsWithFiltersV2Asc(
                eq("%isb%"), isNull(), eq(false), eq(List.of(-1L)), any(Pageable.class));
    }

    @Test
    void subscriptionFilterAndCountsIncludeEveryLowerPackage() {
        List<Long> silverAndBelow = List.of(BRONZE, SILVER);
        when(gymRepository.findGymIdsWithFiltersV2Desc(isNull(), isNull(), eq(true), any(), any(Pageable.class)))
                .thenReturn(Page.empty());
        when(gymRepository.countGymsBySubscriptionPackageId())
                .thenReturn(List.of(new Object[]{BRONZE, 75L}, new Object[]{SILVER, 73L}));
        when(gymRepository.countActiveGymsByPackageIds(List.of(BRONZE))).thenReturn(75L);
        when(gymRepository.countActiveGymsByPackageIds(silverAndBelow)).thenReturn(129L);

        service.getGymsV2(null, null, "ALL", null, SILVER, 1, 10, null, null, "DESC");
        service.getGymsV3(null, null, "ALL", null, SILVER, 1, 10, null, null, "DESC", false, null, null);

        verify(gymRepository, org.mockito.Mockito.times(2)).findGymIdsWithFiltersV2Desc(
                isNull(), isNull(), eq(true), eq(silverAndBelow), any(Pageable.class));
        assertEquals(List.of(75L, 129L),
                service.getGymCountBySubscription().stream().map(row -> row.count()).toList());
    }

    @Test
    void savedGymSearchMatchesCapitalDottedI() {
        Gym isbo = Gym.builder()
                .name("İSBO fitness ACADEMY")
                .address(Address.builder().addressText("Bakı").build())
                .build();
        isbo.setId(87L);
        SavedGym saved = new SavedGym();
        saved.setGym(isbo);
        when(savedGymRepository.findByUserIdWithGym(1L)).thenReturn(List.of(saved));

        GymListResponseV3 res = service.getGymsV3(
                1L, "İsb", "SAVED", null, null, 1, 10, null, null, "DESC", false, null, null);

        assertEquals(1L, res.meta().total());
        verify(gymRepository).findWithListDetailsByIdIn(List.of(87L));
    }

    @Test
    void listCardCarriesTheRoomPhotoSoTheAppDoesNotAskPerGym() {
        Gym gym = Gym.builder().name("Isbo").address(Address.builder().addressText("Bakı").build()).build();
        gym.setId(87L);
        SavedGym saved = new SavedGym();
        saved.setGym(gym);
        when(savedGymRepository.findByUserIdWithGym(1L)).thenReturn(List.of(saved));
        when(gymRepository.findWithSubscriptionsByIdIn(List.of(87L))).thenReturn(List.of(gym));
        when(gymRepository.findWithListDetailsByIdIn(List.of(87L))).thenReturn(List.of(gym));
        when(gymImageRepository.findFirstRoomPhotos(List.of(87L))).thenReturn(List.of(new GymPhotoProjection() {
            @Override
            public Long getGymId() {
                return 87L;
            }

            @Override
            public String getUrl() {
                return "/api/v1/media/stream/1878059779";
            }
        }));

        GymListResponseV3 res = service.getGymsV3(
                1L, null, "SAVED", null, null, 1, 10, null, null, "DESC", false, null, null);

        assertEquals(List.of("1878059779"), res.items().get(0).imageIds());
    }

    private GymReadServiceImpl newService(HomeGymRuleService rules) throws Exception {
        Constructor<?> ctor = GymReadServiceImpl.class.getDeclaredConstructors()[0];
        Object[] args = new Object[ctor.getParameterCount()];
        Class<?>[] types = ctor.getParameterTypes();
        for (int i = 0; i < types.length; i++) {
            Class<?> t = types[i];
            if (t == TrainerRepository.class) {
                TrainerRepository trainers = mock(TrainerRepository.class);
                when(trainers.findByGymId(any(), any())).thenReturn(Page.empty());
                args[i] = trainers;
            } else if (t == ReviewRepository.class) {
                ReviewRepository reviews = mock(ReviewRepository.class);
                when(reviews.findByGymId(any(), any(Pageable.class))).thenReturn(Page.empty());
                args[i] = reviews;
            } else if (t == GymRepository.class) args[i] = gymRepository;
            else if (t == SavedGymRepository.class) args[i] = savedGymRepository;
            else if (t == GymImageRepository.class) args[i] = gymImageRepository;
            else if (t == OrderServiceGrpcClient.class) args[i] = order;
            else if (t == HomeGymRuleService.class) args[i] = rules;
            else if (t == PackageDirectory.class) args[i] = new PackageDirectory(order);
            else if (t == GymMembershipPolicyV4Service.class) args[i] = mock(GymMembershipPolicyV4Service.class);
            else if (t == GymPackagePriceRepository.class) args[i] = mock(GymPackagePriceRepository.class);
            else if (t == MessageSource.class) {
                MessageSource ms = mock(MessageSource.class);
                when(ms.getMessage(any(), any(), any())).thenReturn("Not found");
                args[i] = ms;
            } else if (t == Executor.class) args[i] = (Executor) Runnable::run;
            else args[i] = mock(t);
        }
        return (GymReadServiceImpl) ctor.newInstance(args);
    }
}
