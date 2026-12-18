package az.fitnest.catalog.client;

import az.fitnest.user.grpc.GetUserByIdRequest;
import az.fitnest.user.grpc.GetUsersByIdsRequest;
import az.fitnest.user.grpc.UserServiceGrpc;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
public class UserServiceGrpcClient {
    @GrpcClient("user-backend")
    private UserServiceGrpc.UserServiceBlockingStub userServiceStub;


    @org.springframework.cache.annotation.Cacheable(value = "users", key = "#userId")
    public CachedUser getUserById(Long userId) {
        GetUserByIdRequest request = GetUserByIdRequest.newBuilder().setUserId(userId).build();
        return CachedUser.fromProto(userServiceStub.getUserById(request));
    }

    /** user-backend serves at most this many ids per call. */
    private static final int BATCH = 500;

    public Map<Long, CachedUser> getUsersByIds(Collection<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Long> ids = userIds.stream().filter(Objects::nonNull).distinct().toList();
        Map<Long, CachedUser> out = new java.util.HashMap<>();
        for (int i = 0; i < ids.size(); i += BATCH) {
            GetUsersByIdsRequest request = GetUsersByIdsRequest.newBuilder()
                    .addAllUserIds(ids.subList(i, Math.min(i + BATCH, ids.size())))
                    .build();
            userServiceStub.getUsersByIds(request).getUsersList().stream()
                    .map(CachedUser::fromProto)
                    .filter(Objects::nonNull)
                    .forEach(u -> out.putIfAbsent(u.getUserId(), u));
        }
        return out;
    }
}
