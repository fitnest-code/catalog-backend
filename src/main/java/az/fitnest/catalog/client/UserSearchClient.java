package az.fitnest.catalog.client;

import az.fitnest.catalog.exception.ServiceUnavailableException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;
import java.util.List;

/** Internal, cluster-only user search (user-backend); never goes through the gateway. */
@Component
public class UserSearchClient {

    private final RestTemplate http;
    private final String base;

    public UserSearchClient(@Value("${user.backend.url:http://user-backend:8080}") String base) {
        this.base = base;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(1));
        factory.setReadTimeout(Duration.ofSeconds(3));
        this.http = new RestTemplate(factory);
    }

    /** Ids of users matching the free-text term; throws 503 when the search is unavailable. */
    public List<Long> searchUserIds(String term, int limit) {
        try {
            SearchResponse r = http.getForObject(base + "/api/v1/internal/users/search?q={q}&limit={limit}",
                    SearchResponse.class, term, limit);
            return r != null && r.userIds() != null ? r.userIds() : List.of();
        } catch (Exception e) {
            throw new ServiceUnavailableException("error.service_unavailable");
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record SearchResponse(List<Long> userIds) {
    }
}
