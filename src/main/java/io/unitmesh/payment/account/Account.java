package io.unitmesh.payment.account;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "accounts")
public class Account {

    @Id
    @Column(name = "id", length = 36, columnDefinition = "CHAR(36)")
    private String id;

    @Column(name = "account_number", nullable = false, unique = true, length = 16)
    private String accountNumber;

    @Column(name = "owner_user_id", nullable = false, length = 36, columnDefinition = "CHAR(36)")
    private String ownerUserId;

    @Column(name = "project_id", length = 36, columnDefinition = "CHAR(36)")
    private String projectId;

    @Column(name = "currency_id", nullable = false, length = 36, columnDefinition = "CHAR(36)")
    private String currencyId;

    @Enumerated(EnumType.STRING)
    @Column(name = "account_type", nullable = false, length = 16)
    private AccountType accountType;

    @Column(name = "account_name", nullable = false, length = 128)
    private String accountName;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private AccountStatus status;

    @Column(name = "created_at", nullable = false, columnDefinition = "TIMESTAMP(6)")
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false, columnDefinition = "TIMESTAMP(6)")
    private Instant updatedAt;

    protected Account() {}

    public Account(
            String id,
            String accountNumber,
            String ownerUserId,
            String projectId,
            String currencyId,
            AccountType accountType,
            String accountName,
            AccountStatus status,
            Instant now) {
        this.id = id;
        this.accountNumber = accountNumber;
        this.ownerUserId = ownerUserId;
        this.projectId = projectId;
        this.currencyId = currencyId;
        this.accountType = accountType;
        this.accountName = accountName;
        this.status = status;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public String getId() { return id; }
    public String getAccountNumber() { return accountNumber; }
    public String getOwnerUserId() { return ownerUserId; }
    public String getProjectId() { return projectId; }
    public String getCurrencyId() { return currencyId; }
    public AccountType getAccountType() { return accountType; }
    public String getAccountName() { return accountName; }
    public void setAccountName(String accountName) { this.accountName = accountName; }
    public AccountStatus getStatus() { return status; }
    public void setStatus(AccountStatus status) { this.status = status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
