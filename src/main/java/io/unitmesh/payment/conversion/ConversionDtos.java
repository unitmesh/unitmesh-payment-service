package io.unitmesh.payment.conversion;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class ConversionDtos {

    private ConversionDtos() {}

    public record QuoteRequest(
            String fromAccountId,
            String toAccountId,
            String sourceCurrency,
            String targetCurrency,
            @NotBlank String amount
    ) {}

    public record QuoteResponse(
            String sourceCurrency,
            String targetCurrency,
            String sourceAmount,
            String targetAmount,
            String rate,
            int rateVersion,
            boolean viaBase,
            String roundingMethod,
            Instant quotedAt
    ) {}

    public record ConversionRequest(
            @NotBlank String fromAccountId,
            @NotBlank String toAccountId,
            @NotBlank String amount,
            @Size(max = 512) String description
    ) {}

    public record ConversionResponse(
            String transactionId,
            String reference,
            String fromAccountId,
            String toAccountId,
            String sourceCurrency,
            String targetCurrency,
            String sourceAmount,
            String targetAmount,
            String rate,
            int rateVersion,
            boolean viaBase,
            String roundingMethod,
            String sourceNewBalance,
            String targetNewBalance,
            String status,
            Instant postedAt
    ) {}
}
