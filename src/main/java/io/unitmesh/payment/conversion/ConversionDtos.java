package io.unitmesh.payment.conversion;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class ConversionDtos {

    private ConversionDtos() {}

    public record QuoteRequest(
            String fromAccountId,
            String toAccountId,
            @Schema(example = "HTS") String sourceCurrency,
            @Schema(example = "UMC") String targetCurrency,
            @NotBlank @Schema(example = "100.00") String amount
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
