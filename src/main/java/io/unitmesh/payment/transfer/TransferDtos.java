package io.unitmesh.payment.transfer;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class TransferDtos {

    private TransferDtos() {}

    public record TransferRequest(
            @NotBlank String fromAccountId,
            @Schema(example = "UM1234567897") String toAccountNumber,
            @Schema(example = "bob") String toUsername,
            String toUserId,
            @NotBlank @Schema(example = "250.00") String amount,
            @Schema(example = "HTS") String currency,
            @Size(max = 512) @Schema(example = "Virtual payment in HTS") String description
    ) {}

    public record TransferResponse(
            String transactionId,
            String reference,
            String fromAccountId,
            String fromAccountNumber,
            String toAccountNumber,
            String currency,
            String amount,
            String senderNewBalance,
            String status,
            String description,
            Instant postedAt
    ) {}

    public record RecipientOption(
            String accountNumber,
            String currency,
            String accountName
    ) {}
}
