package io.unitmesh.payment.outbox;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.unitmesh.payment.security.InternalTokenAuthenticationFilter;
import io.unitmesh.payment.shared.config.PaymentProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * After-commit transactional outbox dispatcher delivering Payment domain events to Platform Service.
 * Never participates in the financial transaction; retries with exponential backoff.
 */
@Component
public class OutboxDispatcher {

    private static final Logger log = LoggerFactory.getLogger(OutboxDispatcher.class);
    private static final long[] BACKOFF_SECONDS = {10, 30, 60, 300, 900, 1800, 3600, 7200, 14400, 43200};

    private final PaymentOutboxEventRepository repository;
    private final PaymentProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public OutboxDispatcher(
            PaymentOutboxEventRepository repository,
            PaymentProperties properties,
            ObjectMapper objectMapper) {
        this.repository = repository;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    @Scheduled(fixedDelayString = "${unitmesh.outbox.poll-interval-ms:5000}")
    public void dispatchDueEvents() {
        if (!properties.getOutbox().isEnabled()) {
            return;
        }
        String platformUrl = properties.getInternal().getPlatformUrl();
        if (platformUrl == null || platformUrl.isBlank()) {
            return;
        }

        List<PaymentOutboxEvent> events = repository.findDueEvents(
                Instant.now(),
                PageRequest.of(0, properties.getOutbox().getBatchSize())
        );

        for (PaymentOutboxEvent event : events) {
            deliverSingle(event, platformUrl);
        }
    }

    @Transactional
    protected void deliverSingle(PaymentOutboxEvent event, String platformUrl) {
        Instant now = Instant.now();
        try {
            JsonNode payloadNode = objectMapper.readTree(event.getPayload());
            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("eventId", event.getId());
            envelope.put("eventType", event.getEventType());
            envelope.put("occurredAt", event.getCreatedAt().toString());
            envelope.put("producer", "unitmesh-payment-service");
            envelope.put("aggregateId", event.getAggregateId());
            envelope.put("payload", payloadNode);

            String url = platformUrl.replaceAll("/+$", "") + "/internal/v1/events/" + event.getEventType();
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Content-Type", "application/json")
                    .header(InternalTokenAuthenticationFilter.INTERNAL_TOKEN_HEADER, properties.getInternal().getServiceToken())
                    .timeout(Duration.ofSeconds(5))
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(envelope)))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                event.setStatus("DELIVERED");
                event.setDeliveredAt(now);
                event.setLastError(null);
                event.setUpdatedAt(now);
                repository.save(event);
                return;
            }
            recordFailure(event, "HTTP " + response.statusCode() + ": " + truncate(response.body()), now);
        } catch (Exception ex) {
            recordFailure(event, ex.getClass().getSimpleName() + ": " + truncate(ex.getMessage()), now);
        }
    }

    private void recordFailure(PaymentOutboxEvent event, String error, Instant now) {
        int nextAttempt = event.getAttempts() + 1;
        event.setAttempts(nextAttempt);
        event.setLastError(error);
        event.setUpdatedAt(now);
        if (nextAttempt >= properties.getOutbox().getMaxAttempts()) {
            event.setStatus("FAILED");
            log.warn("Outbox event {} ({}) exhausted {} attempts: {}", event.getId(), event.getEventType(), nextAttempt, error);
        } else {
            long delaySec = BACKOFF_SECONDS[Math.min(nextAttempt - 1, BACKOFF_SECONDS.length - 1)];
            event.setAvailableAt(now.plusSeconds(delaySec));
            log.debug("Outbox event {} ({}) attempt {} failed, retry in {}s: {}", event.getId(), event.getEventType(), nextAttempt, delaySec, error);
        }
        repository.save(event);
    }

    private String truncate(String s) {
        if (s == null) return "";
        return s.length() > 500 ? s.substring(0, 500) : s;
    }
}
