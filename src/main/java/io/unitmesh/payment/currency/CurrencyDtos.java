package io.unitmesh.payment.currency;

import jakarta.validation.constraints.*;

import java.time.Instant;

public final class CurrencyDtos {

    private CurrencyDtos() {}

    public record CurrencyResponse(
            String id,
            String code,
            String name,
            String symbol,
            int decimalPlaces,
            String currencyType,
            String ownerUserId,
            boolean baseCurrency,
            String maxSupply,
            boolean transfersEnabled,
            String status,
            String rateToBase,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record CreateCustomCurrencyRequest(
            @NotBlank @Pattern(regexp = "^[A-Z][A-Z0-9_]{1,31}$", message = "Code must be 2-32 uppercase alphanumeric or underscore characters starting with a letter")
            String code,
            @NotBlank @Size(max = 128) String name,
            @NotBlank @Size(max = 16) String symbol,
            @Min(0) @Max(18) int decimalPlaces,
            @NotBlank String conversionRate,
            String maxSupply,
            Boolean transfersEnabled
    ) {}

    public record UpdateCustomCurrencyRequest(
            @Size(max = 128) String name,
            @Size(max = 16) String symbol,
            String conversionRate,
            String maxSupply,
            Boolean transfersEnabled,
            String status
    ) {}

    public record AdminCreateCurrencyRequest(
            @NotBlank @Pattern(regexp = "^[A-Z][A-Z0-9_]{1,31}$") String code,
            @NotBlank @Size(max = 128) String name,
            @NotBlank @Size(max = 16) String symbol,
            @Min(0) @Max(18) int decimalPlaces,
            Boolean baseCurrency,
            String rateToBase
    ) {}

    public record AdminUpdateCurrencyRequest(
            @Size(max = 128) String name,
            @Size(max = 16) String symbol,
            @Min(0) @Max(18) Integer decimalPlaces,
            Boolean baseCurrency,
            Boolean transfersEnabled,
            String status
    ) {}

    public record ConfigureRateRequest(
            @NotBlank String sourceCurrency,
            @NotBlank String targetCurrency,
            @NotBlank String rate,
            Boolean setInverse
    ) {}

    public record CurrencyRateResponse(
            String sourceCurrency,
            String targetCurrency,
            String rate,
            int rateVersion,
            boolean viaBase,
            Instant resolvedAt
    ) {}

    public record RateHistoryItem(
            String id,
            int versionNumber,
            String rateToBase,
            Instant effectiveFrom,
            Instant effectiveUntil,
            String createdBy,
            Instant createdAt
    ) {}
}
