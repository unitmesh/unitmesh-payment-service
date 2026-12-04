package io.unitmesh.payment.currency;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "currency_rate_versions")
public class CurrencyRateVersion {

    @Id
    @Column(name = "id", length = 36, columnDefinition = "CHAR(36)")
    private String id;

    @Column(name = "currency_id", nullable = false, length = 36, columnDefinition = "CHAR(36)")
    private String currencyId;

    @Column(name = "version_number", nullable = false)
    private int versionNumber;

    @Column(name = "rate_to_base", nullable = false, precision = 38, scale = 18)
    private BigDecimal rateToBase;

    @Column(name = "effective_from", nullable = false, columnDefinition = "TIMESTAMP(6)")
    private Instant effectiveFrom;

    @Column(name = "effective_until", columnDefinition = "TIMESTAMP(6)")
    private Instant effectiveUntil;

    @Column(name = "created_by", length = 36, columnDefinition = "CHAR(36)")
    private String createdBy;

    @Column(name = "created_at", nullable = false, columnDefinition = "TIMESTAMP(6)")
    private Instant createdAt;

    protected CurrencyRateVersion() {}

    public CurrencyRateVersion(
            String id,
            String currencyId,
            int versionNumber,
            BigDecimal rateToBase,
            Instant effectiveFrom,
            Instant effectiveUntil,
            String createdBy,
            Instant createdAt) {
        this.id = id;
        this.currencyId = currencyId;
        this.versionNumber = versionNumber;
        this.rateToBase = rateToBase;
        this.effectiveFrom = effectiveFrom;
        this.effectiveUntil = effectiveUntil;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
    }

    public String getId() { return id; }
    public String getCurrencyId() { return currencyId; }
    public int getVersionNumber() { return versionNumber; }
    public BigDecimal getRateToBase() { return rateToBase; }
    public Instant getEffectiveFrom() { return effectiveFrom; }
    public Instant getEffectiveUntil() { return effectiveUntil; }
    public void setEffectiveUntil(Instant effectiveUntil) { this.effectiveUntil = effectiveUntil; }
    public String getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
}
