package io.unitmesh.payment.outbox;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "consumed_integration_events")
public class ConsumedIntegrationEvent {

    @Id
    @Column(name = "event_id", length = 36, columnDefinition = "CHAR(36)")
    private String eventId;

    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    @Column(name = "producer", nullable = false, length = 64)
    private String producer;

    @Column(name = "consumed_at", nullable = false, columnDefinition = "TIMESTAMP(6)")
    private Instant consumedAt;

    protected ConsumedIntegrationEvent() {}

    public ConsumedIntegrationEvent(String eventId, String eventType, String producer, Instant consumedAt) {
        this.eventId = eventId;
        this.eventType = eventType;
        this.producer = producer;
        this.consumedAt = consumedAt;
    }

    public String getEventId() { return eventId; }
    public String getEventType() { return eventType; }
    public String getProducer() { return producer; }
    public Instant getConsumedAt() { return consumedAt; }
}
