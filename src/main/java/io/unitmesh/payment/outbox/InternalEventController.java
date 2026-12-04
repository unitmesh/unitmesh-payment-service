package io.unitmesh.payment.outbox;

import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.unitmesh.payment.security.UserDirectoryService;
import io.unitmesh.payment.shared.api.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/internal/v1/events")
@SecurityRequirement(name = "internalServiceToken")
public class InternalEventController {

    private final ConsumedIntegrationEventRepository consumedRepository;
    private final UserDirectoryService userDirectoryService;

    public InternalEventController(
            ConsumedIntegrationEventRepository consumedRepository,
            UserDirectoryService userDirectoryService) {
        this.consumedRepository = consumedRepository;
        this.userDirectoryService = userDirectoryService;
    }

    public record IntegrationEventEnvelope(
            @NotBlank String eventId,
            @NotBlank String eventType,
            Instant occurredAt,
            @NotBlank String producer,
            String aggregateId,
            @NotNull @Schema(type = "object", description = "Event payload JSON object") JsonNode payload
    ) {}

    @PostMapping("/{eventType}")
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> receiveEvent(
            @PathVariable String eventType,
            @Valid @RequestBody IntegrationEventEnvelope envelope) {

        if (consumedRepository.existsById(envelope.eventId())) {
            return ResponseEntity.ok(ApiResponse.ok(Map.of(
                    "eventId", envelope.eventId(),
                    "status", "DUPLICATE_IGNORED"
            )));
        }

        try {
            consumedRepository.saveAndFlush(new ConsumedIntegrationEvent(
                    envelope.eventId(),
                    eventType,
                    envelope.producer(),
                    Instant.now()
            ));
        } catch (DataIntegrityViolationException ex) {
            return ResponseEntity.ok(ApiResponse.ok(Map.of(
                    "eventId", envelope.eventId(),
                    "status", "DUPLICATE_IGNORED"
            )));
        }

        if ("identity.user.status_changed".equals(eventType) || "identity.user.status_changed".equals(envelope.eventType())) {
            JsonNode payload = envelope.payload();
            String userId = payload.path("userId").asText(null);
            String username = payload.path("username").asText(null);
            String displayName = payload.hasNonNull("displayName") ? payload.get("displayName").asText() : null;
            String status = payload.path("status").asText("ACTIVE");
            boolean emailVerified = payload.path("emailVerified").asBoolean(false);
            userDirectoryService.upsertUserStatus(userId, username, displayName, status, emailVerified);
        }

        return ResponseEntity.ok(ApiResponse.ok(Map.of(
                "eventId", envelope.eventId(),
                "status", "PROCESSED"
        )));
    }
}
