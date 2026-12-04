package io.unitmesh.payment.burn;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class BurnDtos {

    private BurnDtos() {}

    public record BurnRequest(
            @NotBlank String accountId,
            @NotBlank String amount,
            @Size(max = 512) String description
    ) {}

    public record BurnResponse(
            String transactionId,
            String reference,
            String accountId,
            String accountNumber,
            String currency,
            String amount,
            String newBalance,
            String status,
            Instant postedAt
    ) {}
}
