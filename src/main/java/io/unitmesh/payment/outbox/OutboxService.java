package io.unitmesh.payment.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Service
public class OutboxService {

    private final PaymentOutboxEventRepository repository;
    private final ObjectMapper objectMapper;

    public OutboxService(PaymentOutboxEventRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    /**
     * Writes an outbox event INSIDE the caller's existing database transaction.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public PaymentOutboxEvent enqueue(String aggregateType, String aggregateId, String eventType, Map<String, Object> payload) {
        String json = toJson(payload);
        PaymentOutboxEvent event = new PaymentOutboxEvent(
                UUID.randomUUID().toString(),
                aggregateType,
                aggregateId,
                eventType,
                json,
                Instant.now()
        );
        return repository.save(event);
    }

    /**
     * Writes an outbox event in its own transaction (e.g. transfer.failed when a transfer rolls back).
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public PaymentOutboxEvent enqueueIndependent(String aggregateType, String aggregateId, String eventType, Map<String, Object> payload) {
        String json = toJson(payload);
        PaymentOutboxEvent event = new PaymentOutboxEvent(
                UUID.randomUUID().toString(),
                aggregateType,
                aggregateId,
                eventType,
                json,
                Instant.now()
        );
        return repository.save(event);
    }

    private String toJson(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize outbox payload", ex);
        }
    }
}
