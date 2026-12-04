package io.unitmesh.payment.ledger;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "idempotency_records")
public class IdempotencyRecord {

    @Id
    @Column(name = "id", length = 36, columnDefinition = "CHAR(36)")
    private String id;

    @Column(name = "principal_type", nullable = false, length = 16)
    private String principalType;

    @Column(name = "principal_id", nullable = false, length = 36, columnDefinition = "CHAR(36)")
    private String principalId;

    @Column(name = "endpoint", nullable = false, length = 128)
    private String endpoint;

    @Column(name = "idem_key", nullable = false, length = 128)
    private String idemKey;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Column(name = "response_status", nullable = false)
    private int responseStatus;

    @Column(name = "response_body", nullable = false, columnDefinition = "JSON")
    private String responseBody;

    @Column(name = "created_at", nullable = false, columnDefinition = "TIMESTAMP(6)")
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false, columnDefinition = "TIMESTAMP(6)")
    private Instant expiresAt;

    protected IdempotencyRecord() {}

    public IdempotencyRecord(
            String id,
            String principalType,
            String principalId,
            String endpoint,
            String idemKey,
            String requestHash,
            int responseStatus,
            String responseBody,
            Instant createdAt,
            Instant expiresAt) {
        this.id = id;
        this.principalType = principalType;
        this.principalId = principalId;
        this.endpoint = endpoint;
        this.idemKey = idemKey;
        this.requestHash = requestHash;
        this.responseStatus = responseStatus;
        this.responseBody = responseBody;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    public String getId() { return id; }
    public String getPrincipalType() { return principalType; }
    public String getPrincipalId() { return principalId; }
    public String getEndpoint() { return endpoint; }
    public String getIdemKey() { return idemKey; }
    public String getRequestHash() { return requestHash; }
    public int getResponseStatus() { return responseStatus; }
    public String getResponseBody() { return responseBody; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getExpiresAt() { return expiresAt; }
}
