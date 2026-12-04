package io.unitmesh.payment.minting;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "minting_policies")
public class MintingPolicy {

    @Id
    @Column(name = "id", length = 36, columnDefinition = "CHAR(36)")
    private String id;

    @Column(name = "currency_id", length = 36, columnDefinition = "CHAR(36)")
    private String currencyId;

    @Column(name = "user_id", length = 36, columnDefinition = "CHAR(36)")
    private String userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "scope", nullable = false, length = 16)
    private PolicyScope scope;

    @Enumerated(EnumType.STRING)
    @Column(name = "limit_type", nullable = false, length = 32)
    private MintLimitType limitType;

    @Column(name = "limit_amount", precision = 38, scale = 18)
    private BigDecimal limitAmount;

    @Column(name = "window_seconds")
    private Long windowSeconds;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private PolicyStatus status;

    @Column(name = "created_at", nullable = false, columnDefinition = "TIMESTAMP(6)")
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false, columnDefinition = "TIMESTAMP(6)")
    private Instant updatedAt;

    protected MintingPolicy() {}

    public MintingPolicy(
            String id,
            String currencyId,
            String userId,
            PolicyScope scope,
            MintLimitType limitType,
            BigDecimal limitAmount,
            Long windowSeconds,
            PolicyStatus status,
            Instant now) {
        this.id = id;
        this.currencyId = currencyId;
        this.userId = userId;
        this.scope = scope;
        this.limitType = limitType;
        this.limitAmount = limitAmount;
        this.windowSeconds = windowSeconds;
        this.status = status;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public String getId() { return id; }
    public String getCurrencyId() { return currencyId; }
    public String getUserId() { return userId; }
    public PolicyScope getScope() { return scope; }
    public MintLimitType getLimitType() { return limitType; }
    public BigDecimal getLimitAmount() { return limitAmount; }
    public void setLimitAmount(BigDecimal limitAmount) { this.limitAmount = limitAmount; }
    public Long getWindowSeconds() { return windowSeconds; }
    public void setWindowSeconds(Long windowSeconds) { this.windowSeconds = windowSeconds; }
    public PolicyStatus getStatus() { return status; }
    public void setStatus(PolicyStatus status) { this.status = status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
