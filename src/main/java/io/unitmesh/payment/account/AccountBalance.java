package io.unitmesh.payment.account;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Cached balance projection derived from ledger_entries.
 * ONLY LedgerPostingService (and explicit LedgerProjectionService repair) may update availableBalance.
 */
@Entity
@Table(name = "account_balances")
public class AccountBalance {

    @Id
    @Column(name = "account_id", length = 36, columnDefinition = "CHAR(36)")
    private String accountId;

    @Column(name = "available_balance", nullable = false, precision = 38, scale = 18)
    private BigDecimal availableBalance;

    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "updated_at", nullable = false, columnDefinition = "TIMESTAMP(6)")
    private Instant updatedAt;

    protected AccountBalance() {}

    public AccountBalance(String accountId, BigDecimal availableBalance, long version, Instant updatedAt) {
        this.accountId = accountId;
        this.availableBalance = availableBalance;
        this.version = version;
        this.updatedAt = updatedAt;
    }

    public String getAccountId() { return accountId; }
    public BigDecimal getAvailableBalance() { return availableBalance; }
    public long getVersion() { return version; }
    public Instant getUpdatedAt() { return updatedAt; }

    /**
     * Package/ledger-engine controlled balance mutation with optimistic version increment.
     */
    public void applyBalanceUpdate(BigDecimal newBalance, Instant now) {
        this.availableBalance = newBalance;
        this.version = this.version + 1;
        this.updatedAt = now;
    }
}
