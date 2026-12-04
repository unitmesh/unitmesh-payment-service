package io.unitmesh.payment.currency;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "currency_exchange_rates")
public class CurrencyExchangeRate {

    @Id
    @Column(name = "id", length = 36, columnDefinition = "CHAR(36)")
    private String id;

    @Column(name = "source_currency_id", nullable = false, length = 36, columnDefinition = "CHAR(36)")
    private String sourceCurrencyId;

    @Column(name = "target_currency_id", nullable = false, length = 36, columnDefinition = "CHAR(36)")
    private String targetCurrencyId;

    @Column(name = "rate", nullable = false, precision = 38, scale = 18)
    private BigDecimal rate;

    @Column(name = "rate_version", nullable = false)
    private int rateVersion;

    @Column(name = "effective_from", nullable = false, columnDefinition = "TIMESTAMP(6)")
    private Instant effectiveFrom;

    @Column(name = "effective_until", columnDefinition = "TIMESTAMP(6)")
    private Instant effectiveUntil;

    @Column(name = "created_by", length = 36, columnDefinition = "CHAR(36)")
    private String createdBy;

    @Column(name = "created_at", nullable = false, columnDefinition = "TIMESTAMP(6)")
    private Instant createdAt;

    protected CurrencyExchangeRate() {}

    public CurrencyExchangeRate(
            String id,
            String sourceCurrencyId,
            String targetCurrencyId,
            BigDecimal rate,
            int rateVersion,
            Instant effectiveFrom,
            Instant effectiveUntil,
            String createdBy,
            Instant createdAt) {
        this.id = id;
        this.sourceCurrencyId = sourceCurrencyId;
        this.targetCurrencyId = targetCurrencyId;
        this.rate = rate;
        this.rateVersion = rateVersion;
        this.effectiveFrom = effectiveFrom;
        this.effectiveUntil = effectiveUntil;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
    }

    public String getId() { return id; }
    public String getSourceCurrencyId() { return sourceCurrencyId; }
    public String getTargetCurrencyId() { return targetCurrencyId; }
    public BigDecimal getRate() { return rate; }
    public int getRateVersion() { return rateVersion; }
    public Instant getEffectiveFrom() { return effectiveFrom; }
    public Instant getEffectiveUntil() { return effectiveUntil; }
    public void setEffectiveUntil(Instant effectiveUntil) { this.effectiveUntil = effectiveUntil; }
    public String getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
}
