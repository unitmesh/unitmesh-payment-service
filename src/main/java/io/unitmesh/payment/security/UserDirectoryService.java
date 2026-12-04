package io.unitmesh.payment.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.unitmesh.payment.shared.config.PaymentProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Local user status projection updated via Identity events (identity.user.status_changed),
 * with optional authenticated fallback lookup to Identity Service only when resolving an uncached username.
 */
@Service
public class UserDirectoryService {

    private static final Logger log = LoggerFactory.getLogger(UserDirectoryService.class);

    private final UserStatusCacheRepository repository;
    private final PaymentProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public UserDirectoryService(
            UserStatusCacheRepository repository,
            PaymentProperties properties,
            ObjectMapper objectMapper) {
        this.repository = repository;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
    }

    @Transactional
    public void upsertUserStatus(String userId, String username, String displayName, String status, boolean emailVerified) {
        if (userId == null || userId.isBlank()) {
            return;
        }
        UserStatusCache entry = repository.findById(userId)
                .map(existing -> {
                    if (username != null && !username.isBlank()) {
                        existing.setUsername(username);
                    }
                    if (displayName != null) {
                        existing.setDisplayName(displayName);
                    }
                    if (status != null && !status.isBlank()) {
                        existing.setStatus(status);
                    }
                    existing.setEmailVerified(emailVerified);
                    existing.setUpdatedAt(Instant.now());
                    return existing;
                })
                .orElseGet(() -> new UserStatusCache(
                        userId,
                        username != null ? username : userId,
                        displayName,
                        status != null ? status : "ACTIVE",
                        emailVerified,
                        Instant.now()
                ));
        repository.save(entry);
    }

    public Optional<UserStatusCache> findByUserId(String userId) {
        if (userId == null) {
            return Optional.empty();
        }
        return repository.findById(userId);
    }

    public boolean isUserSuspended(String userId) {
        return findByUserId(userId)
                .map(u -> "SUSPENDED".equalsIgnoreCase(u.getStatus()))
                .orElse(false);
    }

    public Optional<UserStatusCache> resolveByUsername(String username) {
        if (username == null || username.isBlank()) {
            return Optional.empty();
        }
        Optional<UserStatusCache> cached = repository.findByUsernameIgnoreCase(username.trim());
        if (cached.isPresent()) {
            return cached;
        }
        return fetchFromIdentityFallback(username.trim());
    }

    private Optional<UserStatusCache> fetchFromIdentityFallback(String username) {
        try {
            String baseUrl = properties.getInternal().getIdentityUrl();
            if (baseUrl == null || baseUrl.isBlank()) {
                return Optional.empty();
            }
            String url = baseUrl.replaceAll("/+$", "") + "/internal/v1/users/lookup?username="
                    + URLEncoder.encode(username, StandardCharsets.UTF_8);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header(InternalTokenAuthenticationFilter.INTERNAL_TOKEN_HEADER, properties.getInternal().getServiceToken())
                    .timeout(Duration.ofSeconds(3))
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200) {
                JsonNode root = objectMapper.readTree(response.body());
                JsonNode data = root.has("data") && !root.get("data").isNull() ? root.get("data") : root;
                if (data.has("id") && !data.get("id").isNull()) {
                    String id = data.get("id").asText();
                    String uname = data.path("username").asText(username);
                    String displayName = data.hasNonNull("displayName") ? data.get("displayName").asText() : null;
                    String status = data.path("status").asText("ACTIVE");
                    boolean verified = data.path("emailVerified").asBoolean(true);
                    upsertUserStatus(id, uname, displayName, status, verified);
                    return repository.findById(id);
                }
            }
        } catch (Exception ex) {
            log.debug("Identity fallback username lookup unavailable for {}: {}", username, ex.getMessage());
        }
        return Optional.empty();
    }
}
