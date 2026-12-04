package io.unitmesh.payment.transfer;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class TransferDtos {

    private TransferDtos() {}

    public record TransferRequest(
            @NotBlank String fromAccountId,
            String toAccountNumber,
            String toUsername,
            String toUserId,
            @NotBlank String amount,
            String currency,
            @Size(max = 512) String description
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
