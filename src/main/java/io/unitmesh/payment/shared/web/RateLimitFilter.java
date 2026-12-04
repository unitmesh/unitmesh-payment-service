package io.unitmesh.payment.shared.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.unitmesh.payment.security.UnitMeshPrincipal;
import io.unitmesh.payment.shared.api.ApiResponse;
import io.unitmesh.payment.shared.config.MetricsService;
import io.unitmesh.payment.shared.config.PaymentProperties;
import io.unitmesh.payment.shared.exception.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Redis-backed per-principal sliding/fixed-minute rate limiter with automatic in-memory fallback
 * if Redis is unavailable, so Payment Service availability is preserved.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);
    private static final Set<String> MONEY_PATHS = Set.of(
            "/api/v1/mint",
            "/api/v1/burn",
            "/api/v1/transfers",
            "/api/v1/conversions"
    );

    private final PaymentProperties properties;
    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final MetricsService metricsService;
    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, LocalWindow> localFallback = new ConcurrentHashMap<>();

    public RateLimitFilter(
            PaymentProperties properties,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            MetricsService metricsService,
            ObjectMapper objectMapper) {
        this.properties = properties;
        this.redisTemplateProvider = redisTemplateProvider;
        this.metricsService = metricsService;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!properties.getRateLimit().isEnabled()) {
            return true;
        }
        String path = request.getRequestURI();
        return path.startsWith("/actuator") || path.startsWith("/swagger-ui") || path.startsWith("/v3/api-docs") || path.startsWith("/internal/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        boolean isMoneyMutation = "POST".equalsIgnoreCase(request.getMethod()) && MONEY_PATHS.contains(path);
        int limit = isMoneyMutation
                ? properties.getRateLimit().getMoneyRequestsPerMinute()
                : properties.getRateLimit().getGeneralRequestsPerMinute();

        String subject = resolveSubjectKey(request);
        String bucketType = isMoneyMutation ? "money" : "general";
        long currentMinute = Instant.now().getEpochSecond() / 60;
        String key = "unitmesh:rl:pay:" + bucketType + ":" + subject + ":" + currentMinute;

        long count = incrementCounter(key);
        if (count > limit) {
            metricsService.recordRateLimitReject();
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setHeader("Retry-After", "60");
            ApiResponse<Void> body = ApiResponse.error(ErrorCode.RATE_LIMITED.name(), "Rate limit exceeded; please retry shortly");
            response.getWriter().write(objectMapper.writeValueAsString(body));
            return;
        }

        filterChain.doFilter(request, response);
    }

    private String resolveSubjectKey(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof UnitMeshPrincipal principal) {
            return principal.principalType() + ":" + principal.principalId();
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return "ip:" + forwarded.split(",")[0].trim();
        }
        return "ip:" + request.getRemoteAddr();
    }

    private long incrementCounter(String key) {
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis != null) {
            try {
                Long val = redis.opsForValue().increment(key);
                if (val != null && val == 1L) {
                    redis.expire(key, Duration.ofSeconds(70));
                }
                if (val != null) {
                    return val;
                }
            } catch (Exception ex) {
                log.debug("Redis rate limit fallback triggered: {}", ex.getMessage());
            }
        }
        return incrementLocal(key);
    }

    private long incrementLocal(String key) {
        long now = Instant.now().getEpochSecond();
        if (localFallback.size() > 10_000) {
            localFallback.entrySet().removeIf(e -> now - e.getValue().createdAtSec > 120);
        }
        LocalWindow window = localFallback.computeIfAbsent(key, k -> new LocalWindow(now));
        return window.count.incrementAndGet();
    }

    private static final class LocalWindow {
        final long createdAtSec;
        final AtomicInteger count = new AtomicInteger(0);

        LocalWindow(long createdAtSec) {
            this.createdAtSec = createdAtSec;
        }
    }
}
