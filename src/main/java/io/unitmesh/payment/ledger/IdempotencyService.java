package io.unitmesh.payment.ledger;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.unitmesh.payment.shared.config.MetricsService;
import io.unitmesh.payment.shared.exception.ErrorCode;
import io.unitmesh.payment.shared.exception.UnitMeshException;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

@Service
public class IdempotencyService {

    public static final long RETENTION_HOURS = 24;

    private final IdempotencyRecordRepository repository;
    private final ObjectMapper objectMapper;
    private final MetricsService metricsService;

    public IdempotencyService(
            IdempotencyRecordRepository repository,
            ObjectMapper objectMapper,
            MetricsService metricsService) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.metricsService = metricsService;
    }

    public void requireIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new UnitMeshException(ErrorCode.IDEMPOTENCY_KEY_REQUIRED, "Idempotency-Key header is required");
        }
        if (idempotencyKey.length() > 128) {
            throw new UnitMeshException(ErrorCode.VALIDATION_ERROR, "Idempotency-Key must be at most 128 characters");
        }
    }

    public String hashPayload(Object payload) {
        try {
            String canonical = objectMapper.writeValueAsString(payload);
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (JsonProcessingException | NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Failed to hash idempotency payload", ex);
        }
    }

    public Optional<IdempotencyRecord> findExistingOrConflict(
            String principalType,
            String principalId,
            String endpoint,
            String idemKey,
            String requestHash) {
        Optional<IdempotencyRecord> existingOpt = repository
                .findByPrincipalTypeAndPrincipalIdAndEndpointAndIdemKey(principalType, principalId, endpoint, idemKey);
        if (existingOpt.isEmpty()) {
            return Optional.empty();
        }
        IdempotencyRecord existing = existingOpt.get();
        if (!existing.getRequestHash().equals(requestHash)) {
            throw new UnitMeshException(
                    ErrorCode.IDEMPOTENCY_KEY_REUSED,
                    "Idempotency-Key was already used with a different request payload"
            );
        }
        metricsService.recordIdempotencyHit();
        return Optional.of(existing);
    }

    public IdempotencyRecord saveRecord(
            String principalType,
            String principalId,
            String endpoint,
            String idemKey,
            String requestHash,
            int responseStatus,
            Object responsePayload,
            Instant now) {
        try {
            String body = objectMapper.writeValueAsString(responsePayload);
            IdempotencyRecord record = new IdempotencyRecord(
                    UUID.randomUUID().toString(),
                    principalType,
                    principalId,
                    endpoint,
                    idemKey,
                    requestHash,
                    responseStatus,
                    body,
                    now,
                    now.plus(RETENTION_HOURS, ChronoUnit.HOURS)
            );
            return repository.saveAndFlush(record);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize idempotency response", ex);
        }
    }

    public <T> T deserialize(IdempotencyRecord record, Class<T> type) {
        try {
            return objectMapper.readValue(record.getResponseBody(), type);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to deserialize idempotency response", ex);
        }
    }
}
