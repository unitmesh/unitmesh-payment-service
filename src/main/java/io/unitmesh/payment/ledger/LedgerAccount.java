package io.unitmesh.payment.ledger;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "ledger_accounts")
public class LedgerAccount {

    @Id
    @Column(name = "id", length = 36, columnDefinition = "CHAR(36)")
    private String id;

    @Column(name = "account_id", unique = true, length = 36, columnDefinition = "CHAR(36)")
    private String accountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "system_account_type", length = 32)
    private SystemAccountType systemAccountType;

    @Column(name = "currency_id", nullable = false, length = 36, columnDefinition = "CHAR(36)")
    private String currencyId;

    @Column(name = "created_at", nullable = false, columnDefinition = "TIMESTAMP(6)")
    private Instant createdAt;

    protected LedgerAccount() {}

    public static LedgerAccount forUserAccount(String id, String accountId, String currencyId, Instant now) {
        LedgerAccount la = new LedgerAccount();
        la.id = id;
        la.accountId = accountId;
        la.systemAccountType = null;
        la.currencyId = currencyId;
        la.createdAt = now;
        return la;
    }

    public static LedgerAccount forSystemAccount(String id, SystemAccountType type, String currencyId, Instant now) {
        LedgerAccount la = new LedgerAccount();
        la.id = id;
        la.accountId = null;
        la.systemAccountType = type;
        la.currencyId = currencyId;
        la.createdAt = now;
        return la;
    }

    public String getId() { return id; }
    public String getAccountId() { return accountId; }
    public SystemAccountType getSystemAccountType() { return systemAccountType; }
    public String getCurrencyId() { return currencyId; }
    public Instant getCreatedAt() { return createdAt; }
    public boolean isSystemAccount() { return systemAccountType != null; }
}
