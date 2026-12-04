package io.unitmesh.payment.currency;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "currencies")
public class Currency {

    @Id
    @Column(name = "id", length = 36, columnDefinition = "CHAR(36)")
    private String id;

    @Column(name = "code", nullable = false, unique = true, length = 32)
    private String code;

    @Column(name = "name", nullable = false, length = 128)
    private String name;

    @Column(name = "symbol", nullable = false, length = 16)
    private String symbol;

    @Column(name = "decimal_places", nullable = false)
    private int decimalPlaces;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency_type", nullable = false, length = 16)
    private CurrencyType currencyType;

    @Column(name = "owner_user_id", length = 36, columnDefinition = "CHAR(36)")
    private String ownerUserId;

    @Column(name = "is_base_currency", nullable = false)
    private boolean baseCurrency;

    @Column(name = "max_supply", precision = 38, scale = 18)
    private BigDecimal maxSupply;

    @Column(name = "transfers_enabled", nullable = false)
    private boolean transfersEnabled;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private CurrencyStatus status;

    @Column(name = "created_at", nullable = false, columnDefinition = "TIMESTAMP(6)")
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false, columnDefinition = "TIMESTAMP(6)")
    private Instant updatedAt;

    protected Currency() {}

    public Currency(
            String id,
            String code,
            String name,
            String symbol,
            int decimalPlaces,
            CurrencyType currencyType,
            String ownerUserId,
            boolean baseCurrency,
            BigDecimal maxSupply,
            boolean transfersEnabled,
            CurrencyStatus status,
            Instant now) {
        this.id = id;
        this.code = code;
        this.name = name;
        this.symbol = symbol;
        this.decimalPlaces = decimalPlaces;
        this.currencyType = currencyType;
        this.ownerUserId = ownerUserId;
        this.baseCurrency = baseCurrency;
        this.maxSupply = maxSupply;
        this.transfersEnabled = transfersEnabled;
        this.status = status;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public String getId() { return id; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getSymbol() { return symbol; }
    public void setSymbol(String symbol) { this.symbol = symbol; }
    public int getDecimalPlaces() { return decimalPlaces; }
    public void setDecimalPlaces(int decimalPlaces) { this.decimalPlaces = decimalPlaces; }
    public CurrencyType getCurrencyType() { return currencyType; }
    public String getOwnerUserId() { return ownerUserId; }
    public boolean isBaseCurrency() { return baseCurrency; }
    public void setBaseCurrency(boolean baseCurrency) { this.baseCurrency = baseCurrency; }
    public BigDecimal getMaxSupply() { return maxSupply; }
    public void setMaxSupply(BigDecimal maxSupply) { this.maxSupply = maxSupply; }
    public boolean isTransfersEnabled() { return transfersEnabled; }
    public void setTransfersEnabled(boolean transfersEnabled) { this.transfersEnabled = transfersEnabled; }
    public CurrencyStatus getStatus() { return status; }
    public void setStatus(CurrencyStatus status) { this.status = status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
