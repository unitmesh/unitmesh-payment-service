package io.unitmesh.payment.ledger;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "ledger_transactions")
public class LedgerTransaction {

    @Id
    @Column(name = "id", length = 36, columnDefinition = "CHAR(36)")
    private String id;

    @Column(name = "reference", nullable = false, unique = true, length = 64)
    private String reference;

    @Enumerated(EnumType.STRING)
    @Column(name = "transaction_type", nullable = false, length = 32)
    private TransactionType transactionType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private TransactionStatus status;

    @Column(name = "initiator_user_id", length = 36, columnDefinition = "CHAR(36)")
    private String initiatorUserId;

    @Column(name = "initiator_project_id", length = 36, columnDefinition = "CHAR(36)")
    private String initiatorProjectId;

    @Column(name = "currency_id", nullable = false, length = 36, columnDefinition = "CHAR(36)")
    private String currencyId;

    @Column(name = "idempotency_key", length = 128)
    private String idempotencyKey;

    @Column(name = "description", length = 512)
    private String description;

    @Column(name = "metadata", columnDefinition = "JSON")
    private String metadata;

    @Column(name = "original_transaction_id", length = 36, columnDefinition = "CHAR(36)")
    private String originalTransactionId;

    @Column(name = "source_currency_id", length = 36, columnDefinition = "CHAR(36)")
    private String sourceCurrencyId;

    @Column(name = "target_currency_id", length = 36, columnDefinition = "CHAR(36)")
    private String targetCurrencyId;

    @Column(name = "source_amount", precision = 38, scale = 18)
    private BigDecimal sourceAmount;

    @Column(name = "target_amount", precision = 38, scale = 18)
    private BigDecimal targetAmount;

    @Column(name = "exchange_rate", precision = 38, scale = 18)
    private BigDecimal exchangeRate;

    @Column(name = "rate_version")
    private Integer rateVersion;

    @Column(name = "rounding_method", length = 32)
    private String roundingMethod;

    @Column(name = "created_at", nullable = false, columnDefinition = "TIMESTAMP(6)")
    private Instant createdAt;

    @Column(name = "posted_at", columnDefinition = "TIMESTAMP(6)")
    private Instant postedAt;

    protected LedgerTransaction() {}

    public LedgerTransaction(
            String id,
            String reference,
            TransactionType transactionType,
            TransactionStatus status,
            String initiatorUserId,
            String initiatorProjectId,
            String currencyId,
            String idempotencyKey,
            String description,
            String metadata,
            String originalTransactionId,
            String sourceCurrencyId,
            String targetCurrencyId,
            BigDecimal sourceAmount,
            BigDecimal targetAmount,
            BigDecimal exchangeRate,
            Integer rateVersion,
            String roundingMethod,
            Instant createdAt) {
        this.id = id;
        this.reference = reference;
        this.transactionType = transactionType;
        this.status = status;
        this.initiatorUserId = initiatorUserId;
        this.initiatorProjectId = initiatorProjectId;
        this.currencyId = currencyId;
        this.idempotencyKey = idempotencyKey;
        this.description = description;
        this.metadata = metadata;
        this.originalTransactionId = originalTransactionId;
        this.sourceCurrencyId = sourceCurrencyId;
        this.targetCurrencyId = targetCurrencyId;
        this.sourceAmount = sourceAmount;
        this.targetAmount = targetAmount;
        this.exchangeRate = exchangeRate;
        this.rateVersion = rateVersion;
        this.roundingMethod = roundingMethod;
        this.createdAt = createdAt;
    }

    public String getId() { return id; }
    public String getReference() { return reference; }
    public TransactionType getTransactionType() { return transactionType; }
    public TransactionStatus getStatus() { return status; }
    public void markPosted(Instant postedAt) {
        this.status = TransactionStatus.POSTED;
        this.postedAt = postedAt;
    }
    public void markReversed() {
        this.status = TransactionStatus.REVERSED;
    }
    public String getInitiatorUserId() { return initiatorUserId; }
    public String getInitiatorProjectId() { return initiatorProjectId; }
    public String getCurrencyId() { return currencyId; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getDescription() { return description; }
    public String getMetadata() { return metadata; }
    public String getOriginalTransactionId() { return originalTransactionId; }
    public String getSourceCurrencyId() { return sourceCurrencyId; }
    public String getTargetCurrencyId() { return targetCurrencyId; }
    public BigDecimal getSourceAmount() { return sourceAmount; }
    public BigDecimal getTargetAmount() { return targetAmount; }
    public BigDecimal getExchangeRate() { return exchangeRate; }
    public Integer getRateVersion() { return rateVersion; }
    public String getRoundingMethod() { return roundingMethod; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getPostedAt() { return postedAt; }
}
