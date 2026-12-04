package io.unitmesh.payment.ledger;

import jakarta.persistence.*;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Strictly immutable double-entry ledger line. Never updated or deleted after posting.
 */
@Entity
@Immutable
@Table(name = "ledger_entries")
public class LedgerEntry {

    @Id
    @Column(name = "id", length = 36, columnDefinition = "CHAR(36)")
    private String id;

    @Column(name = "transaction_id", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
    private String transactionId;

    @Column(name = "ledger_account_id", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
    private String ledgerAccountId;

    @Column(name = "currency_id", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
    private String currencyId;

    @Enumerated(EnumType.STRING)
    @Column(name = "entry_type", nullable = false, updatable = false, length = 16)
    private EntryType entryType;

    @Column(name = "amount", nullable = false, updatable = false, precision = 38, scale = 18)
    private BigDecimal amount;

    @Column(name = "created_at", nullable = false, updatable = false, columnDefinition = "TIMESTAMP(6)")
    private Instant createdAt;

    protected LedgerEntry() {}

    public LedgerEntry(
            String id,
            String transactionId,
            String ledgerAccountId,
            String currencyId,
            EntryType entryType,
            BigDecimal amount,
            Instant createdAt) {
        this.id = id;
        this.transactionId = transactionId;
        this.ledgerAccountId = ledgerAccountId;
        this.currencyId = currencyId;
        this.entryType = entryType;
        this.amount = amount;
        this.createdAt = createdAt;
    }

    public String getId() { return id; }
    public String getTransactionId() { return transactionId; }
    public String getLedgerAccountId() { return ledgerAccountId; }
    public String getCurrencyId() { return currencyId; }
    public EntryType getEntryType() { return entryType; }
    public BigDecimal getAmount() { return amount; }
    public Instant getCreatedAt() { return createdAt; }
}
